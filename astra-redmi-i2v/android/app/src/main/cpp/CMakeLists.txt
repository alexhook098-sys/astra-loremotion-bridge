cmake_minimum_required(VERSION 3.22.1)
project(astra_device_probe)

add_library(astra_probe SHARED
    device_probe.cpp
    neon_probe.cpp
    ${CMAKE_CURRENT_LIST_DIR}/../../../../../native/int8/astra_int8_conv_neon.cpp
)

target_compile_options(astra_probe PRIVATE -O3)

find_library(log-lib log)
find_library(android-lib android)
find_library(egl-lib EGL)
find_library(gles-lib GLESv2)
find_library(nn-lib neuralnetworks)
target_link_libraries(astra_probe ${log-lib} ${android-lib} ${egl-lib} ${gles-lib} ${nn-lib} dl)
