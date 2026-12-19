"""Install Vulkan cache hooks in a per-build copy of the pinned GGML source."""
from pathlib import Path
import sys


def replace_once(text, before, after):
    if text.count(before) != 1:
        raise ValueError(f"Vulkan source no longer matches cache hook: {before}")
    return text.replace(before, after)


def integrate(source):
    source = replace_once(source, '#include <vulkan/vulkan_core.h>',
                          '#include <vulkan/vulkan_core.h>\n#include "startup_cache.h"')
    source = replace_once(source,
        'pipeline->pipeline = device->device.createComputePipeline(VK_NULL_HANDLE, compute_pipeline_create_info).value;',
        '''VkPipeline handle = VK_NULL_HANDLE;
        const auto result = assistant_vulkan_cache::create_pipeline(device->physical_device, device->device,
            &static_cast<const VkComputePipelineCreateInfo &>(compute_pipeline_create_info), &handle);
        if (result != VK_SUCCESS) throw vk::SystemError(vk::make_error_code(static_cast<vk::Result>(result)), "vkCreateComputePipelines");
        pipeline->pipeline = vk::Pipeline(handle);''')
    return replace_once(source, '        device.destroy();',
        '        assistant_vulkan_cache::destroy_device(device);\n        device.destroy();')


if __name__ == "__main__":
    original, output = map(Path, sys.argv[1:])
    result = integrate(original.read_text(encoding="utf-8"))
    if not output.exists() or output.read_text(encoding="utf-8") != result:
        output.write_text(result, encoding="utf-8")
