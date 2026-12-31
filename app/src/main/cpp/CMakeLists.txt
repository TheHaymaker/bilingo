cmake_minimum_required(VERSION 3.22)
project(tinyasr_jni LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

# Pass -Dtinyasr_include=/path/to/include (or -DTINYASR_INCLUDE_DIR=...)
if(DEFINED tinyasr_include AND NOT "${tinyasr_include}" STREQUAL "")
    set(TINYASR_INCLUDE_DIR "${tinyasr_include}")
elseif(NOT DEFINED TINYASR_INCLUDE_DIR OR "${TINYASR_INCLUDE_DIR}" STREQUAL "")
    set(TINYASR_INCLUDE_DIR "${CMAKE_CURRENT_SOURCE_DIR}/include")
endif()

# Pass -DTINYASR_LIB=/path/to/libtinyasr.a (defaults to jniLibs/<ANDROID_ABI>/libtinyasr.a)
if(NOT DEFINED TINYASR_LIB OR "${TINYASR_LIB}" STREQUAL "")
    if(DEFINED ANDROID_ABI AND NOT "${ANDROID_ABI}" STREQUAL "")
        set(TINYASR_LIB "${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/${ANDROID_ABI}/libtinyasr.a")
    else()
        set(TINYASR_LIB "${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/arm64-v8a/libtinyasr.a")
    endif()
endif()

add_library(tinyasr_jni SHARED
    tinyasr_jni.cpp
)

target_include_directories(tinyasr_jni PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}"
    "${TINYASR_INCLUDE_DIR}"
)

target_link_libraries(tinyasr_jni
    "${TINYASR_LIB}"
    log
    android
)
