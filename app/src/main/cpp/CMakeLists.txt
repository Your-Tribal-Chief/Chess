cmake_minimum_required(VERSION 3.22.1)
project(offline_arena_engine CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

# Official Stockfish 16 sources, unmodified. The network is shipped as an asset instead of being
# embedded, so the APK carries it once and not once per ABI.
file(GLOB_RECURSE SF_SOURCES ${CMAKE_SOURCE_DIR}/stockfish/src/*.cpp)

# Android only lets apps execute files from the native library directory, and only files named
# lib*.so are installed there, so the executable gets such a name.
add_executable(stockfish ${SF_SOURCES})
set_target_properties(stockfish PROPERTIES
    PREFIX "lib" OUTPUT_NAME "stockfish" SUFFIX ".so"
    RUNTIME_OUTPUT_DIRECTORY ${CMAKE_LIBRARY_OUTPUT_DIRECTORY})
target_compile_definitions(stockfish PRIVATE NDEBUG USE_PTHREADS NNUE_EMBEDDING_OFF)
target_compile_options(stockfish PRIVATE -O3 -fno-exceptions -w)
target_link_options(stockfish PRIVATE -Wl,-z,max-page-size=16384 -s)

if(ANDROID_ABI STREQUAL "arm64-v8a")
    target_compile_definitions(stockfish PRIVATE IS_64BIT USE_POPCNT USE_NEON=8)
elseif(ANDROID_ABI STREQUAL "armeabi-v7a")
    target_compile_definitions(stockfish PRIVATE USE_POPCNT USE_NEON=7)
    target_compile_options(stockfish PRIVATE -mfpu=neon)
elseif(ANDROID_ABI STREQUAL "x86_64")
    target_compile_definitions(stockfish PRIVATE IS_64BIT USE_POPCNT USE_SSE41 USE_SSSE3 USE_SSE2)
    target_compile_options(stockfish PRIVATE -msse4.1 -mssse3 -msse2 -mpopcnt)
endif()
