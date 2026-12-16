cmake_minimum_required(VERSION 3.22.1)
project(vtns_jni C)

add_library(vtns_core SHARED IMPORTED)
set_target_properties(vtns_core PROPERTIES
    IMPORTED_LOCATION "${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/${ANDROID_ABI}/libvtns_core.so"
)

add_library(vtns_jni SHARED
    vtns_jni.c
)

target_compile_options(vtns_jni PRIVATE -O3 -Wall -Wextra -fvisibility=hidden -fdata-sections -ffunction-sections)
target_link_libraries(vtns_jni PRIVATE vtns_core log)
target_link_options(vtns_jni PRIVATE "-Wl,-z,max-page-size=16384" "-Wl,--gc-sections" "-Wl,--as-needed")
