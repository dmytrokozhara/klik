cmake_minimum_required(VERSION 3.22.1)
project(klikwhisper C CXX)

# whisper.cpp is fetched at build time (pinned tag), so the repo stays small.
include(FetchContent)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "" FORCE)
# Phones since 2019 have dot-product and fp16 instructions; much faster than plain armv8.
set(GGML_CPU_ARM_ARCH "armv8.2-a+dotprod+fp16" CACHE STRING "" FORCE)

FetchContent_Declare(
    whisper
    GIT_REPOSITORY https://github.com/ggml-org/whisper.cpp.git
    GIT_TAG v1.7.5
    GIT_SHALLOW TRUE
)
FetchContent_MakeAvailable(whisper)

add_library(klikwhisper SHARED whisper_jni.cpp)
target_link_libraries(klikwhisper PRIVATE whisper log)
