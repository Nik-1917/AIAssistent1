// Standalone Android test with a deterministic fake Vulkan driver. No model/GPU is required.
// Compiles the production cache implementation unchanged; exercises filesystem and API failures.
#include "startup_cache.h"
#include <algorithm>
#include <array>
#include <atomic>
#include <cassert>
#include <cerrno>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <dirent.h>
#include <fcntl.h>
#include <map>
#include <mutex>
#include <string>
#include <sys/file.h>
#include <sys/stat.h>
#include <sys/statvfs.h>
#include <sys/wait.h>
#include <thread>
#include <unistd.h>
#include <vector>
#ifdef NDEBUG
#error Run the standalone cache test with assertions enabled
#endif

namespace {
std::mutex driver_lock;
std::map<VkPipelineCache, std::vector<unsigned char>> blobs;
uintptr_t next_handle = 100;
VkPhysicalDevice physical = reinterpret_cast<VkPhysicalDevice>(1);
VkDevice device = reinterpret_cast<VkDevice>(2);
VkPhysicalDeviceProperties properties{};
bool cancelled = false, reject_import = false, reject_empty = false, incomplete_export = false;
bool reuse_contents = false, reject_cached_pipeline = false, low_space = false;
enum class WriteFault { none, no_space, cancel, process_death };
WriteFault next_write = WriteFault::none;
bool writing_snapshot = false;
std::atomic<bool> export_overlap{false};
std::atomic<unsigned> compiling{0};
std::string root;
const std::string attempt(32, '1');
bool is_cancelled() { return cancelled; }
void put32(unsigned char * bytes, uint32_t value) { for (int i = 0; i < 4; ++i) bytes[i] = value >> (8 * i); }
std::vector<unsigned char> initial_blob() {
    std::vector<unsigned char> bytes(32);
    put32(bytes.data(), 32); put32(bytes.data() + 4, 1);
    put32(bytes.data() + 8, properties.vendorID); put32(bytes.data() + 12, properties.deviceID);
    memcpy(bytes.data() + 16, properties.pipelineCacheUUID, 16);
    return bytes;
}
std::vector<std::string> files(const char * prefix) {
    std::vector<std::string> result;
    auto * dir = opendir(root.c_str()); assert(dir);
    while (auto * entry = readdir(dir)) if (!strncmp(entry->d_name, prefix, strlen(prefix))) result.emplace_back(entry->d_name);
    closedir(dir); return result;
}
uint64_t stat_at(size_t index) { uint64_t values[8]{}; assistant_vulkan_cache_stats(values, 8); return values[index]; }
void begin(bool enabled = true, const char * revision = "engine/firmware/abi") {
    cancelled = false;
    assistant_vulkan_cache_begin(root.c_str(), revision, attempt.c_str(), enabled, is_cancelled);
}
void pipeline() {
    VkComputePipelineCreateInfo info{VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO};
    VkPipeline result{};
    assert(assistant_vulkan_cache::create_pipeline(physical, device, &info, &result) == VK_SUCCESS);
}
std::vector<unsigned char> read_file(const std::string & name) {
    auto path = root + "/" + name;
    int fd = open(path.c_str(), O_RDONLY); assert(fd >= 0);
    struct stat info{}; assert(fstat(fd, &info) == 0);
    std::vector<unsigned char> bytes(info.st_size);
    assert(read(fd, bytes.data(), bytes.size()) == static_cast<ssize_t>(bytes.size())); close(fd); return bytes;
}
void write_file(const std::string & name, std::vector<unsigned char> bytes) {
    int fd = open((root + "/" + name).c_str(), O_CREAT | O_TRUNC | O_WRONLY, 0600); assert(fd >= 0);
    assert(write(fd, bytes.data(), bytes.size()) == static_cast<ssize_t>(bytes.size())); close(fd);
}
void cold_snapshot() {
    begin(); pipeline(); assert(stat_at(0) == 0);
    assistant_vulkan_cache_checkpoint(true); assert(stat_at(6) == 1);
    assert(files("p-").size() == 1); assert(files("pending-").empty()); assert(files("inflight-").empty());
    assistant_vulkan_cache_shutdown();
}
void clear_test_files() {
    assistant_vulkan_cache_shutdown();
    for (auto & name : files("")) if (name != "." && name != "..") assert(unlink((root + "/" + name).c_str()) == 0);
}
}

