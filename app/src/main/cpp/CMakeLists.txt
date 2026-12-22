cmake_minimum_required(VERSION 3.22.1)

project(mclauncher_native LANGUAGES CXX)

add_library(jvm_bridge SHARED
    jvm_bridge.cpp
)

target_compile_features(jvm_bridge PRIVATE cxx_std_17)
target_compile_options(jvm_bridge PRIVATE -Wall -Wextra -Werror)
