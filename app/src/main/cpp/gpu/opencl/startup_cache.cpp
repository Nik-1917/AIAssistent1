#define CL_TARGET_OPENCL_VERSION GGML_OPENCL_TARGET_VERSION
#include "startup_cache.h"
#include "../startup_progress.h"
#include "ggml.h"
#define XXH_INLINE_ALL
#include "xxhash.h"

#include <algorithm>
#include <android/log.h>
#include <cstdio>
#include <cstring>
#include <dirent.h>
#include <fcntl.h>
#include <memory>
#include <mutex>
#include <set>
#include <sys/file.h>
#include <sys/stat.h>
#include <sys/statvfs.h>
#include <unistd.h>
#include <vector>

namespace startup_cache {
namespace {
constexpr uint64_t format = UINT64_C(0x414f434c00000001);
constexpr size_t chunk = 4 * 1024 * 1024;
constexpr size_t max_program = 64 * 1024 * 1024;
constexpr size_t reserve = 64 * 1024 * 1024;
struct Header { uint64_t version, bytes; Digest identity, checksum; };
static_assert(sizeof(Header) == 48);
using File = std::unique_ptr<FILE, decltype(&fclose)>;

struct Hash {
    XXH3_state_t state;
    Hash() { XXH3_INITSTATE(&state); XXH3_128bits_reset(&state); }
    void append(const void * p, size_t n) { XXH3_128bits_update(&state, p, n); }
    void field(const void * p, size_t n) { append(&n, sizeof(n)); append(p, n); }
    Digest digest() const {
        const auto h = XXH3_128bits_digest(&state);
        return {h.low64, h.high64};
    }
};
bool same(Digest a, Digest b) { return a.low == b.low && a.high == b.high; }
std::string filename(Key k) {
    char name[37];
    snprintf(name, sizeof(name), "%c-%016llx%016llx", k.kind,
             static_cast<unsigned long long>(k.name.high), static_cast<unsigned long long>(k.name.low));
    return name;
}
bool directory(const std::string & path) {
    if (mkdir(path.c_str(), 0700) == 0) return true;
    struct stat s{};
    return errno == EEXIST && lstat(path.c_str(), &s) == 0 && S_ISDIR(s.st_mode);
}

struct Session {
    int lock = -1;
    bool (*cancelled)() = nullptr;
    StartupProgress progress;
    bool writable = true;
    std::string root, pending, environment, model;
    cl_device_id device = nullptr;
    Digest device_key{};
    std::vector<std::string> hits;
    std::set<std::string> completed;
    std::unique_ptr<unsigned char[]> buffer;
    unsigned program_hits = 0, weight_hits = 0, programs_staged = 0, weights_staged = 0, rejected = 0;

