#define CL_TARGET_OPENCL_VERSION 200
#include "../driver_info.h"
#include <CL/cl.h>
#include <CL/cl_ext.h>
#include <algorithm>
#include <cstdint>
#include <string>
#include <vector>

namespace {
struct Device {
    std::string name;
    cl_ulong max_allocation = 0;
};
struct Driver {
    std::string identity;
    std::string error;
    bool incompatible = false;
    std::vector<Device> devices;
};
Driver current;

std::string property(cl_device_id device, cl_device_info key) {
    size_t size = 0;
    if (clGetDeviceInfo(device, key, 0, nullptr, &size) != CL_SUCCESS || !size) return {};
    std::vector<char> value(size + 1);
    return clGetDeviceInfo(device, key, size, value.data(), nullptr) == CL_SUCCESS ? value.data() : "";
}

Driver inspect() {
    Driver result;
    cl_uint platforms_count = 0;
    const auto status = clGetPlatformIDs(0, nullptr, &platforms_count);
    if (status == CL_PLATFORM_NOT_FOUND_KHR || (status == CL_SUCCESS && platforms_count == 0)) {
        result.error = "No compatible Adreno OpenCL GPU";
        result.incompatible = true;
        return result;
    }
    if (status != CL_SUCCESS) {
        result.error = "OpenCL platform enumeration failed";
        return result;
    }
    std::vector<cl_platform_id> platforms(platforms_count);
    if (clGetPlatformIDs(platforms_count, platforms.data(), nullptr) != CL_SUCCESS) {
        result.error = "OpenCL platform enumeration failed";
        return result;
    }
    bool complete = true;
    for (auto platform : platforms) {
        cl_uint count = 0;
        const auto status = clGetDeviceIDs(platform, CL_DEVICE_TYPE_GPU, 0, nullptr, &count);
        if (status == CL_DEVICE_NOT_FOUND || (status == CL_SUCCESS && count == 0)) continue;
        if (status != CL_SUCCESS) {
            complete = false;
            continue;
        }
        std::vector<cl_device_id> devices(count);
        if (clGetDeviceIDs(platform, CL_DEVICE_TYPE_GPU, count, devices.data(), nullptr) != CL_SUCCESS) {
            complete = false;
            continue;
        }
        for (auto id : devices) {
            auto name = property(id, CL_DEVICE_NAME);
            auto version = property(id, CL_DEVICE_VERSION);
            result.identity += name + "/" + version + "/" + property(id, CL_DRIVER_VERSION) + "|";
            if (name.empty() || version.empty()) {
                complete = false;
            }
            if (name.find("Adreno") == std::string::npos && name.find("Qualcomm") == std::string::npos &&
                version.find("Adreno") == std::string::npos) continue;
            cl_ulong maximum = 0;
            if (clGetDeviceInfo(id, CL_DEVICE_MAX_MEM_ALLOC_SIZE, sizeof(maximum), &maximum, nullptr) != CL_SUCCESS) {
                complete = false;
                continue;
            }
            result.devices.push_back({name, maximum});
        }
    }
    if (result.devices.empty()) {
        result.incompatible = complete;
        result.error = complete ? "No compatible Adreno OpenCL GPU" : "OpenCL GPU query failed";
    }
    return result;
}
}

GpuDriverInfo assistant_gpu_driver_info() {
    current = inspect();
    return {current.identity.c_str(), current.error.c_str(), current.incompatible};
}
extern "C" __attribute__((visibility("default"))) uint64_t assistant_opencl_max_allocation(const char * name) {
    // Identical descriptions can occur on multi-GPU devices. Respect the smaller limit.
    cl_ulong limit = UINT64_MAX;
    for (const auto & dev : current.devices) if (dev.name == name) limit = std::min(limit, dev.max_allocation);
    return limit == UINT64_MAX ? 0 : limit;
}
