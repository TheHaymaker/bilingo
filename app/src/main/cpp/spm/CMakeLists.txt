cmake_minimum_required(VERSION 3.22)
project(spm_jni LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

# SPM_SRC_DIR must point at a checkout of google/sentencepiece.
if(NOT DEFINED SPM_SRC_DIR OR "${SPM_SRC_DIR}" STREQUAL "")
    message(FATAL_ERROR "Pass -DSPM_SRC_DIR=/path/to/sentencepiece")
endif()

# Build sentencepiece as part of this project (static, no trainer binaries).
add_subdirectory("${SPM_SRC_DIR}" spm EXCLUDE_FROM_ALL)

add_library(spm_jni SHARED spm_jni.cpp)
target_link_libraries(spm_jni PRIVATE sentencepiece-static log android)
