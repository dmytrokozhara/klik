cmake_minimum_required(VERSION 3.22.1)
project(klikwhisper C CXX)

# whisper.cpp is fetched at build time (pinned tag), so the repo stays small.
include(FetchContent)
# Every phone that runs these models has dot-product and fp16 instructions; without them
# whisper.cpp falls back to plain ARMv8 code, several times slower.
set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} -march=armv8.2-a+dotprod+fp16")
set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -march=armv8.2-a+dotprod+fp16")
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "" FORCE)

# --- GPU through Vulkan -------------------------------------------------------------------
# whisper.cpp runs on the phone's GPU through Vulkan; if the GPU can't be used it runs on the CPU.
# Building it needs: C++ Vulkan headers (vulkan.hpp; CI passes them in VULKAN_HEADERS), the shader
# compiler that ships with the NDK, and a known place for the host-side shader generator.
if(DEFINED ENV{VULKAN_HEADERS} AND EXISTS "$ENV{VULKAN_HEADERS}/include/vulkan/vulkan.hpp")
    set(GGML_VULKAN ON CACHE BOOL "" FORCE)
    set(CMAKE_C_FLAGS "-I$ENV{VULKAN_HEADERS}/include ${CMAKE_C_FLAGS}")
    set(CMAKE_CXX_FLAGS "-I$ENV{VULKAN_HEADERS}/include ${CMAKE_CXX_FLAGS}")
    set(Vulkan_INCLUDE_DIR "$ENV{VULKAN_HEADERS}/include" CACHE PATH "" FORCE)
    file(GLOB KLIK_GLSLC "${ANDROID_NDK}/shader-tools/*/glslc")
    list(GET KLIK_GLSLC 0 KLIK_GLSLC)
    set(Vulkan_GLSLC_EXECUTABLE "${KLIK_GLSLC}" CACHE FILEPATH "" FORCE)
    set(CMAKE_RUNTIME_OUTPUT_DIRECTORY "${CMAKE_BINARY_DIR}/bin")
    message(STATUS "Klik: Whisper with Vulkan, glslc ${KLIK_GLSLC}")
else()
    message(STATUS "Klik: Whisper CPU only (no VULKAN_HEADERS)")
endif()

FetchContent_Declare(
    whisper
    GIT_REPOSITORY https://github.com/ggml-org/whisper.cpp.git
    GIT_TAG v1.7.5
    GIT_SHALLOW TRUE
)
FetchContent_MakeAvailable(whisper)

add_library(klikwhisper SHARED whisper_jni.cpp)
target_link_libraries(klikwhisper PRIVATE whisper log)

# --- Spell checking: Hunspell with the Ukrainian (dict_uk) and English dictionaries ------
# Hunspell has no CMake build of its own, so its sources are compiled here directly.
FetchContent_Declare(hunspell
    GIT_REPOSITORY https://github.com/hunspell/hunspell.git
    GIT_TAG v1.7.2
    GIT_SHALLOW TRUE
)
FetchContent_GetProperties(hunspell)
if(NOT hunspell_POPULATED)
    FetchContent_Populate(hunspell)
endif()
file(GLOB HUNSPELL_SOURCES "${hunspell_SOURCE_DIR}/src/hunspell/*.cxx")
add_library(hunspell STATIC ${HUNSPELL_SOURCES})
target_include_directories(hunspell PUBLIC "${hunspell_SOURCE_DIR}/src/hunspell")
target_compile_definitions(hunspell PUBLIC HUNSPELL_STATIC)

add_library(klikspell SHARED spell_jni.cpp)
target_link_libraries(klikspell PRIVATE hunspell log)
