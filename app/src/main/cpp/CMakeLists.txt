cmake_minimum_required(VERSION 3.10)
project("nontontv_native" LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(nontontv_native SHARED jni_bridge.cpp)

target_include_directories(nontontv_native PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})
target_compile_options(nontontv_native PRIVATE -O2 -Wall -fvisibility=hidden)

# jnigraphics: membaca piksel Bitmap (warna dominan logo)
find_library(jnigraphics-lib jnigraphics)
target_link_libraries(nontontv_native ${jnigraphics-lib})
