#pragma once

#include <CL/cl.h>
#include <cstdint>
#include <string>

struct ggml_tensor;

namespace startup_cache {
struct Digest { uint64_t low, high; };
struct Key {
    Digest name{}, identity{};
    char kind = 0;
};

Key program_key(cl_device_id device, const char * source, const std::string & options) noexcept;
cl_program load_program(Key key, cl_context context, cl_device_id device, const std::string & options) noexcept;
void save_program(Key key, cl_program program, cl_device_id device) noexcept;
Key weight_key(cl_device_id device, const ggml_tensor * tensor, const void * data, size_t size, bool transposed) noexcept;
bool load_weight(Key key, cl_command_queue queue, cl_mem scales, size_t ds, cl_mem values, size_t qs) noexcept;
void save_weight(Key key, cl_command_queue queue, cl_mem scales, size_t ds, cl_mem values, size_t qs) noexcept;
}
