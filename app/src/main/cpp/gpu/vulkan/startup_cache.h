#pragma once

#include <vulkan/vulkan.h>
#include <cstddef>
#include <cstdint>

namespace assistant_vulkan_cache {
// Default (internally synchronized) Vulkan caches allow parallel pipeline creation.
// Export, replacement and destruction take an exclusive lock in this module.
VkResult create_pipeline(VkPhysicalDevice physical, VkDevice device,
                         const VkComputePipelineCreateInfo * info, VkPipeline * pipeline) noexcept;
void destroy_device(VkDevice device) noexcept;
}

#define ASSISTANT_VK_EXPORT extern "C" __attribute__((visibility("default")))
ASSISTANT_VK_EXPORT void assistant_vulkan_cache_begin(const char * root, const char * revision,
    const char * attempt, bool enabled, bool (*cancelled)()) noexcept;
ASSISTANT_VK_EXPORT void assistant_vulkan_cache_operation() noexcept;
ASSISTANT_VK_EXPORT unsigned assistant_vulkan_cache_state() noexcept;
ASSISTANT_VK_EXPORT void assistant_vulkan_cache_checkpoint(bool success) noexcept;
ASSISTANT_VK_EXPORT void assistant_vulkan_cache_shutdown() noexcept;
// imported blobs, rejected blobs, pipeline calls, pipeline ns, import ns,
// export ns, published snapshots, last payload bytes. Import is NOT a cache-hit counter.
ASSISTANT_VK_EXPORT void assistant_vulkan_cache_stats(uint64_t * values, size_t count) noexcept;
