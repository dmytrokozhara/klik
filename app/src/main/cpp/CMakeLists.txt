cmake_minimum_required(VERSION 3.22.1)
project(klik C CXX)

# Hunspell is fetched at build time (pinned tag), so the repo stays small.
include(FetchContent)
set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} -march=armv8.2-a+dotprod+fp16")
set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -march=armv8.2-a+dotprod+fp16")

# --- Whisper (whisper.cpp, CPU) for languages Parakeet doesn't know ----------------------
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "" FORCE)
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
