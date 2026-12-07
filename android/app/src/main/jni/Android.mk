# libcraftxr.so: starts the downloaded HotSpot JVM inside the ":game" process (Milestone 4).
LOCAL_PATH := $(call my-dir)

include $(CLEAR_VARS)
LOCAL_MODULE    := craftxr
LOCAL_SRC_FILES := jvm_launcher.c gl_probe.c openvr_host.c
LOCAL_CFLAGS    := -std=c11 -Wall -Wextra -Werror -O2 -fvisibility=hidden
LOCAL_LDLIBS    := -llog -ldl
include $(BUILD_SHARED_LIBRARY)

# libglfw.so: GLFW 3.4 API for LWJGL on Android (EGL pbuffer windows via MobileGlues).
include $(CLEAR_VARS)
LOCAL_MODULE    := glfw
LOCAL_SRC_FILES := glfw/craftxr_glfw.c
LOCAL_CFLAGS    := -std=gnu11 -Wall -Wextra -Werror -Wno-unused-parameter -O2 -fvisibility=hidden
LOCAL_LDLIBS    := -llog -ldl
include $(BUILD_SHARED_LIBRARY)

# libcraftxr_xr.so: OpenXR self-test (M5) against the Khronos loader (prefab package "OpenXR").
include $(CLEAR_VARS)
LOCAL_MODULE    := craftxr_xr
LOCAL_SRC_FILES := xr/xr_probe.c
LOCAL_CFLAGS    := -std=gnu11 -Wall -Wextra -Werror -Wno-missing-field-initializers -O2 -fvisibility=hidden
LOCAL_SHARED_LIBRARIES := openxr_loader
LOCAL_LDLIBS    := -llog -lEGL -lGLESv3 -lm
include $(BUILD_SHARED_LIBRARY)


# libcraftxrrec.so: H.264 recorder for the CraftXR Camera, loaded by the game JVM (CraftXR Tools' Recorder).
include $(CLEAR_VARS)
LOCAL_MODULE    := craftxrrec
LOCAL_SRC_FILES := rec/craftxr_rec.c
LOCAL_CFLAGS    := -std=gnu11 -Wall -Wextra -Werror -O3
LOCAL_LDLIBS    := -llog -lmediandk
include $(BUILD_SHARED_LIBRARY)

$(call import-module,prefab/OpenXR)
