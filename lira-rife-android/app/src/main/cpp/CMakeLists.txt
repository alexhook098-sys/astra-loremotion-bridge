cmake_minimum_required(VERSION 3.22.1)
project(lirarife_native LANGUAGES C CXX)

# The workflow checks out the MIT-licensed RIFE/ncnn source here.
set(RIFE_ENGINE_DIR "${CMAKE_CURRENT_SOURCE_DIR}/third_party/rife-ncnn-vulkan")
if(NOT EXISTS "${RIFE_ENGINE_DIR}/src/rife.cpp")
    message(FATAL_ERROR "RIFE engine source missing. Run the workflow's checkout-rife-engine step.")
endif()

# ncnn configuration for Android Vulkan. Keep the first port conservative:
# no desktop tools, tests, examples, OpenMP or WebP/CLI dependencies.
set(NCNN_INSTALL_SDK OFF CACHE BOOL "" FORCE)
set(NCNN_PIXEL_ROTATE OFF CACHE BOOL "" FORCE)
set(NCNN_PIXEL_AFFINE OFF CACHE BOOL "" FORCE)
set(NCNN_PIXEL_DRAWING OFF CACHE BOOL "" FORCE)
set(NCNN_VULKAN ON CACHE BOOL "" FORCE)
set(NCNN_VULKAN_ONLINE_SPIRV ON CACHE BOOL "" FORCE)
set(NCNN_BUILD_BENCHMARK OFF CACHE BOOL "" FORCE)
set(NCNN_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(NCNN_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(NCNN_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(NCNN_DISABLE_RTTI ON CACHE BOOL "" FORCE)
set(NCNN_DISABLE_EXCEPTION ON CACHE BOOL "" FORCE)
set(NCNN_OPENMP OFF CACHE BOOL "" FORCE)
set(NCNN_BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
add_subdirectory("${RIFE_ENGINE_DIR}/src/ncnn" ncnn-build)

# RIFE embeds its compute shaders as generated C headers.
function(rife_add_shader shader)
    get_filename_component(shader_name "${shader}" NAME_WE)
    set(shader_header "${CMAKE_CURRENT_BINARY_DIR}/${shader_name}.comp.hex.h")
    add_custom_command(
        OUTPUT "${shader_header}"
        COMMAND ${CMAKE_COMMAND}
            "-DSHADER_SRC=${RIFE_ENGINE_DIR}/src/${shader}"
            "-DSHADER_COMP_HEADER=${shader_header}"
            -P "${RIFE_ENGINE_DIR}/src/generate_shader_comp_header.cmake"
        DEPENDS "${RIFE_ENGINE_DIR}/src/${shader}"
                "${RIFE_ENGINE_DIR}/src/generate_shader_comp_header.cmake"
        VERBATIM)
    set_source_files_properties("${shader_header}" PROPERTIES GENERATED TRUE)
    set(RIFE_SHADER_HEADERS ${RIFE_SHADER_HEADERS} "${shader_header}" PARENT_SCOPE)
endfunction()

set(RIFE_SHADERS
    rife_preproc.comp
    rife_postproc.comp
    rife_preproc_tta.comp
    rife_postproc_tta.comp
    rife_flow_tta_avg.comp
    rife_v2_flow_tta_avg.comp
    rife_v4_flow_tta_avg.comp
    rife_flow_tta_temporal_avg.comp
    rife_v2_flow_tta_temporal_avg.comp
    rife_v4_flow_tta_temporal_avg.comp
    rife_out_tta_temporal_avg.comp
    rife_v4_timestep.comp
    rife_v4_timestep_tta.comp
    warp.comp
    warp_pack4.comp
    warp_pack8.comp)
foreach(shader IN LISTS RIFE_SHADERS)
    rife_add_shader("${shader}")
endforeach()
add_custom_target(rife_generate_shaders DEPENDS ${RIFE_SHADER_HEADERS})

add_library(lirarife_native SHARED
    native_rife.cpp
    "${RIFE_ENGINE_DIR}/src/rife.cpp"
    "${RIFE_ENGINE_DIR}/src/warp.cpp"
    ${RIFE_SHADER_HEADERS})

add_dependencies(lirarife_native rife_generate_shaders)
target_include_directories(lirarife_native PRIVATE
    "${RIFE_ENGINE_DIR}/src"
    "${CMAKE_CURRENT_BINARY_DIR}"
    "${RIFE_ENGINE_DIR}/src/ncnn/src")
target_compile_features(lirarife_native PRIVATE cxx_std_17)
target_compile_options(lirarife_native PRIVATE -Wall -Wextra -Wno-unused-parameter)

find_library(android-lib android REQUIRED)
find_library(jnigraphics-lib jnigraphics REQUIRED)
find_library(log-lib log REQUIRED)
find_library(vulkan-lib vulkan REQUIRED)
target_link_libraries(lirarife_native PRIVATE ncnn ${android-lib} ${jnigraphics-lib} ${log-lib} ${vulkan-lib})