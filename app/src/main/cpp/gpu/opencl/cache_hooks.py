"""Install cache hooks in the build copy of the pinned ggml OpenCL translation unit."""
from pathlib import Path
import sys


def replace_once(text, before, after):
    if text.count(before) != 1:
        raise ValueError(f"OpenCL source no longer matches cache hook: {before}")
    return text.replace(before, after)


def remove_unused_adreno_reservations(source):
    # This GGML revision never reads either weight scratch buffer. Keep the
    # activation buffer and fail the build if an update adds a new use.
    for field, size, capacity in (("prealloc_quant_trans", "A_q_d", 311164928),
                                  ("prealloc_scales_trans", "A_s_d", 38895616)):
        if source.count(field) != 2 or f"ggml_cl_buffer {field};" not in source:
            raise ValueError(f"Review OpenCL buffer usage before skipping {field}")
        source = replace_once(source, f"    size_t required_{size}_bytes = {capacity};\n", "")
        source = replace_once(source,
            f"    size_t max_{size}_bytes = MIN(required_{size}_bytes, backend_ctx->max_alloc_size);\n", "")
        source = replace_once(source, f"""    if (required_{size}_bytes > backend_ctx->max_alloc_size) {{
        GGML_LOG_WARN("ggml_opencl: {size} buffer size reduced from %zu to %zu due to device limitations.\\n",
                      required_{size}_bytes, max_{size}_bytes);
    }}
""", "")
        source = replace_once(source, f"    backend_ctx->{field}.allocate(context, max_{size}_bytes);\n", "")
    return source


def integrate(source):
    source = remove_unused_adreno_reservations(source)
    signature = "static cl_program build_program_from_source("
    source = replace_once(source, signature, '#include "startup_cache.h"\n\n' + signature)
    start = source.index(signature)
    end = source.index("static void load_cl_kernels_argsort(", start)
    program = source[start:end]
    program = replace_once(program, "    cl_program p;", """    auto key = startup_cache::program_key(dev, program_buffer, compile_opts);
    if (auto cached = startup_cache::load_program(key, ctx, dev, compile_opts)) return cached;
    cl_program p;""")
    program = replace_once(program, "    return p;", "    startup_cache::save_program(key, p, dev);\n    return p;")
    source = source[:start] + program + source[end:]

    start = source.index("    if (tensor->type == GGML_TYPE_Q8_0) {",
                         source.index("static void ggml_backend_opencl_buffer_set_tensor("))
    end = source.index("    if (tensor->type == GGML_TYPE_IQ4_NL) {", start)
    q8 = source[start:end]
    start_input = q8.index("        cl_mem data_device = clCreateBuffer")
    end_input = q8.index("        // The original tensor memory", start_input)
    input_upload = q8[start_input:end_input]
    q8 = q8[:start_input] + q8[end_input:]
    kernel = "        cl_kernel kernel = backend_ctx->kernel_convert_block_q8_0;"
    # Keep ggml's own allocation, conversion and transpose as the fallback, including
    # after a partially restored buffer. Both destination subbuffers are overwritten.
    before_kernel = """        bool transposed = false;
#ifdef GGML_OPENCL_USE_ADRENO_KERNELS
        transposed = enable_adreno_trans_weight(backend_ctx, tensor);
#endif
        startup_cache::Key key{};
        if (offset == 0 && !tensor->view_src && size == size_d + size_q &&
                ggml_backend_buffer_get_usage(buffer) == GGML_BACKEND_BUFFER_USAGE_WEIGHTS) {
            key = startup_cache::weight_key(backend_ctx->device, tensor, data, size, transposed);
        }
        if (startup_cache::load_weight(key, queue, extra->d, size_d, extra->q, size_q)) {
            tensor->extra = extra;
            return;
        }

"""
    q8 = replace_once(q8, "if (enable_adreno_trans_weight(backend_ctx, tensor)) {", "if (transposed) {")
    q8 = replace_once(q8, "        return;\n    }\n",
                      "        startup_cache::save_weight(key, queue, extra->d, size_d, extra->q, size_q);\n"
                      "        return;\n    }\n")
    q8 = replace_once(q8, kernel, before_kernel + input_upload + kernel)
    return source[:start] + q8 + source[end:]


original, output = map(Path, sys.argv[1:])
result = integrate(original.read_text(encoding="utf-8"))
if not output.exists() or output.read_text(encoding="utf-8") != result:
    output.write_text(result, encoding="utf-8")
