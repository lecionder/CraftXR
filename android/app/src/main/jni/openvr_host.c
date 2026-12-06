// ART side of CraftXR's OpenVR (OpenComposite) setup. Runs in GameActivity's process before the game
// JVM starts: loads libopenvr_api.so by absolute path (the JVM's later dlopen() of the same path gets
// this instance) and hands it ART's JavaVM and a global reference to the activity, which OpenXR needs
// for xrInitializeLoaderKHR / XR_KHR_android_create_instance.
#include <dlfcn.h>
#include <jni.h>
#include <stdio.h>
#include <android/log.h>

#define TAG "CraftXR/OpenVR"

typedef int (*set_android_fn)(JavaVM *vm, jobject activity);
typedef void (*set_refresh_fn)(float hz);
typedef void (*set_perf_fn)(int level);

static jobject g_activity;  // kept for the life of the :game process (it ends with the game)

JNIEXPORT jstring JNICALL
Java_dev_craftxr_launcher_OpenVrHost_nativeInit(JNIEnv *env, jclass clazz, jobject activity, jstring libPath,
                                                 jint refreshHz, jint perfLevel) {
    (void) clazz;
    char msg[512];
    const char *path = (*env)->GetStringUTFChars(env, libPath, NULL);
    void *lib = dlopen(path, RTLD_NOW | RTLD_GLOBAL);
    if (!lib) {
        snprintf(msg, sizeof msg, "dlopen %s failed: %s", path, dlerror());
        (*env)->ReleaseStringUTFChars(env, libPath, path);
        return (*env)->NewStringUTF(env, msg);
    }
    (*env)->ReleaseStringUTFChars(env, libPath, path);
    set_android_fn set_android = (set_android_fn) dlsym(lib, "craftxr_openvr_set_android");
    if (!set_android) return (*env)->NewStringUTF(env, "craftxr_openvr_set_android not exported");

    JavaVM *vm = NULL;
    if ((*env)->GetJavaVM(env, &vm) != JNI_OK) return (*env)->NewStringUTF(env, "GetJavaVM failed");
    if (g_activity) (*env)->DeleteGlobalRef(env, g_activity);
    g_activity = (*env)->NewGlobalRef(env, activity);
    int rc = set_android(vm, g_activity);
    if (rc != 0) {
        snprintf(msg, sizeof msg, "craftxr_openvr_set_android returned %d", rc);
        return (*env)->NewStringUTF(env, msg);
    }
    set_refresh_fn set_refresh = (set_refresh_fn) dlsym(lib, "craftxr_openvr_set_refresh_rate");
    if (set_refresh) set_refresh((float) refreshHz);
    set_perf_fn set_perf = (set_perf_fn) dlsym(lib, "craftxr_openvr_set_perf_level");
    if (set_perf) set_perf((int) perfLevel);
    __android_log_print(ANDROID_LOG_INFO, TAG, "OpenComposite host info set (refresh %d Hz, perf level %d)",
                        (int) refreshHz, (int) perfLevel);
    return NULL;
}
