cmake_minimum_required(VERSION 3.28)
project(lsplant_bridge LANGUAGES C CXX)
set(CMAKE_CXX_STANDARD 23)

find_package(dobby REQUIRED CONFIG)
find_package(lsplant REQUIRED CONFIG)

add_library(bridge_xdl STATIC
    xdl/xdl.c xdl/xdl_iterate.c xdl/xdl_linker.c xdl/xdl_lzma.c xdl/xdl_util.c)
set_target_properties(bridge_xdl PROPERTIES POSITION_INDEPENDENT_CODE ON)
target_include_directories(bridge_xdl PUBLIC xdl/include)
target_compile_options(bridge_xdl PRIVATE -fvisibility=hidden)

# Match the local LSPlant prefab's C++ module interface, as the test module does.
get_property(lsplant_INCLUDE TARGET lsplant::lsplant PROPERTY INTERFACE_INCLUDE_DIRECTORIES)
file(GLOB_RECURSE lsplant_MODULES "${lsplant_INCLUDE}/*.ixx")
target_sources(lsplant::lsplant INTERFACE FILE_SET CXX_MODULES
    BASE_DIRS ${lsplant_INCLUDE} FILES ${lsplant_MODULES})
set_target_properties(lsplant::lsplant PROPERTIES
    IMPORTED_CXX_MODULES_COMPILE_FEATURES "cxx_std_23"
    IMPORTED_CXX_MODULES_INCLUDE_DIRECTORIES "${lsplant_INCLUDE}")

add_library(lsplant_bridge SHARED bridge.cpp hidden_api.cpp)
set_target_properties(lsplant_bridge PROPERTIES CXX_SCAN_FOR_MODULES ON)
target_compile_options(lsplant_bridge PRIVATE -Wall -Wextra -Werror)
target_link_options(lsplant_bridge PRIVATE "-Wl,-z,max-page-size=16384")
target_link_libraries(lsplant_bridge PRIVATE lsplant::lsplant dobby::dobby bridge_xdl log)
