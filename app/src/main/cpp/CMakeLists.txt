# 由模型准备脚本调用的 Android NDK 构建。whisper.cpp 从指定源码目录构建，sherpa-onnx 与 ONNX Runtime 则链接预先准备的库。

cmake_minimum_required(VERSION 3.22)
project(hushtape_offline LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
# Whisper 与 GGML 静态链接进 JNI 库，关闭宿主 CPU 优化和示例构建。
set(BUILD_SHARED_LIBS OFF CACHE BOOL "Build Whisper and GGML statically" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "Use a portable Android CPU target" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "Build without OpenMP" FORCE)
set(WHISPER_BUILD_TESTS OFF CACHE BOOL "Build only the Whisper library" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "Build only the Whisper library" FORCE)
add_subdirectory("${WHISPER_SOURCE}" whisper)

# 预编译依赖由模型准备脚本提供，运行时同名共享库随 arm64-v8a 目录打包。
add_library(sherpa_c SHARED IMPORTED)
set_target_properties(sherpa_c PROPERTIES
    IMPORTED_LOCATION "${SHERPA_LIBRARY_DIR}/libsherpa-onnx-c-api.so"
)
add_library(onnx_runtime SHARED IMPORTED)
set_target_properties(onnx_runtime PROPERTIES
    IMPORTED_LOCATION "${SHERPA_LIBRARY_DIR}/libonnxruntime.so"
)

add_library(hushtape_offline SHARED offline_engine.cpp)
target_include_directories(hushtape_offline PRIVATE "${SHERPA_INCLUDE_DIR}")
target_link_libraries(hushtape_offline PRIVATE whisper sherpa_c onnx_runtime log)

# 性能探测程序使用相同的推理源码，独立于应用加载的共享库。
if(HUSHTAPE_BUILD_MODEL_PROBE)
    add_executable(hushtape_model_probe offline_engine.cpp)
    target_compile_definitions(hushtape_model_probe PRIVATE HUSHTAPE_MODEL_PROBE)
    target_include_directories(hushtape_model_probe PRIVATE "${SHERPA_INCLUDE_DIR}")
    target_link_libraries(hushtape_model_probe PRIVATE whisper sherpa_c onnx_runtime log)
endif()
