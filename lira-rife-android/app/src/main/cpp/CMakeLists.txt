cmake_minimum_required(VERSION 3.22.1)
project(lirarife_native LANGUAGES CXX)

add_library(lirarife_native SHARED native_rife.cpp)

find_library(android-lib android)
find_library(log-lib log)
find_library(vulkan-lib vulkan)

target_link_libraries(lirarife_native
    ${android-lib}
    ${log-lib}
    ${vulkan-lib}
)
