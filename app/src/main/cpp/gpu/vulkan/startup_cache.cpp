#include "startup_cache.h"
#define XXH_INLINE_ALL
#include "xxhash.h"

#include <algorithm>
#include <android/log.h>
#include <array>
#include <atomic>
#include <cerrno>
#include <chrono>
#include <cstdio>
#include <cstring>
#include <dirent.h>
#include <fcntl.h>
#include <map>
#include <memory>
#include <mutex>
#include <shared_mutex>
#include <string>
#include <sys/file.h>
#include <sys/stat.h>
#include <sys/statvfs.h>
#include <unistd.h>
#include <utility>
#include <vector>

namespace assistant_vulkan_cache {
namespace {
using Clock = std::chrono::steady_clock;
constexpr size_t header_size = 48;
constexpr size_t vulkan_header_size = 32;
constexpr size_t max_blob = 64 * 1024 * 1024;
constexpr uint64_t disk_reserve = 64 * 1024 * 1024;
constexpr uint64_t disk_budget = 128 * 1024 * 1024;
constexpr char magic[] = "AVKPC001";
uint64_t elapsed(Clock::time_point start) {
    return std::chrono::duration_cast<std::chrono::nanoseconds>(Clock::now() - start).count();
}
uint64_t read_le(const unsigned char * p, size_t n) {
    uint64_t result = 0;
    for (size_t i = 0; i < n; ++i) result |= uint64_t(p[i]) << (8 * i);
    return result;
}
void write_le(unsigned char * p, uint64_t value, size_t n) {
    for (size_t i = 0; i < n; ++i) p[i] = static_cast<unsigned char>(value >> (8 * i));
}
bool hex32(const std::string & s) {
    return s.size() == 32 && s.find_first_not_of("0123456789abcdef") == std::string::npos;
}
bool snapshot_name(const std::string & s) { return s.size() == 34 && s.compare(0, 2, "p-") == 0 && hex32(s.substr(2)); }
bool transaction_name(const std::string & s, const char * prefix) {
    const size_t n = strlen(prefix);
    return s.size() == n + 65 && s.compare(0, n, prefix) == 0 &&
        hex32(s.substr(n, 32)) && s[n + 32] == '-' && hex32(s.substr(n + 33));
}
struct File {
    int fd = -1;
    explicit File(int fd = -1) : fd(fd) {}
    ~File() { if (fd >= 0) close(fd); }
    File(const File &) = delete;
    File & operator=(const File &) = delete;
};
bool transfer(int fd, void * bytes, size_t size, bool writing) {
    auto * p = static_cast<unsigned char *>(bytes);
    while (size) {
        const auto n = writing ? write(fd, p, size) : read(fd, p, size);
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) return false;
        p += n; size -= static_cast<size_t>(n);
    }
    return true;
}
std::vector<std::string> names(const std::string & path) {
    std::vector<std::string> result;
    std::unique_ptr<DIR, decltype(&closedir)> dir(opendir(path.c_str()), closedir);
    if (dir) while (const auto * entry = readdir(dir.get())) result.emplace_back(entry->d_name);
    return result;
}
void sync_directory(const std::string & path) {
    File file(open(path.c_str(), O_RDONLY | O_DIRECTORY | O_CLOEXEC | O_NOFOLLOW));
    if (file.fd >= 0) fsync(file.fd);
}
struct Device {
    VkDevice device = VK_NULL_HANDLE;
    VkPipelineCache cache = VK_NULL_HANDLE;
    VkPhysicalDeviceProperties properties{};
    std::array<unsigned char, 16> identity{};
    std::string name, marker;
    XXH128_hash_t saved_hash{};
    size_t saved_size = 0;
    bool imported = false;
    std::atomic<bool> dirty{false};
    std::atomic<bool> bypass{false};
    ~Device() { if (cache) vkDestroyPipelineCache(device, cache, nullptr); }
};
struct Session {
    File owner;
    std::string root, revision, attempt;
    bool (*cancelled)() = nullptr;
    StartupProgress progress;
    bool writable = true;
    bool active() const { return !cancelled || !cancelled(); }
    std::string path(const std::string & name) const { return root + "/" + name; }
    void cleanup_interrupted() {
        for (const auto & name : names(root)) {
            if (transaction_name(name, "inflight-")) {
                // The previous worker died while importing/using this exact snapshot.
                unlink(path("p-" + name.substr(name.size() - 32)).c_str());
                unlink(path(name).c_str());
            } else if (transaction_name(name, "pending-")) {
                unlink(path(name).c_str());
            }
        }
    }
    bool mark(Device & d) {
        if (!active()) return false;
        if (!d.marker.empty()) return true;
        auto marker = "inflight-" + attempt + "-" + d.name.substr(2);
        File file(open(path(marker).c_str(), O_WRONLY | O_CREAT | O_EXCL | O_CLOEXEC | O_NOFOLLOW, 0600));
        if (file.fd < 0) return false;
        // Record provenance before calling a driver that could terminate the worker.
        if (fsync(file.fd) != 0) { unlink(path(marker).c_str()); return false; }
        sync_directory(root);
        d.marker = std::move(marker);
        return true;
    }
    void unmark(Device & d) {
        if (!d.marker.empty()) unlink(path(d.marker).c_str());
        d.marker.clear();
    }
    bool room(size_t bytes) {
        struct statvfs info{};
        if (!writable || !active() || statvfs(root.c_str(), &info) || !info.f_frsize ||
            uint64_t(info.f_bavail) * info.f_frsize < bytes + header_size + disk_reserve) {
            writable = false;
            return false;
        }
        return true;
    }
    void prune(const std::string & keep) {
        struct Record { std::string name; uint64_t bytes; time_t modified; };
        std::vector<Record> entries;
        uint64_t total = 0;
        for (const auto & name : names(root)) {
            if (!snapshot_name(name)) continue;
            struct stat info{};
            if (lstat(path(name).c_str(), &info) || !S_ISREG(info.st_mode) || info.st_size < 0) continue;
            entries.push_back({name, uint64_t(info.st_size), info.st_mtime});
            total += info.st_size;
        }
        std::sort(entries.begin(), entries.end(), [](const Record & a, const Record & b) { return a.modified < b.modified; });
        size_t count = entries.size();
        for (const auto & entry : entries) {
            if (count <= 2 && total <= disk_budget) break;
            if (entry.name == keep) continue;
            if (unlink(path(entry.name).c_str()) == 0) { total -= entry.bytes; --count; }
        }
    }
};
struct Runtime {
    std::shared_mutex guard;
    std::unique_ptr<Session> session;
    std::map<VkDevice, std::unique_ptr<Device>> devices;
    std::array<std::atomic<uint64_t>, 8> stats{};
};
Runtime & runtime() {
    // Backend globals can be destroyed in a different translation-unit order.
    // Device destruction is explicit; never invoke Vulkan from a static destructor.
    static auto * value = new Runtime;
    return *value;
}
bool payload_header(const std::vector<unsigned char> & bytes, const Device & d) {
    return bytes.size() >= vulkan_header_size && read_le(bytes.data(), 4) == vulkan_header_size &&
        read_le(bytes.data() + 4, 4) == VK_PIPELINE_CACHE_HEADER_VERSION_ONE &&
        read_le(bytes.data() + 8, 4) == d.properties.vendorID &&
        read_le(bytes.data() + 12, 4) == d.properties.deviceID &&
        memcmp(bytes.data() + 16, d.properties.pipelineCacheUUID, VK_UUID_SIZE) == 0;
}
void identify(Device & d, const Session & s) {
    XXH3_state_t hash;
    XXH3_INITSTATE(&hash);
    XXH3_128bits_reset(&hash);
    XXH3_128bits_update(&hash, s.revision.data(), s.revision.size());
    constexpr char abi[] = ASSISTANT_VULKAN_ABI;
    XXH3_128bits_update(&hash, abi, sizeof(abi));
    const uint32_t fields[] = {d.properties.vendorID, d.properties.deviceID,
        d.properties.driverVersion, d.properties.apiVersion, uint32_t(sizeof(void *))};
    XXH3_128bits_update(&hash, fields, sizeof(fields));
    XXH3_128bits_update(&hash, d.properties.pipelineCacheUUID, VK_UUID_SIZE);
    const auto h = XXH3_128bits_digest(&hash);
    write_le(d.identity.data(), h.low64, 8); write_le(d.identity.data() + 8, h.high64, 8);
    char name[35];
    snprintf(name, sizeof(name), "p-%016llx%016llx", static_cast<unsigned long long>(h.high64), static_cast<unsigned long long>(h.low64));
    d.name = name;
}
std::vector<unsigned char> read_snapshot(Runtime & r, Device & d) {
    auto & s = *r.session;
    File file(open(s.path(d.name).c_str(), O_RDONLY | O_NONBLOCK | O_CLOEXEC | O_NOFOLLOW));
    if (file.fd < 0) return {};
    s.progress(StartupStage::loading_cache);
    auto reject = [&]() { ++r.stats[1]; unlink(s.path(d.name).c_str()); return std::vector<unsigned char>{}; };
    std::array<unsigned char, header_size> header{};
    struct stat info{};
    if (fstat(file.fd, &info) || !S_ISREG(info.st_mode) ||
        !transfer(file.fd, header.data(), header.size(), false) || memcmp(header.data(), magic, 8) ||
        memcmp(header.data() + 16, d.identity.data(), d.identity.size())) return reject();
    const auto length = read_le(header.data() + 8, 8);
    if (length <= vulkan_header_size || length > max_blob || uint64_t(info.st_size) != header_size + length) return reject();
    std::vector<unsigned char> bytes(static_cast<size_t>(length));
    if (!transfer(file.fd, bytes.data(), bytes.size(), false)) return reject();
    const auto h = XXH3_128bits(bytes.data(), bytes.size());
    if (read_le(header.data() + 32, 8) != h.low64 || read_le(header.data() + 40, 8) != h.high64 ||
        !payload_header(bytes, d)) return reject();
    d.saved_hash = h;
    d.saved_size = bytes.size();
    return bytes;
}
Device & initialize(Runtime & r, VkPhysicalDevice physical, VkDevice device) {
    auto d = std::make_unique<Device>();
    d->device = device;
    vkGetPhysicalDeviceProperties(physical, &d->properties);
    identify(*d, *r.session);
    const auto started = Clock::now();
    auto bytes = read_snapshot(r, *d);
    VkPipelineCacheCreateInfo info{VK_STRUCTURE_TYPE_PIPELINE_CACHE_CREATE_INFO};
    if (!bytes.empty() && r.session->mark(*d)) {
        info.initialDataSize = bytes.size(); info.pInitialData = bytes.data();
        if (vkCreatePipelineCache(device, &info, nullptr, &d->cache) == VK_SUCCESS) {
            d->imported = true; ++r.stats[0];
            r.stats[7] = bytes.size();
        } else {
            d->cache = VK_NULL_HANDLE;
            ++r.stats[1];
            unlink(r.session->path(d->name).c_str());
            r.session->unmark(*d);
        }
    }
    if (!d->cache) {
        r.session->progress(StartupStage::creating_cache);
        info.initialDataSize = 0; info.pInitialData = nullptr;
        if (vkCreatePipelineCache(device, &info, nullptr, &d->cache) != VK_SUCCESS) d->cache = VK_NULL_HANDLE;
    }
    r.stats[4] += elapsed(started);
    return *r.devices.emplace(device, std::move(d)).first->second;
}
void publish(Runtime & r, Device & d, StartupProgress progress) {
    auto & s = *r.session;
    if (!d.cache || !d.dirty || d.bypass || !s.writable || !s.active()) return;
    const auto started = Clock::now();
    size_t size = 0;
    if (vkGetPipelineCacheData(d.device, d.cache, &size, nullptr) != VK_SUCCESS || size > max_blob) return;
    if (size <= vulkan_header_size) {
        // A driver may expose no compiled data. Check again when another pipeline is created.
        d.dirty = false;
        return;
    }
    if (!s.room(size)) return;
    std::vector<unsigned char> bytes(size);
    auto result = vkGetPipelineCacheData(d.device, d.cache, &size, bytes.data());
    // The exclusive lock excludes pipeline writers, but do not trust a changing driver size.
    if (result != VK_SUCCESS || size > bytes.size() || size <= vulkan_header_size) return;
    bytes.resize(size);
    if (!payload_header(bytes, d)) return;
    std::array<unsigned char, header_size> header{};
    memcpy(header.data(), magic, 8); write_le(header.data() + 8, bytes.size(), 8);
    memcpy(header.data() + 16, d.identity.data(), d.identity.size());
    const auto h = XXH3_128bits(bytes.data(), bytes.size());
    // The driver can return identical data when all requested pipelines were already cached.
    if (size == d.saved_size && XXH128_isEqual(h, d.saved_hash) && access(s.path(d.name).c_str(), F_OK) == 0) {
        d.dirty = false;
        r.stats[5] += elapsed(started);
        return;
    }
    write_le(header.data() + 32, h.low64, 8); write_le(header.data() + 40, h.high64, 8);
    const auto destination = s.path(d.name);
    const auto pending = s.path("pending-" + s.attempt + "-" + d.name.substr(2));
    // GPU verification and export succeeded. A kill during subsequent file I/O must
    // discard the pending file while preserving the previous verified snapshot.
    s.unmark(d);
    File file(open(pending.c_str(), O_WRONLY | O_CREAT | O_EXCL | O_CLOEXEC | O_NOFOLLOW, 0600));
    if (file.fd < 0) { s.writable = false; return; }
    progress(StartupStage::saving_cache);
    if (transfer(file.fd, header.data(), header.size(), true) && transfer(file.fd, bytes.data(), bytes.size(), true) &&
        fsync(file.fd) == 0 && s.active() && rename(pending.c_str(), destination.c_str()) == 0) {
        sync_directory(s.root);
        ++r.stats[6]; r.stats[7] = bytes.size(); d.dirty = false;
        d.saved_size = bytes.size(); d.saved_hash = h;
        s.prune(d.name);
    } else { unlink(pending.c_str()); s.writable = false; }
    r.stats[5] += elapsed(started);
}

VkResult compile(Runtime & r, Device * d, VkDevice device, const VkComputePipelineCreateInfo * info, VkPipeline * pipeline) {
    const auto cache = d && !d->bypass ? d->cache : VK_NULL_HANDLE;
    const auto started = Clock::now();
    auto result = vkCreateComputePipelines(device, cache, 1, info, nullptr, pipeline);
    // A cache created empty has no disk data to quarantine. If a driver rejects
    // using it, keep the ordinary pipeline path available on this device.
    if (result != VK_SUCCESS && result != VK_ERROR_DEVICE_LOST && cache && !d->imported && r.session->active()) {
        d->bypass = true;
        result = vkCreateComputePipelines(device, VK_NULL_HANDLE, 1, info, nullptr, pipeline);
    }
    ++r.stats[2];
    r.stats[3] += elapsed(started);
    if (result == VK_SUCCESS && cache && !d->bypass) d->dirty = true;
    return result;
}
} // namespace

