// CraftXR host glue for OpenComposite on Android.
//
// Copyright (c) 2026 CraftXR contributors. MIT License (see LICENSE at the repository root).
// This file is CraftXR's own code. It is linked into libopenvr_api.so together with OpenComposite,
// which is GPL-3.0-or-later, so that library as a whole is distributed under GPL-3.0 terms
// (docs/THIRD_PARTY.md).
//
// On Android, OpenComposite does not create anything platform-specific itself. It reads two pointers
// from the host-provided global `pojav_environ` (layout in OpenComposite's DrvOpenXR/environ.h):
//   - OpenComposite_Android_Create_Info: ART's JavaVM + the activity, for xrInitializeLoaderKHR and
//     XR_KHR_android_create_instance;
//   - OpenComposite_Android_GLES_Binding_Info: the EGL display/config/context the game renders with,
//     for the OpenXR session's graphics binding.
// The first is filled from the ART side (GameActivity -> libcraftxr -> craftxr_openvr_set_android), when
// OpenComposite asks for it (craftxr_openvr_before_instance); the second from the game's render thread once its
// GL context is current.

#include <jni.h>
#include <EGL/egl.h>
#include <GLES3/gl3.h>
#include <android/log.h>

#include "environ.h"

#define TAG "CraftXR/OpenVR"
#define EXPORT extern "C" __attribute__((visibility("default")))

static pojav_environ_s g_environ;
struct pojav_environ_s *pojav_environ = &g_environ;

static XrInstanceCreateInfoAndroidKHR g_createInfo = { XR_TYPE_INSTANCE_CREATE_INFO_ANDROID_KHR };
static XrGraphicsBindingOpenGLESAndroidKHR g_glesBinding = { XR_TYPE_GRAPHICS_BINDING_OPENGL_ES_ANDROID_KHR };

// Called on the ART side before the game JVM starts. `activity` must be a JNI global reference that
// outlives the OpenVR session. Returns 0 on success.
EXPORT int craftxr_openvr_set_android(JavaVM *artVm, jobject activity)
{
	if (!artVm || !activity)
		return -1;
	g_createInfo.next = nullptr;
	g_createInfo.applicationVM = artVm;
	g_createInfo.applicationActivity = activity;
	g_environ.dalvikJavaVMPtr = artVm;
	g_environ.activity = activity;
	g_environ.OpenComposite_Android_Create_Info = &g_createInfo;
	__android_log_print(ANDROID_LOG_INFO, TAG, "Android create info set (vm=%p)", artVm);
	return 0;
}

// The game JVM boots in a service behind the launcher panel (no activity yet): the host sets ART's JavaVM first
// and a provider that starts the immersive activity when OpenComposite is about to create the OpenXR instance
// (patch 0008). The provider blocks until craftxr_openvr_set_android has run, or fails after a timeout.
typedef int (*activity_provider_fn)(void);
static activity_provider_fn g_activityProvider;

EXPORT void craftxr_openvr_set_activity_provider(activity_provider_fn provider)
{
	g_activityProvider = provider;
}

// Called by OpenComposite right before it reads OpenComposite_Android_Create_Info. Returns 0 when the create
// info is set.
EXPORT int craftxr_openvr_before_instance(void)
{
	if (g_environ.OpenComposite_Android_Create_Info)
		return 0;
	if (!g_activityProvider) {
		__android_log_print(ANDROID_LOG_ERROR, TAG, "no activity and no activity provider");
		return -1;
	}
	__android_log_print(ANDROID_LOG_INFO, TAG, "VR starting: asking the host for the immersive activity");
	int rc = g_activityProvider();
	if (rc != 0 || !g_environ.OpenComposite_Android_Create_Info) {
		__android_log_print(ANDROID_LOG_ERROR, TAG, "activity provider failed (%d)", rc);
		return rc != 0 ? rc : -2;
	}
	return 0;
}

static float g_refreshRate = 0;

// Display refresh rate the launcher asks for (Hz); OpenComposite picks the closest supported rate when the
// session starts (patch 0004). 0 = runtime's highest.
EXPORT void craftxr_openvr_set_refresh_rate(float hz)
{
	g_refreshRate = hz;
}

EXPORT float craftxr_openvr_refresh_rate(void)
{
	return g_refreshRate;
}

