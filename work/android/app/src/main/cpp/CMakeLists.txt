cmake_minimum_required(VERSION 3.22.1)
project(ffnative)

option(FF_QNN "Build the Qualcomm QAIRT/QNN backend" ON)
option(FF_NCNN "Link the ncnn backend for CPU/GPU devices" OFF)
option(FF_NCNN_VULKAN "Enable ncnn Vulkan support in the staged library" OFF)
option(FF_COMPILE_ONLY "Compile native JNI/pipeline with backend stubs (CI)" OFF)
set(NCNN_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../../ncnn" CACHE PATH "staged ncnn tree")

if(FF_COMPILE_ONLY AND (FF_QNN OR FF_NCNN))
    message(FATAL_ERROR "FF_COMPILE_ONLY is only for backend-stub CI builds")
endif()
if(NOT FF_QNN AND NOT FF_NCNN AND NOT FF_COMPILE_ONLY)
    message(FATAL_ERROR "At least one inference backend must be enabled (FF_QNN or FF_NCNN)")
endif()
if(FF_NCNN_VULKAN AND NOT FF_NCNN)
    message(FATAL_ERROR "FF_NCNN_VULKAN=ON requires FF_NCNN=ON")
endif()

# The CPU-only variant deliberately excludes the proprietary QNN translation units. The
# same JNI and pipeline sources remain in the binary; small, explicit stubs preserve the
# old QNN probe ABI and let backend auto-selection fall through to ncnn.
set(FFNATIVE_SOURCES
    ffjni.cpp ffpipe.cpp ffcv.cpp ffnn.cpp ffaudio.cpp ffportrait.cpp)
if(FF_QNN)
    list(APPEND FFNATIVE_SOURCES ffqnn.cpp ffnn_qnn.cpp)
else()
    list(APPEND FFNATIVE_SOURCES ffqnn_stub.cpp ffnn_qnn_stub.cpp)
endif()

add_library(ffnative SHARED ${FFNATIVE_SOURCES})

target_link_libraries(ffnative android log dl jnigraphics)
target_compile_options(ffnative PRIVATE -O3 -fvisibility=hidden -Wall)

if(FF_QNN)
    # ffqnn.cpp includes QNN/QnnBackend.h; the SDK's own sub-headers also include siblings
    # unqualified, so both roots are needed. The proprietary SDK stays outside Git.
    target_include_directories(ffnative PRIVATE
        ${CMAKE_CURRENT_SOURCE_DIR}/include
        ${CMAKE_CURRENT_SOURCE_DIR}/include/QNN)
endif()

if(FF_NCNN)
    if(NOT EXISTS "${NCNN_DIR}/lib/libncnn.a")
        message(FATAL_ERROR "FF_NCNN=ON but no ${NCNN_DIR}/lib/libncnn.a -- run work/android/stage_ncnn.sh")
    endif()
    if(NOT EXISTS "${NCNN_DIR}/include/net.h")
        message(FATAL_ERROR "FF_NCNN=ON but ${NCNN_DIR}/include/net.h is missing -- stage ncnn headers")
    endif()
    target_sources(ffnative PRIVATE ffnn_ncnn.cpp)
    target_compile_definitions(ffnative PRIVATE FFNN_HAVE_NCNN)
    target_include_directories(ffnative PRIVATE "${NCNN_DIR}/include")
    target_link_libraries(ffnative "${NCNN_DIR}/lib/libncnn.a")

    if(FF_NCNN_VULKAN)
        foreach(archive IN ITEMS libglslang.a libMachineIndependent.a libGenericCodeGen.a
                                 libOSDependent.a libSPIRV.a)
            if(NOT EXISTS "${NCNN_DIR}/lib/${archive}")
                message(FATAL_ERROR "Vulkan ncnn build is missing ${NCNN_DIR}/lib/${archive}")
            endif()
        endforeach()
        # ncnn's static archive references glslang; keep the dependent libraries after it.
        target_link_libraries(ffnative
            "${NCNN_DIR}/lib/libglslang.a"
            "${NCNN_DIR}/lib/libMachineIndependent.a"
            "${NCNN_DIR}/lib/libGenericCodeGen.a"
            "${NCNN_DIR}/lib/libOSDependent.a"
            "${NCNN_DIR}/lib/libSPIRV.a")
        target_compile_definitions(ffnative PRIVATE FFNN_NCNN_HAVE_VULKAN)
    endif()

    # ncnn is built with OpenMP; statically include NDK libomp so Android need not provide it.
    target_link_options(ffnative PRIVATE -fopenmp -static-openmp)
endif()
