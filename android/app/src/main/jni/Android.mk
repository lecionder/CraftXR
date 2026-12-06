# libcraftxr.so: starts the downloaded HotSpot JVM inside the ":game" process (Milestone 4).
LOCAL_PATH := $(call my-dir)

include $(CLEAR_VARS)
LOCAL_MODULE    := craftxr
LOCAL_SRC_FILES := jvm_launcher.c gl_probe.c
LOCAL_CFLAGS    := -std=c11 -Wall -Wextra -Werror -O2 -fvisibility=hidden
LOCAL_LDLIBS    := -llog -ldl
include $(BUILD_SHARED_LIBRARY)
