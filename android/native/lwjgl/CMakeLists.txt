# LWJGL 3.3.3 natives for Android arm64 (BSD-3-Clause sources from upstream/lwjgl3) plus libffi
# (MIT, upstream/libffi). Built by tools/build-lwjgl.ps1; output goes to android/native-out.
# Minecraft's own LWJGL jars are used unchanged; only the JNI side is rebuilt for bionic.
cmake_minimum_required(VERSION 3.22)
project(craftxr_lwjgl C ASM)

set(LWJGL ${LWJGL_SRC}/modules/lwjgl)
set(FFI ${LIBFFI_SRC})

add_compile_options(-O2 -fPIC -fvisibility=hidden -w -DNDEBUG -DLWJGL_LINUX -DLWJGL_arm64
                    -D_GNU_SOURCE -U_FORTIFY_SOURCE -D_FORTIFY_SOURCE=0
                    -Wno-error=implicit-function-declaration -Wno-error=int-conversion
                    -Wno-error=incompatible-function-pointer-types)  # LWJGL targets GCC; clang 18 is stricter
set(CMAKE_C_STANDARD 11)

# ---- libffi (static, aarch64) ---------------------------------------------------------------
add_library(ffi STATIC
    ${FFI}/src/prep_cif.c ${FFI}/src/types.c ${FFI}/src/raw_api.c ${FFI}/src/java_raw_api.c
    ${FFI}/src/closures.c ${FFI}/src/tramp.c ${FFI}/src/aarch64/ffi.c ${FFI}/src/aarch64/sysv.S)
# LWJGL's ffi.h/ffitarget.h first, so libffi is built with exactly the ABI LWJGL's JNI code sees.
target_include_directories(ffi PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}/config
    ${LWJGL}/core/src/main/c/libffi ${LWJGL}/core/src/main/c/libffi/aarch64
    ${FFI}/include ${FFI}/src/aarch64)

# ---- liblwjgl (core) -----------------------------------------------------------------------
file(GLOB CORE_SRC ${LWJGL}/core/src/main/c/*.c ${LWJGL}/core/src/generated/c/*.c
                   ${LWJGL}/core/src/generated/c/linux/*.c)
list(FILTER CORE_SRC EXCLUDE REGEX "liburing")  # io_uring bindings: not used by Minecraft
add_library(lwjgl SHARED ${CORE_SRC})
target_include_directories(lwjgl PRIVATE ${LWJGL}/core/src/main/c ${LWJGL}/core/src/main/c/linux
    ${LWJGL}/core/src/main/c/libffi ${LWJGL}/core/src/main/c/libffi/aarch64)
target_link_libraries(lwjgl PRIVATE ffi dl log)

function(lwjgl_module name)
    add_library(lwjgl_${name} SHARED ${ARGN})
    target_include_directories(lwjgl_${name} PRIVATE ${LWJGL}/core/src/main/c ${LWJGL}/core/src/main/c/linux
        ${LWJGL}/${name}/src/main/c)
    target_link_libraries(lwjgl_${name} PRIVATE dl m)
endfunction()

file(GLOB GL_SRC ${LWJGL}/opengl/src/generated/c/*.c)
list(FILTER GL_SRC EXCLUDE REGEX "WGL")
lwjgl_module(opengl ${GL_SRC})

file(GLOB STB_SRC ${LWJGL}/stb/src/generated/c/*.c)
lwjgl_module(stb ${STB_SRC})

file(GLOB TINYFD_SRC ${LWJGL}/tinyfd/src/main/c/*.c ${LWJGL}/tinyfd/src/generated/c/*.c)
lwjgl_module(tinyfd ${TINYFD_SRC})

# OpenVR bindings (Vivecraft's MCOpenVR). Only the struct-by-value helpers are native; the API itself
# comes from libopenvr_api.so (OpenComposite, built by tools/build-opencomposite.ps1).
file(GLOB OPENVR_SRC ${LWJGL}/openvr/src/generated/c/*.c)
lwjgl_module(openvr ${OPENVR_SRC})
