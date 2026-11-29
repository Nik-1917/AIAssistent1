#pragma once

// The plugin owns both strings until the next inspection. A failed query may be retried.
struct GpuDriverInfo {
    const char * identity;
    const char * error;
    bool incompatible;
};

extern "C" __attribute__((visibility("default"))) GpuDriverInfo assistant_gpu_driver_info();
