find_package(Python3 REQUIRED COMPONENTS Interpreter)
set(upstream "${ggml_source}/src/ggml-vulkan/ggml-vulkan.cpp")
set(hooks "${CMAKE_CURRENT_LIST_DIR}/cache_hooks.py")
set(patched "${CMAKE_CURRENT_BINARY_DIR}/ggml-vulkan-cached.cpp")
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${upstream}" "${hooks}")
execute_process(COMMAND "${Python3_EXECUTABLE}" "${hooks}" "${upstream}" "${patched}"
    COMMAND_ERROR_IS_FATAL ANY)
set_source_files_properties("${upstream}" TARGET_DIRECTORY ggml-vulkan PROPERTIES HEADER_FILE_ONLY TRUE)
target_sources(ggml-vulkan PRIVATE "${patched}" startup_cache.cpp)
target_include_directories(ggml-vulkan PRIVATE "${CMAKE_CURRENT_LIST_DIR}" "${ggml_source}/src/ggml-vulkan"
    "${assistant_ggml_SOURCE_DIR}/examples/gguf-hash/deps/xxhash")
set_source_files_properties(startup_cache.cpp TARGET_DIRECTORY ggml-vulkan PROPERTIES
    COMPILE_OPTIONS "-O2" COMPILE_DEFINITIONS "ASSISTANT_VULKAN_ABI=\"${ANDROID_ABI}\"")
target_link_libraries(ggml-vulkan PRIVATE log)
