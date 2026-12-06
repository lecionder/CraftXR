# libopenvr_api.so for Android arm64 = OpenComposite (QuestCraft fork, GPL-3.0-or-later) + CraftXR's
# host glue (craftxr_openvr_glue.cpp). Built by tools/build-opencomposite.ps1; output goes to
# android/native-out. On Android OpenComposite builds static libraries and expects the host to provide
# the OpenXR loader and the global `pojav_environ` (JavaVM/activity + EGL handles); the glue does that.
cmake_minimum_required(VERSION 3.22)
project(craftxr_openvr C CXX)
set(CMAKE_CXX_STANDARD 20)  # OpenComposite uses concepts

add_subdirectory(${OC_SRC} opencomposite EXCLUDE_FROM_ALL)

add_library(openxr_loader SHARED IMPORTED)
set_target_properties(openxr_loader PROPERTIES IMPORTED_LOCATION ${OPENXR_LOADER_SO})

add_library(openvr_api SHARED craftxr_openvr_glue.cpp)
target_include_directories(openvr_api PRIVATE ${OC_SRC}/DrvOpenXR ${OC_SRC}/OpenOVR ${OC_SRC})
target_compile_options(openvr_api PRIVATE -fvisibility=hidden -Wall)
# Same configuration DrvOpenXR is compiled with, so environ.h's struct layout matches exactly.
target_compile_definitions(openvr_api PRIVATE -DSUPPORT_VK -DSUPPORT_GLES)
target_include_directories(openvr_api PRIVATE ${CMAKE_CURRENT_BINARY_DIR}/opencomposite)
# Whole OCOVR archive: it holds the exported VR_* entry points LWJGL resolves by name.
target_link_libraries(openvr_api PRIVATE
    -Wl,--whole-archive OCOVR -Wl,--no-whole-archive
    -Wl,--start-group OCCore DrvOpenXR -Wl,--end-group
    OpenVR Vulkan OpenXR glm
    openxr_loader EGL GLESv3 vulkan android log dl)
# Export only the OpenVR entry points and the glue (exports.map); static libc++ stays private.
target_link_options(openvr_api PRIVATE -Wl,-Bsymbolic -Wl,-Bsymbolic-functions -Wl,-z,defs -Wl,--version-script=${CMAKE_CURRENT_SOURCE_DIR}/exports.map)
