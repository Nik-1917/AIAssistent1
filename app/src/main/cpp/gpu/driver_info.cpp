#include "driver_info.h"
#include <vulkan/vulkan.h>
#include <string>
#include <vector>
#include <cstdio>

namespace {
GpuDriverInfo inspect_devices(VkInstance instance) {
    uint32_t count = 0;
    if (vkEnumeratePhysicalDevices(instance, &count, nullptr) != VK_SUCCESS || count > 64) {
        return {"", "Vulkan GPU enumeration failed", false};
    }
    if (count == 0) return {"", "No compatible Vulkan GPU", true};
    std::vector<VkPhysicalDevice> devices(count);
    if (vkEnumeratePhysicalDevices(instance, &count, devices.data()) != VK_SUCCESS) {
        return {"", "Vulkan GPU enumeration failed", false};
    }
    devices.resize(count);
    static std::string identity;
    static std::string error;
    identity.clear();
    error = "No compatible Vulkan GPU";
    constexpr char hex[] = "0123456789abcdef";
    for (auto device : devices) {
        VkPhysicalDeviceProperties properties{};
        vkGetPhysicalDeviceProperties(device, &properties);
        identity += std::to_string(properties.vendorID) + "/" + std::to_string(properties.deviceID) + "/" +
                    std::to_string(properties.driverVersion) + "/";
        for (auto byte : properties.pipelineCacheUUID) {
            identity += hex[byte >> 4];
            identity += hex[byte & 15];
        }
        if (error.empty() || (properties.deviceType != VK_PHYSICAL_DEVICE_TYPE_INTEGRATED_GPU &&
            properties.deviceType != VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU &&
            properties.deviceType != VK_PHYSICAL_DEVICE_TYPE_VIRTUAL_GPU)) continue;
        if (properties.apiVersion < VK_API_VERSION_1_2) {
            char version[96];
            std::snprintf(version, sizeof(version), "GPU Vulkan %u.%u.%u; backend requires Vulkan 1.2",
                VK_VERSION_MAJOR(properties.apiVersion), VK_VERSION_MINOR(properties.apiVersion),
                VK_VERSION_PATCH(properties.apiVersion));
            error = version;
            continue;
        }
        VkPhysicalDeviceVulkan11Features features11{};
        features11.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_1_FEATURES;
        VkPhysicalDeviceFeatures2 features{};
        features.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_FEATURES_2;
        features.pNext = &features11;
        vkGetPhysicalDeviceFeatures2(device, &features);
        error = features11.storageBuffer16BitAccess ? "" : "Vulkan GPU does not support required 16-bit storage";
    }
    return {identity.c_str(), error.c_str(), !error.empty()};
}
}

GpuDriverInfo assistant_gpu_driver_info() {
    VkApplicationInfo application{};
    application.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
    application.apiVersion = VK_API_VERSION_1_1;
    VkInstanceCreateInfo create{};
    create.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
    create.pApplicationInfo = &application;
    VkInstance instance = VK_NULL_HANDLE;
    const auto status = vkCreateInstance(&create, nullptr, &instance);
    if (status != VK_SUCCESS) {
        return {"", "Vulkan 1.1 instance unavailable", status == VK_ERROR_INCOMPATIBLE_DRIVER};
    }
    const auto result = inspect_devices(instance);
    vkDestroyInstance(instance, nullptr);
    return result;
}