// Link wrappers affect only this test executable. Trigger faults after the real code
// has exported a complete driver blob and opened its private pending file.
extern "C" ssize_t __real_write(int, const void *, size_t);
extern "C" ssize_t __wrap_write(int fd, const void * bytes, size_t count) {
    if (writing_snapshot && next_write != WriteFault::none) {
        const auto fault = next_write;
        next_write = WriteFault::none;
        if (fault == WriteFault::no_space) { errno = ENOSPC; return -1; }
        if (fault == WriteFault::cancel) cancelled = true;
        if (fault == WriteFault::process_death) {
            __real_write(fd, bytes, std::min(count, size_t{8}));
            _exit(73);
        }
    }
    return __real_write(fd, bytes, count);
}
extern "C" int __real_statvfs(const char *, struct statvfs *);
extern "C" int __wrap_statvfs(const char * path, struct statvfs * value) {
    const int result = __real_statvfs(path, value);
    if (result == 0 && low_space) value->f_bavail = 0;
    return result;
}

extern "C" VKAPI_ATTR void VKAPI_CALL vkGetPhysicalDeviceProperties(VkPhysicalDevice, VkPhysicalDeviceProperties * value) { *value = properties; }
extern "C" VKAPI_ATTR VkResult VKAPI_CALL vkCreatePipelineCache(VkDevice, const VkPipelineCacheCreateInfo * info,
    const VkAllocationCallbacks *, VkPipelineCache * result) {
    std::lock_guard<std::mutex> lock(driver_lock);
    if (info->initialDataSize && reject_import) { reject_import = false; return VK_ERROR_UNKNOWN; }
    if (!info->initialDataSize && reject_empty) return VK_ERROR_OUT_OF_HOST_MEMORY;
    *result = (VkPipelineCache)next_handle++;
    const auto * p = static_cast<const unsigned char *>(info->pInitialData);
    blobs[*result] = info->initialDataSize ? std::vector<unsigned char>(p, p + info->initialDataSize) : initial_blob();
    return VK_SUCCESS;
}
extern "C" VKAPI_ATTR void VKAPI_CALL vkDestroyPipelineCache(VkDevice, VkPipelineCache cache, const VkAllocationCallbacks *) {
    std::lock_guard<std::mutex> lock(driver_lock); assert(blobs.erase(cache) == 1);
}
extern "C" VKAPI_ATTR VkResult VKAPI_CALL vkCreateComputePipelines(VkDevice, VkPipelineCache cache, uint32_t,
    const VkComputePipelineCreateInfo *, const VkAllocationCallbacks *, VkPipeline * result) {
    ++compiling;
    std::this_thread::yield();
    {
        std::lock_guard<std::mutex> lock(driver_lock);
        if (cache && reject_cached_pipeline) {
            --compiling; *result = VK_NULL_HANDLE; return VK_ERROR_UNKNOWN;
        }
        if (cache) {
            assert(blobs.count(cache));
            if (!reuse_contents) blobs[cache].push_back(42);
        }
        *result = (VkPipeline)next_handle++;
    }
    --compiling;
    return VK_SUCCESS;
}
extern "C" VKAPI_ATTR VkResult VKAPI_CALL vkGetPipelineCacheData(VkDevice, VkPipelineCache cache, size_t * size, void * data) {
    if (compiling.load()) export_overlap = true;
    std::lock_guard<std::mutex> lock(driver_lock);
    auto & bytes = blobs.at(cache);
    if (!data) { *size = bytes.size(); return VK_SUCCESS; }
    const auto available = *size;
    *size = std::min(available, bytes.size()); memcpy(data, bytes.data(), *size);
    writing_snapshot = next_write != WriteFault::none;
    return incomplete_export || available < bytes.size() ? VK_INCOMPLETE : VK_SUCCESS;
}