VkResult create_pipeline(VkPhysicalDevice physical, VkDevice device,
                         const VkComputePipelineCreateInfo * info, VkPipeline * pipeline) noexcept {
    auto & r = runtime();
    try {
        std::shared_lock<std::shared_mutex> lock(r.guard);
        if (!r.session || !r.session->active()) return compile(r, nullptr, device, info, pipeline);
        auto found = r.devices.find(device);
        if (found != r.devices.end()) {
            auto & d = *found->second;
            if (!d.imported || d.bypass || !d.marker.empty()) return compile(r, &d, device, info, pipeline);
        }
        lock.unlock();
        std::unique_lock<std::shared_mutex> setup(r.guard);
        if (!r.session || !r.session->active()) return compile(r, nullptr, device, info, pipeline);
        found = r.devices.find(device);
        auto & d = found == r.devices.end() ? initialize(r, physical, device) : *found->second;
        if (d.imported && !d.bypass && !r.session->mark(d)) d.bypass = true;
        return compile(r, &d, device, info, pipeline);
    } catch (...) {
        return vkCreateComputePipelines(device, VK_NULL_HANDLE, 1, info, nullptr, pipeline);
    }
}
void destroy_device(VkDevice device) noexcept {
    auto & r = runtime();
    std::unique_lock<std::shared_mutex> lock(r.guard);
    r.devices.erase(device);
}
} // namespace assistant_vulkan_cache