    ~Session() { if (lock >= 0) close(lock); }
    bool active() const { return !cancelled || !cancelled(); }
    void settle(bool publish) {
        // Only files created by this cache are ever removed or renamed. The lock
        // also serializes cleanup of an interrupted worker's staging directory.
        std::unique_ptr<DIR, decltype(&closedir)> dir(opendir(pending.c_str()), closedir);
        if (!dir) return;
        if (publish && active() && !completed.empty()) progress(StartupStage::saving_cache);
        while (const auto * e = readdir(dir.get())) {
            const char * name = e->d_name;
            if (strlen(name) != 34 || (name[0] != 'p' && name[0] != 'w') || name[1] != '-' ||
                    strspn(name + 2, "0123456789abcdef") != 32) continue;
            const auto staged = pending + "/" + name;
            if (!publish || !active() || !completed.count(name) ||
                    rename(staged.c_str(), (root + "/" + name).c_str()) != 0)
                unlink(staged.c_str());
        }
    }
    bool for_device(cl_device_id d) {
        if (device == d && device) return true;
        Hash h;
        h.field(environment.data(), environment.size());
        for (auto param : {CL_DEVICE_VENDOR, CL_DEVICE_NAME, CL_DRIVER_VERSION, CL_DEVICE_VERSION}) {
            size_t length = 0;
            if (clGetDeviceInfo(d, param, 0, nullptr, &length) != CL_SUCCESS || !length || length > 65536) return false;
            std::string s(length, '\0');
            if (clGetDeviceInfo(d, param, length, s.data(), nullptr) != CL_SUCCESS) return false;
            h.field(s.data(), s.size());
        }
        device_key = h.digest();
        device = d;
        return true;
    }
    bool room(size_t bytes) {
        struct statvfs disk{};
        if (!writable || !active()) return false;
        if (statvfs(root.c_str(), &disk) || disk.f_frsize == 0 ||
                uint64_t(disk.f_bavail) * disk.f_frsize < uint64_t(bytes) + sizeof(Header) + reserve) {
            writable = false;
            return false;
        }
        return true;
    }
    unsigned char * scratch() {
        if (!buffer) buffer.reset(new (std::nothrow) unsigned char[chunk]);
        return buffer.get();
    }
};
std::mutex guard;
std::unique_ptr<Session> current;

class Entry {
    Session & session;
    std::string path;
    File file{nullptr, fclose};
    Header header{};
    Hash payload;
    bool staging = false;
public:
    explicit Entry(Session & s) : session(s) {}
    ~Entry() { if (staging) unlink(path.c_str()); }
    bool open(Key key, size_t expected, size_t maximum) {
        path = session.root + "/" + filename(key);
        file.reset(fopen(path.c_str(), "rb"));
        if (!file) return false;
        struct stat info{};
        if (fread(&header, sizeof(header), 1, file.get()) != 1 || fstat(fileno(file.get()), &info) ||
                !S_ISREG(info.st_mode) || header.version != format || !same(header.identity, key.identity) ||
                !header.bytes || header.bytes > maximum || (expected && expected != header.bytes) ||
                uint64_t(info.st_size) != sizeof(header) + header.bytes) return reject();
        // A stale revision can invalidate hundreds of headers. Only announce payload reads.
        session.progress(StartupStage::loading_cache);
        return true;
    }
    bool create(Key key, size_t length) {
        if (!session.room(length)) return false;
        path = session.pending + "/" + filename(key);
        file.reset(fopen(path.c_str(), "wb"));
        if (!file) { session.writable = false; return false; }
        session.progress(StartupStage::creating_cache);
        staging = true;
        header = {format, length, key.identity, {}};
        return fwrite(&header, sizeof(header), 1, file.get()) == 1;
    }
    size_t size() const { return header.bytes; }
    bool read(void * data, size_t n) {
        if (fread(data, 1, n, file.get()) != n) return false;
        payload.append(data, n);
        return true;
    }
    bool write(const void * data, size_t n) {
        payload.append(data, n);
        if (fwrite(data, 1, n, file.get()) == n) return true;
        session.writable = false;
        return false;
    }
    bool intact() const { return same(header.checksum, payload.digest()); }
    bool reject() {
        ++session.rejected;
        unlink(path.c_str());
        return false;
    }
    void hit() { session.hits.push_back(path); }
    void complete(char kind) {
        header.checksum = payload.digest();
        if (fseek(file.get(), 0, SEEK_SET) || fwrite(&header, sizeof(header), 1, file.get()) != 1) return;
        if (fclose(file.release()) == 0) {
            session.completed.insert(path.substr(session.pending.size() + 1));
            staging = false;
            if (kind == 'p') ++session.programs_staged;
            else ++session.weights_staged;
        }
        else session.writable = false;
    }
};
} // namespace

Key program_key(cl_device_id dev, const char * source, const std::string & opts) noexcept {
    try {
        std::lock_guard<std::mutex> held(guard);
        if (!current || !current->active() || !current->for_device(dev)) return {};
        Hash h;
        h.field(source, strlen(source));
        h.field(opts.data(), opts.size());
        const auto name = h.digest();
        h.append(&current->device_key, sizeof(Digest));
        return {name, h.digest(), 'p'};
    } catch (...) { return {}; }
}
cl_program load_program(Key key, cl_context ctx, cl_device_id dev, const std::string & opts) noexcept {
    if (!key.kind) return nullptr;
    try {
        std::lock_guard<std::mutex> held(guard);
        if (!current || !current->active()) return nullptr;
        Entry file(*current);
        if (!file.open(key, 0, max_program)) return nullptr;
        std::vector<unsigned char> bytes(file.size());
        if (!file.read(bytes.data(), bytes.size()) || !file.intact()) { file.reject(); return nullptr; }
        const auto * ptr = bytes.data();
        const size_t n = bytes.size();
        cl_int err, binary_status;
        std::unique_ptr<_cl_program, decltype(&clReleaseProgram)> program(
            clCreateProgramWithBinary(ctx, 1, &dev, &n, &ptr, &binary_status, &err), clReleaseProgram);
        if (!program || err != CL_SUCCESS || binary_status != CL_SUCCESS ||
                clBuildProgram(program.get(), 1, &dev, opts.c_str(), nullptr, nullptr) != CL_SUCCESS) {
            file.reject();
            return nullptr;
        }
        file.hit();
        ++current->program_hits;
        return program.release();
    } catch (...) { return nullptr; }
}
void save_program(Key key, cl_program p, cl_device_id dev) noexcept {
    if (!key.kind) return;
    try {
        std::lock_guard<std::mutex> held(guard);
        if (!current || !current->writable || !current->active()) return;
        cl_uint count = 0;
        cl_device_id actual = nullptr;
        size_t n = 0;
        if (clGetProgramInfo(p, CL_PROGRAM_NUM_DEVICES, sizeof(count), &count, nullptr) || count != 1 ||
                clGetProgramInfo(p, CL_PROGRAM_DEVICES, sizeof(actual), &actual, nullptr) || actual != dev ||
                clGetProgramInfo(p, CL_PROGRAM_BINARY_SIZES, sizeof(n), &n, nullptr) || !n || n > max_program) return;
        Entry file(*current);
        if (!file.create(key, n)) return;
        std::vector<unsigned char> bytes(n);
        auto ptr = bytes.data();
        if (clGetProgramInfo(p, CL_PROGRAM_BINARIES, sizeof(ptr), &ptr, nullptr) == CL_SUCCESS &&
                file.write(ptr, n)) file.complete(key.kind);
    } catch (...) { /* Optional on drivers that do not export programs. */ }
}
Key weight_key(cl_device_id dev, const ggml_tensor * t, const void * data, size_t size, bool transposed) noexcept {
    try {
        std::lock_guard<std::mutex> held(guard);
        if (!current || !current->active() || !t->name[0] || !current->for_device(dev)) return {};
        Hash h;
        h.field(current->model.data(), current->model.size());
        h.field(t->name, strlen(t->name));
        const auto name = h.digest();
        h.append(&current->device_key, sizeof(Digest));
        h.append(t->ne, sizeof(t->ne));
        h.append(t->nb, sizeof(t->nb));
        h.append(&transposed, sizeof(transposed));
        h.field(data, size);
        return {name, h.digest(), 'w'};
    } catch (...) { return {}; }
}

static bool transfer_weight(Key key, cl_command_queue queue, cl_mem scales, size_t ds,
                            cl_mem values, size_t qs, bool saving) {
    if (!key.kind) return false;
    std::lock_guard<std::mutex> held(guard);
    if (!current || !current->active()) return false;
    Entry file(*current);
    if (saving ? !file.create(key, ds + qs) : !file.open(key, ds + qs, ds + qs)) return false;
    auto * bytes = current->scratch();
    if (!bytes) return false;
    for (auto part : {std::make_pair(scales, ds), std::make_pair(values, qs)}) {
        for (size_t off = 0; off < part.second;) {
            if (!current->active()) return false;
            const size_t n = std::min(chunk, part.second - off);
            if (saving) {
                if (clEnqueueReadBuffer(queue, part.first, CL_TRUE, off, n, bytes, 0, nullptr, nullptr) ||
                        !file.write(bytes, n)) return false;
            } else {
                if (!file.read(bytes, n)) return file.reject();
                if (clEnqueueWriteBuffer(queue, part.first, CL_TRUE, off, n, bytes, 0, nullptr, nullptr))
                    return false;
            }
            off += n;
        }
    }
    if (saving) file.complete(key.kind);
    else {
        if (!file.intact()) return file.reject();
        file.hit();
        ++current->weight_hits;
    }
    return true;
}
bool load_weight(Key k, cl_command_queue q, cl_mem d, size_t ds, cl_mem v, size_t vs) noexcept {
    try { return transfer_weight(k,q,d,ds,v,vs,false); } catch (...) { return false; }
}
void save_weight(Key k, cl_command_queue q, cl_mem d, size_t ds, cl_mem v, size_t vs) noexcept {
    try { transfer_weight(k,q,d,ds,v,vs,true); } catch (...) { /* Ordinary GPU buffers are already ready. */ }
}
} // namespace startup_cache