int main() {
    properties.apiVersion = VK_API_VERSION_1_2; properties.vendorID = 0x13b5; properties.deviceID = 7; properties.driverVersion = 12;
    memset(properties.pipelineCacheUUID, 0x73, 16);
    char path[] = "/data/local/tmp/assistant-vulkan-cache-test-XXXXXX";
    assert(mkdtemp(path) != nullptr);
    root = path;
    reuse_contents = true;
    begin(); pipeline(); assistant_vulkan_cache_checkpoint(true);
    assert(stat_at(6) == 0 && files("p-").empty());
    reuse_contents = false;
    pipeline(); assistant_vulkan_cache_checkpoint(true);
    assert(stat_at(6) == 1);
    clear_test_files();
    puts("PASS header-only export skipped until a pipeline produces reusable data");
    cold_snapshot();
    const auto snapshot = files("p-").at(0);
    const auto original = read_file(snapshot);

    begin(); pipeline(); assert(stat_at(0) == 1); assert(files("inflight-").size() == 1);
    assistant_vulkan_cache_checkpoint(true); assert(stat_at(6) == 1); assert(files("inflight-").empty());
    auto first = read_file(snapshot);
    pipeline(); assistant_vulkan_cache_checkpoint(true);
    assert(stat_at(6) == 2); assert(read_file(snapshot).size() > first.size());
    assistant_vulkan_cache_checkpoint(true); assert(stat_at(6) == 2); // no writes without new pipelines
    assistant_vulkan_cache_shutdown();
    reuse_contents = true;
    begin(); pipeline(); assistant_vulkan_cache_checkpoint(true);
    assert(stat_at(0) == 1 && stat_at(6) == 0);
    assistant_vulkan_cache_shutdown(); reuse_contents = false;
    puts("PASS restore, lazy pipeline checkpoint, no redundant export");

    for (int fault = 0; fault < 4; ++fault) {
        auto bytes = original;
        if (fault == 0) bytes.back() ^= 1;
        if (fault == 1) bytes.resize(10);
        if (fault == 2) std::fill(bytes.begin() + 8, bytes.begin() + 16, 0xff);
        if (fault == 3) bytes[16] ^= 1;
        write_file(snapshot, bytes); begin(); pipeline();
        assert(stat_at(0) == 0 && stat_at(1) == 1);
        assistant_vulkan_cache_checkpoint(true); assistant_vulkan_cache_shutdown();
    }
    puts("PASS checksum, truncation, oversized header, identity rejection");

    write_file(snapshot, original); reject_import = true; begin(); pipeline();
    assert(stat_at(0) == 0 && stat_at(1) == 1 && files("inflight-").empty());
    assistant_vulkan_cache_checkpoint(true); assistant_vulkan_cache_shutdown();
    write_file(snapshot, original); first = read_file(snapshot);
    begin(); pipeline(); incomplete_export = true; assistant_vulkan_cache_checkpoint(true);
    assert(read_file(snapshot) == first && stat_at(6) == 0); incomplete_export = false;
    assistant_vulkan_cache_shutdown();
    puts("PASS rejected driver import, incomplete export keeps last snapshot");

    low_space = true;
    begin(); pipeline(); assistant_vulkan_cache_checkpoint(true);
    assert(stat_at(6) == 0 && read_file(snapshot) == first);
    low_space = false; assistant_vulkan_cache_shutdown();
    for (auto fault : {WriteFault::no_space, WriteFault::cancel}) {
        begin(); pipeline(); next_write = fault; assistant_vulkan_cache_checkpoint(true);
        assert(next_write == WriteFault::none && stat_at(6) == 0);
        assert(read_file(snapshot) == first && files("pending-").empty() && files("inflight-").empty());
        assistant_vulkan_cache_shutdown();
    }
    puts("PASS storage reserve, ENOSPC and cancellation during write preserve the verified snapshot");

    pid_t writer = fork(); assert(writer >= 0);
    if (writer == 0) { begin(); pipeline(); next_write = WriteFault::process_death; assistant_vulkan_cache_checkpoint(true); _exit(1); }
    int exit_status = 0;
    assert(waitpid(writer, &exit_status, 0) == writer && WIFEXITED(exit_status) && WEXITSTATUS(exit_status) == 73);
    assert(files("pending-").size() == 1 && read_file(snapshot) == first);
    begin(); pipeline(); assert(stat_at(0) == 1 && files("pending-").empty());
    assistant_vulkan_cache_checkpoint(true); assistant_vulkan_cache_shutdown();
    first = read_file(snapshot);
    puts("PASS process death after partial write preserves the last verified snapshot on restart");

    begin(); pipeline(); cancelled = true; assistant_vulkan_cache_checkpoint(false);
    assert(read_file(snapshot) == first && files("inflight-").empty());
    begin(); pipeline(); assistant_vulkan_cache_checkpoint(false);
    assert(files("inflight-").size() == 1);
    begin(false); pipeline(); assert(stat_at(0) == 0 && files("p-").empty() && files("inflight-").empty());
    assistant_vulkan_cache_checkpoint(true); assert(files("p-").empty());
    puts("PASS cancellation preserves data, failure marker, uncached recovery");

    cold_snapshot();
    pid_t child = fork(); assert(child >= 0);
    if (child == 0) { begin(); pipeline(); _exit(0); }
    int status = 0; assert(waitpid(child, &status, 0) == child && status == 0);
    assert(files("inflight-").size() == 1);
    begin(); pipeline(); assert(stat_at(0) == 0); assistant_vulkan_cache_checkpoint(true); assistant_vulkan_cache_shutdown();
    puts("PASS process death during cached initialization");

    begin(true, "new engine"); pipeline(); assert(stat_at(0) == 0); assistant_vulkan_cache_checkpoint(true);
    assert(files("p-").size() == 2);
    assistant_vulkan_cache_shutdown();
    ++properties.driverVersion; begin(); pipeline(); assert(stat_at(0) == 0); assistant_vulkan_cache_checkpoint(true);
    assistant_vulkan_cache_shutdown(); assert(files("p-").size() == 2);
    puts("PASS engine/driver invalidation and bounded snapshot count");

    clear_test_files();
    int held = open((root + "/owner.lock").c_str(), O_CREAT | O_RDWR, 0600); assert(held >= 0 && flock(held, LOCK_EX | LOCK_NB) == 0);
    begin(); pipeline(); assistant_vulkan_cache_checkpoint(true); assert(files("p-").empty()); close(held);
    reject_empty = true; begin(); pipeline(); assistant_vulkan_cache_checkpoint(true); assert(files("p-").empty()); reject_empty = false;
    assistant_vulkan_cache_shutdown();
    reject_cached_pipeline = true; begin(); pipeline(); pipeline(); assistant_vulkan_cache_checkpoint(true);
    assert(files("p-").empty()); reject_cached_pipeline = false; assistant_vulkan_cache_shutdown();
    puts("PASS contended lock, cache allocation failure and cold cache refusal keep ordinary pipelines working");

    begin();
    std::vector<std::thread> workers;
    for (int i = 0; i < 6; ++i) workers.emplace_back([] { for (int n = 0; n < 100; ++n) pipeline(); });
    for (int i = 0; i < 20; ++i) assistant_vulkan_cache_checkpoint(true);
    for (auto & worker : workers) worker.join();
    assistant_vulkan_cache_checkpoint(true); assert(stat_at(2) == 600); assert(!export_overlap.load());
    assistant_vulkan_cache::destroy_device(device); assert(blobs.empty());
    puts("PASS concurrent pipeline creation, exclusive export, device cleanup");
    clear_test_files(); assert(rmdir(root.c_str()) == 0);
    puts("ALL VULKAN CACHE NATIVE TESTS PASSED");
}
