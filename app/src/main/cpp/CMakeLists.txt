cmake_minimum_required(VERSION 3.22)
project(cukurwhisper LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
# Pustaka statis whisper/ggml ditautkan ke .so, jadi harus position-independent.
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

# whisper.cpp dikunci ke tag v1.9.6 (commit 96ec4d9823e9d0211944172da35f9f29134af990).
# Untuk build offline/uji lokal: -DFETCHCONTENT_SOURCE_DIR_WHISPER=/path/ke/whisper.cpp
include(FetchContent)
FetchContent_Declare(
    whisper
    GIT_REPOSITORY https://github.com/ggml-org/whisper.cpp.git
    GIT_TAG v1.9.6
    GIT_SHALLOW TRUE
)

# Hanya pustaka intinya: tanpa contoh, tes, server, OpenMP, atau pengoptimalan khusus CPU build.
# Beberapa varian CPU ARM dibangun sekaligus; ggml memilih yang cocok saat app berjalan.
set(BUILD_SHARED_LIBS ON CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL ON CACHE BOOL "" FORCE)
set(GGML_CPU_ALL_VARIANTS ON CACHE BOOL "" FORCE)
set(WHISPER_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
FetchContent_MakeAvailable(whisper)

add_library(cukurwhisper SHARED jni_whisper.cpp)
target_link_libraries(cukurwhisper PRIVATE whisper ggml)

if (ANDROID)
    find_library(LOG_LIB log)
    target_link_libraries(cukurwhisper PRIVATE ${LOG_LIB})
    target_compile_options(cukurwhisper PRIVATE -O3 -fvisibility=hidden)
    target_link_options(cukurwhisper PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL)
endif ()
