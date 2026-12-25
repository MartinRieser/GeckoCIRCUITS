cmake_minimum_required(VERSION 3.16)
project(pmsm_foc_c C)

set(CMAKE_C_STANDARD 99)
add_library(pmsm_foc SHARED pmsm_foc.c)
target_include_directories(pmsm_foc PRIVATE "${CMAKE_CURRENT_SOURCE_DIR}/../../../backend/gecko-simulation-core/src/main/resources/gecko/nativec")
if(UNIX)
    target_link_libraries(pmsm_foc m)
endif()