// XR_EXT_performance_settings level for CPU and GPU (patch 0007): 25 = sustained low (saves battery and heat),
// 50 = sustained high (OpenComposite's default).
static int g_perfLevel = 50;

EXPORT void craftxr_openvr_set_perf_level(int level)
{
	if (level == 25 || level == 50) g_perfLevel = level;
}

EXPORT int craftxr_openvr_perf_level(void)
{
	return g_perfLevel;
}

// Captures the EGL objects of the GL context current on the calling thread (the real GLES context
// under MobileGlues). Must run on the render thread before the first VRCompositor Submit.
// Returns 0 on success, a negative value if no context is current or the config cannot be found.
EXPORT int craftxr_openvr_bind_current_egl(void)
{
	EGLDisplay display = eglGetCurrentDisplay();
	EGLContext context = eglGetCurrentContext();
	if (display == EGL_NO_DISPLAY || context == EGL_NO_CONTEXT) {
		__android_log_print(ANDROID_LOG_ERROR, TAG, "bind_current_egl: no current EGL context");
		return -1;
	}
	EGLint configId = 0;
	if (!eglQueryContext(display, context, EGL_CONFIG_ID, &configId)) {
		__android_log_print(ANDROID_LOG_ERROR, TAG, "eglQueryContext(EGL_CONFIG_ID) failed: 0x%x", eglGetError());
		return -2;
	}
	const EGLint attribs[] = { EGL_CONFIG_ID, configId, EGL_NONE };
	EGLConfig config = nullptr;
	EGLint count = 0;
	if (!eglChooseConfig(display, attribs, &config, 1, &count) || count < 1) {
		__android_log_print(ANDROID_LOG_ERROR, TAG, "no EGLConfig with id %d (0x%x)", configId, eglGetError());
		return -3;
	}
	g_glesBinding.next = nullptr;
	g_glesBinding.display = display;
	g_glesBinding.config = config;
	g_glesBinding.context = context;
	g_environ.OpenComposite_Android_GLES_Binding_Info = &g_glesBinding;
	__android_log_print(ANDROID_LOG_INFO, TAG, "GLES binding set (display=%p context=%p config id %d)",
	    display, context, configId);
	return 0;
}

// QuestCraft's Vivecraft fork calls this from OpenVRStereoRenderer once its eye textures exist.
EXPORT JNIEXPORT void JNICALL Java_org_vivecraft_util_VLoader_setEGLGlobal(JNIEnv *, jclass)
{
	craftxr_openvr_bind_current_egl();
}

// Self-test helper: reads the centre pixel of GL texture `tex` through the *native GLES* API, i.e. the same
// texture name OpenComposite's GLES compositor copies from (glCopyImageSubData). If the GL layer
// (MobileGlues) renamed textures, this would read a different texture. Returns 0xRRGGBBAA, or -1.
EXPORT JNIEXPORT jint JNICALL Java_dev_craftxr_probe_OpenVrProbe_nativeGlesPixel(JNIEnv *, jclass, jint tex, jint w, jint h)
{
	GLint prevRead = 0;
	glGetIntegerv(GL_READ_FRAMEBUFFER_BINDING, &prevRead);
	GLuint fbo = 0;
	glGenFramebuffers(1, &fbo);
	glBindFramebuffer(GL_READ_FRAMEBUFFER, fbo);
	glFramebufferTexture2D(GL_READ_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, (GLuint)tex, 0);
	jint result = -1;
	if (glCheckFramebufferStatus(GL_READ_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) {
		unsigned char px[4] = { 0, 0, 0, 0 };
		glReadPixels(w / 2, h / 2, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, px);
		result = (jint)(((unsigned)px[0] << 24) | ((unsigned)px[1] << 16) | ((unsigned)px[2] << 8) | px[3]);
	} else {
		__android_log_print(ANDROID_LOG_ERROR, TAG, "texture %d is not readable through GLES", tex);
	}
	glBindFramebuffer(GL_READ_FRAMEBUFFER, (GLuint)prevRead);
	glDeleteFramebuffers(1, &fbo);
	return result;
}

// CraftXR's OpenVR self-test (probe jar) uses the same hook.
EXPORT JNIEXPORT jint JNICALL Java_dev_craftxr_probe_OpenVrProbe_nativeBindEgl(JNIEnv *, jclass)
{
	return craftxr_openvr_bind_current_egl();
}
