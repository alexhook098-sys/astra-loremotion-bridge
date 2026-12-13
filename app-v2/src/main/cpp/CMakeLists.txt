cmake_minimum_required(VERSION 3.22.1)
project(astra_realsr LANGUAGES CXX)

if(NOT ANDROID OR NOT ANDROID_ABI STREQUAL "arm64-v8a")
    message(FATAL_ERROR "ASTRA RealSR currently supports Android arm64-v8a only")
endif()

set(NCNN_ROOT "${CMAKE_CURRENT_LIST_DIR}/../../../../build/realsr/ncnn" CACHE PATH "Normalized pinned NCNN package")
set(NCNN_INCLUDE_DIR "${NCNN_ROOT}/include")
set(NCNN_LIBRARY "${NCNN_ROOT}/lib/arm64-v8a/libncnn.so")

if(NOT EXISTS "${NCNN_INCLUDE_DIR}/net.h")
    message(FATAL_ERROR "Pinned NCNN headers not found at ${NCNN_INCLUDE_DIR}")
endif()
if(NOT EXISTS "${NCNN_LIBRARY}")
    message(FATAL_ERROR "Pinned NCNN shared library not found at ${NCNN_LIBRARY}")
endif()

add_library(ncnn SHARED IMPORTED GLOBAL)
set_target_properties(ncnn PROPERTIES IMPORTED_LOCATION "${NCNN_LIBRARY}" INTERFACE_INCLUDE_DIRECTORIES "${NCNN_INCLUDE_DIR}")

add_library(astra_realsr SHARED
    realsr_jni.cpp
    realsr_upstream/realsr.cpp
)
target_include_directories(astra_realsr PRIVATE
    "${NCNN_INCLUDE_DIR}"
    "${CMAKE_CURRENT_LIST_DIR}/realsr_upstream"
)
target_compile_features(astra_realsr PRIVATE cxx_std_17)
target_compile_options(astra_realsr PRIVATE -O2 -fno-exceptions -fno-rtti)
target_compile_definitions(astra_realsr PRIVATE NCNN_VULKAN=1)
target_link_libraries(astra_realsr PRIVATE ncnn android jnigraphics log vulkan)
