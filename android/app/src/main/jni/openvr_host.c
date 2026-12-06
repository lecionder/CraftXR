// ART side of CraftXR's OpenVR (OpenComposite) setup, in the :game process.
//
// The game JVM boots in GameService behind the launcher panel, before any immersive activity exists. So:
//  1. nativeInit (before the JVM starts) loads libopenvr_api.so by absolute path (the JVM's later dlopen() of
//     the same path gets this instance), hands it ART's JavaVM settings and registers an activity provider.
//  2. When Vivecraft connects, OpenComposite calls the provider (craftxr_openvr_before_instance, patch 0008) on
//     the game's render thread. It calls OpenVrHost.awaitActivity(), which starts GameActivity and waits.
//  3. GameActivity calls nativeAttachActivity: a global reference to it goes to OpenComposite for
//     xrInitializeLoaderKHR / XR_KHR_android_create_instance.
#include <dlfcn.h>
#include <jni.h>
#include <stdio.h>
#include <android/log.h>

#define TAG "CraftXR/OpenVR"

typedef int (*set_android_fn)(JavaVM *vm, jobject activity);
typedef void (*set_refresh_fn)(float hz);
typedef void (*set_perf_fn)(int level);
typedef void (*set_provider_fn)(int (*provider)(void));

static JavaVM *g_vm;
static void *g_lib;
static jclass g_hostClass;          // dev.craftxr.launcher.OpenVrHost (global ref)
static jmethodID g_awaitActivity;   // static boolean awaitActivity()
static jobject g_activity;          // kept for the life of the :game process (it ends with the game)

/** Runs on the game's render thread (a native thread of the game JVM): attach it to ART and ask Java. */
static int provide_activity(void) {
    if (!g_vm || !g_hostClass || !g_awaitActivity) return -10;
    JNIEnv *env = NULL;
    if ((*g_vm)->GetEnv(g_vm, (void **) &env, JNI_VERSION_1_6) != JNI_OK) {
        JavaVMAttachArgs args = {JNI_VERSION_1_6, "craftxr-vr-start", NULL};
        if ((*g_vm)->AttachCurrentThread(g_vm, &env, &args) != JNI_OK) return -11;
        // Stays attached: OpenComposite attaches this thread to ART right after anyway.
    }
    jboolean ok = (*env)->CallStaticBooleanMethod(env, g_hostClass, g_awaitActivity);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionDescribe(env);
        (*env)->ExceptionClear(env);
        return -12;
    }
    return ok ? 0 : -1;
}

JNIEXPORT jstring JNICALL
Java_dev_craftxr_launcher_OpenVrHost_nativeInit(JNIEnv *env, jclass clazz, jstring libPath, jint refreshHz,
                                                 jint perfLevel) {
    char msg[512];
    const char *path = (*env)->GetStringUTFChars(env, libPath, NULL);
    void *lib = dlopen(path, RTLD_NOW | RTLD_GLOBAL);
    if (!lib) {
        snprintf(msg, sizeof msg, "dlopen %s failed: %s", path, dlerror());
        (*env)->ReleaseStringUTFChars(env, libPath, path);
        return (*env)->NewStringUTF(env, msg);
    }
    (*env)->ReleaseStringUTFChars(env, libPath, path);
    g_lib = lib;
    if ((*env)->GetJavaVM(env, &g_vm) != JNI_OK) return (*env)->NewStringUTF(env, "GetJavaVM failed");

    set_provider_fn set_provider = (set_provider_fn) dlsym(lib, "craftxr_openvr_set_activity_provider");
    if (!set_provider) return (*env)->NewStringUTF(env, "craftxr_openvr_set_activity_provider not exported");
    if (!g_hostClass) g_hostClass = (jclass) (*env)->NewGlobalRef(env, clazz);
    g_awaitActivity = (*env)->GetStaticMethodID(env, clazz, "awaitActivity", "()Z");
    if (!g_awaitActivity) {
        (*env)->ExceptionClear(env);
        return (*env)->NewStringUTF(env, "OpenVrHost.awaitActivity missing");
    }
    set_provider(provide_activity);

    set_refresh_fn set_refresh = (set_refresh_fn) dlsym(lib, "craftxr_openvr_set_refresh_rate");
    if (set_refresh) set_refresh((float) refreshHz);
    set_perf_fn set_perf = (set_perf_fn) dlsym(lib, "craftxr_openvr_set_perf_level");
    if (set_perf) set_perf((int) perfLevel);
    __android_log_print(ANDROID_LOG_INFO, TAG, "OpenComposite host info set (refresh %d Hz, perf level %d)",
                        (int) refreshHz, (int) perfLevel);
    return NULL;
}

JNIEXPORT jstring JNICALL
Java_dev_craftxr_launcher_OpenVrHost_nativeAttachActivity(JNIEnv *env, jclass clazz, jobject activity) {
    (void) clazz;
    char msg[256];
    if (!g_lib || !g_vm) return (*env)->NewStringUTF(env, "OpenVR host not initialised");
    set_android_fn set_android = (set_android_fn) dlsym(g_lib, "craftxr_openvr_set_android");
    if (!set_android) return (*env)->NewStringUTF(env, "craftxr_openvr_set_android not exported");
    if (g_activity) (*env)->DeleteGlobalRef(env, g_activity);
    g_activity = (*env)->NewGlobalRef(env, activity);
    int rc = set_android(g_vm, g_activity);
    if (rc != 0) {
        snprintf(msg, sizeof msg, "craftxr_openvr_set_android returned %d", rc);
        return (*env)->NewStringUTF(env, msg);
    }
    __android_log_print(ANDROID_LOG_INFO, TAG, "immersive activity handed to OpenComposite");
    return NULL;
}
