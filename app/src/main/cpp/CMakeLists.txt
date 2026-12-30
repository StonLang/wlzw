cmake_minimum_required(VERSION 3.18)
project(uvc_iso CXX)

add_library(uvc_iso SHARED uvc_iso.cpp)

find_library(log-lib log)
target_link_libraries(uvc_iso ${log-lib})