using namespace startup_cache;
#define CACHE_EXPORT extern "C" __attribute__((visibility("default")))
CACHE_EXPORT void assistant_opencl_cache_begin(const char * root, const char * model, const char * env,
                                              bool (*cancelled)(), StartupProgress progress) noexcept {
    try {
        std::lock_guard<std::mutex> held(guard);
        auto s = std::make_unique<Session>();
        if (!root || root[0] != '/') return;
        s->root = root;
        if (!directory(s->root)) return;
        s->lock = open((s->root + "/owner.lock").c_str(), O_CREAT | O_RDWR | O_CLOEXEC, 0600);
        if (s->lock < 0 || flock(s->lock, LOCK_EX | LOCK_NB)) return;
        s->pending = s->root + "/pending";
        if (!directory(s->pending)) return;
        s->settle(false);
        s->model = model;
        s->environment = env;
        s->cancelled = cancelled;
        s->progress = progress;
        current = std::move(s);
    } catch (...) { /* A cache directory is optional. */ }
}
CACHE_EXPORT unsigned assistant_opencl_cache_state() noexcept {
    std::lock_guard<std::mutex> held(guard);
    if (!current) return 0;
    return unsigned(!current->hits.empty()) | (unsigned(current->programs_staged || current->weights_staged) << 1);
}
CACHE_EXPORT void assistant_opencl_cache_end(bool verified, bool invalidate) noexcept {
    std::lock_guard<std::mutex> held(guard);
    auto session = std::move(current);
    if (!session) return;
    try {
        if (invalidate) for (const auto & path : session->hits) unlink(path.c_str());
        session->settle(verified);
        __android_log_print(ANDROID_LOG_INFO, "AssistantOpenCLCache",
            "verified=%d programs_restored=%u weights_restored=%u programs_staged=%u weights_staged=%u rejected=%u",
            verified, session->program_hits, session->weight_hits, session->programs_staged,
            session->weights_staged, session->rejected);
    } catch (...) { /* Incomplete staging is discarded under the next owner's lock. */ }
}