using namespace assistant_vulkan_cache;
ASSISTANT_VK_EXPORT void assistant_vulkan_cache_begin(const char * root, const char * revision,
    const char * attempt, bool enabled, bool (*cancelled)(), StartupProgress progress) noexcept {
    auto & r = runtime();
    std::unique_lock<std::shared_mutex> lock(r.guard);
    try {
        if (r.session) for (auto & entry : r.devices) r.session->unmark(*entry.second);
        r.devices.clear(); r.session.reset();
        for (auto & n : r.stats) n = 0;
        if (!root || root[0] != '/' || !revision) return;
        auto s = std::make_unique<Session>();
        s->root = root; s->revision = revision; s->cancelled = cancelled;
        s->progress = progress;
        s->attempt = attempt ? attempt : "";
        if (!hex32(s->attempt)) {
            char token[33];
            snprintf(token, sizeof(token), "%016llx%016llx", static_cast<unsigned long long>(getpid()),
                static_cast<unsigned long long>(Clock::now().time_since_epoch().count()));
            s->attempt = token;
        }
        struct stat info{};
        if (mkdir(root, 0700) != 0 && (errno != EEXIST || lstat(root, &info) != 0 || !S_ISDIR(info.st_mode))) return;
        s->owner.fd = open(s->path("owner.lock").c_str(), O_CREAT | O_RDWR | O_CLOEXEC | O_NOFOLLOW, 0600);
        if (s->owner.fd < 0 || flock(s->owner.fd, LOCK_EX | LOCK_NB)) return;
        s->cleanup_interrupted();
        if (enabled && s->active()) r.session = std::move(s);
    } catch (...) { /* The original Vulkan path remains available. */ }
}
ASSISTANT_VK_EXPORT unsigned assistant_vulkan_cache_state() noexcept {
    auto & r = runtime();
    std::shared_lock<std::shared_mutex> lock(r.guard);
    unsigned flags = 0;
    for (const auto & entry : r.devices) flags |= unsigned(entry.second->imported) | (unsigned(entry.second->dirty.load()) << 1);
    return flags;
}
ASSISTANT_VK_EXPORT void assistant_vulkan_cache_checkpoint(bool success) noexcept {
    auto & r = runtime();
    std::unique_lock<std::shared_mutex> lock(r.guard);
    if (!r.session) return;
    // The session can survive into generation. Never retain the load's JNI observer.
    const auto progress = std::exchange(r.session->progress, StartupProgress{});
    try {
        if (success && r.session->active()) for (auto & entry : r.devices) publish(r, *entry.second, progress);
        const bool cancelled = !r.session->active();
        // Failure markers survive until the controller retries in a fresh worker.
        // Cancellation is not evidence of a bad cache and must not cause a retry.
        if (success || cancelled) for (auto & entry : r.devices) r.session->unmark(*entry.second);
        __android_log_print(ANDROID_LOG_INFO, "AssistantVulkanCache",
            "verified=%d imported=%llu rejected=%llu pipelines=%llu pipeline_ms=%.3f import_ms=%.3f export_ms=%.3f snapshots=%llu bytes=%llu",
            success && !cancelled, (unsigned long long)r.stats[0].load(), (unsigned long long)r.stats[1].load(),
            (unsigned long long)r.stats[2].load(), r.stats[3].load() / 1e6, r.stats[4].load() / 1e6,
            r.stats[5].load() / 1e6, (unsigned long long)r.stats[6].load(), (unsigned long long)r.stats[7].load());
        if (!success || cancelled) { r.devices.clear(); r.session.reset(); }
    } catch (...) { /* Keep the last published snapshot; incomplete writes are cleaned on next begin. */ }
}
ASSISTANT_VK_EXPORT void assistant_vulkan_cache_shutdown() noexcept {
    auto & r = runtime();
    std::unique_lock<std::shared_mutex> lock(r.guard);
    try {
        if (r.session) for (auto & entry : r.devices) r.session->unmark(*entry.second);
        r.devices.clear(); r.session.reset();
    } catch (...) { }
}
ASSISTANT_VK_EXPORT void assistant_vulkan_cache_stats(uint64_t * values, size_t count) noexcept {
    auto & r = runtime();
    for (size_t i = 0; i < std::min(count, r.stats.size()); ++i) values[i] = r.stats[i].load();
}
