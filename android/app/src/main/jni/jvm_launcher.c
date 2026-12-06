/*
 * CraftXR - JVM bootstrap for the ":game" process.
 *
 * Loads HotSpot (lib/server/libjvm.so) from a JRE downloaded into app-private storage, creates
 * a Java VM on a dedicated thread with a large stack, runs a main class, and forwards the JVM's
 * stdout/stderr and HotSpot's own messages to logcat and the game log file.
 *
 * Original CraftXR code. (Approach informed by public documentation of the JNI Invocation API;
 * no code copied from PojavLauncher/Pojlib.)
 */
#define _GNU_SOURCE
#include <android/log.h>
#include <dlfcn.h>
#include <errno.h>
#include <jni.h>
#include <limits.h>
#include <pthread.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#define TAG "CraftXR/JVM"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

/* The NDK's jni.h stops at 1.6; HotSpot accepts 1.8 (same struct layout). */
#ifndef JNI_VERSION_1_8
#define JNI_VERSION_1_8 0x00010008
#endif

typedef jint (JNICALL *create_vm_fn)(JavaVM **, void **, void *);
typedef void (*update_ld_path_fn)(const char *);

static FILE *g_log;
static pthread_mutex_t g_log_lock = PTHREAD_MUTEX_INITIALIZER;
static int g_pipe[2] = {-1, -1};
static pthread_t g_pump;
static int g_pump_started;

/* ---- logging -------------------------------------------------------------------------- */

static void log_line(int prio, const char *line) {
    __android_log_write(prio, TAG, line);
    pthread_mutex_lock(&g_log_lock);
    if (g_log) {
        fputs(line, g_log);
        fputc('\n', g_log);
        fflush(g_log);
    }
    pthread_mutex_unlock(&g_log_lock);
}

static void log_fmt(int prio, const char *fmt, ...) {
    char buf[1024];
    va_list ap;
    va_start(ap, fmt);
    vsnprintf(buf, sizeof buf, fmt, ap);
    va_end(ap);
    log_line(prio, buf);
}

/* Reads the JVM's stdout/stderr pipe line by line. */
static void *pump_main(void *unused) {
    (void) unused;
    char buf[4096];
    size_t used = 0;
    for (;;) {
        ssize_t n = read(g_pipe[0], buf + used, sizeof buf - 1 - used);
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) break;
        used += (size_t) n;
        buf[used] = 0;
        char *start = buf, *nl;
        while ((nl = strchr(start, '\n')) != NULL) {
            *nl = 0;
            log_line(ANDROID_LOG_INFO, start);
            start = nl + 1;
        }
        used = strlen(start);
        if (used == sizeof buf - 1) { /* overlong line: flush as is */
            log_line(ANDROID_LOG_INFO, start);
            used = 0;
        } else {
            memmove(buf, start, used);
        }
    }
    if (used) { buf[used] = 0; log_line(ANDROID_LOG_INFO, buf); }
    return NULL;
}

static void open_log(const char *path) {
    pthread_mutex_lock(&g_log_lock);
    if (!g_log && path) g_log = fopen(path, "ae");
    pthread_mutex_unlock(&g_log_lock);
    if (g_pump_started) return;
    if (pipe(g_pipe) != 0) { LOGE("pipe: %s", strerror(errno)); return; }
    setvbuf(stdout, NULL, _IOLBF, 0);
    setvbuf(stderr, NULL, _IONBF, 0);
    dup2(g_pipe[1], STDOUT_FILENO);
    dup2(g_pipe[1], STDERR_FILENO);
    if (pthread_create(&g_pump, NULL, pump_main, NULL) == 0) g_pump_started = 1;
}

static void flush_output(void) {
    fflush(stdout);
    fflush(stderr);
    usleep(150 * 1000); /* let the pump drain the last lines */
}

/* ---- HotSpot hooks ------------------------------------------------------------------------ */

static jint JNICALL hook_vfprintf(FILE *fp, const char *fmt, va_list args) {
    (void) fp;
    char buf[2048];
    int n = vsnprintf(buf, sizeof buf, fmt, args);
    size_t len = strlen(buf);
    while (len && (buf[len - 1] == '\n' || buf[len - 1] == '\r')) buf[--len] = 0;
    if (len) log_line(ANDROID_LOG_INFO, buf);
    return n;
}

static void JNICALL hook_exit(jint code) {
    log_fmt(ANDROID_LOG_INFO, "[craftxr] JVM called exit(%d)", (int) code);
    flush_output();
}

static void JNICALL hook_abort(void) {
    log_line(ANDROID_LOG_ERROR, "[craftxr] JVM aborted");
    flush_output();
}

/* ---- launch ------------------------------------------------------------------------------- */

typedef struct {
    char *java_home;
    char **opts;
    int nopts;
    char *main_class;
    char **args;
    int nargs;
    int result;
    char error[512];
} launch_t;

static void set_linker_path(const char *path) {
    void *libdl = dlopen("libdl.so", RTLD_NOW);
    update_ld_path_fn fn = NULL;
    if (libdl) {
        fn = (update_ld_path_fn) dlsym(libdl, "android_update_LD_LIBRARY_PATH");
        if (!fn) fn = (update_ld_path_fn) dlsym(libdl, "__loader_android_update_LD_LIBRARY_PATH");
    }
    if (fn) {
        fn(path);
        log_fmt(ANDROID_LOG_INFO, "[craftxr] linker search path: %s", path);
    } else {
        log_line(ANDROID_LOG_WARN, "[craftxr] cannot update linker search path; relying on absolute loads");
    }
}

/*
 * JRE libraries name their dependencies by soname (libnio.so NEEDS libnet.so). In an app's
 * class-loader linker namespace the search path cannot be changed after start-up, so load the
 * JRE's own libraries up front by absolute path: later sonamed lookups then match the already
 * loaded copies. Several passes resolve ordering; desktop-only AWT/X11 libraries are skipped.
 */
static const char *const PRELOAD[] = {
    "libjli.so", "libjava.so", "libverify.so", "libzip.so", "libjimage.so", "libnet.so", "libnio.so",
    "libextnet.so", "libprefs.so", "libmanagement.so", "libmanagement_ext.so", "libinstrument.so",
    "libj2pkcs11.so", "libj2gss.so", "libjaas.so", "libsyslookup.so", "librmi.so", "libsctp.so",
    NULL
};

static void preload_jre_libs(const char *java_home) {
    int count = 0;
    for (int i = 0; PRELOAD[i]; i++) count++;
    char done[64] = {0};
    int loaded = 0;
    for (int pass = 0; pass < 4 && loaded < count; pass++) {
        for (int i = 0; PRELOAD[i]; i++) {
            if (done[i]) continue;
            char path[PATH_MAX];
            snprintf(path, sizeof path, "%s/lib/%s", java_home, PRELOAD[i]);
            if (access(path, R_OK) != 0) { done[i] = 1; loaded++; continue; } /* not in this build */
            if (dlopen(path, RTLD_NOW | RTLD_GLOBAL)) {
                done[i] = 1;
                loaded++;
            } else if (pass == 3) {
                log_fmt(ANDROID_LOG_WARN, "[craftxr] preload %s failed: %s", PRELOAD[i], dlerror());
            }
        }
    }
}

static void *vm_thread(void *p) {
    launch_t *L = (launch_t *) p;
    char path[PATH_MAX];
    snprintf(path, sizeof path, "%s/lib/server/libjvm.so", L->java_home);
    void *libjvm = dlopen(path, RTLD_NOW | RTLD_GLOBAL);
    if (!libjvm) {
        snprintf(L->error, sizeof L->error, "dlopen libjvm failed: %s", dlerror());
        L->result = -10;
        return NULL;
    }
    preload_jre_libs(L->java_home);
    create_vm_fn create = (create_vm_fn) dlsym(libjvm, "JNI_CreateJavaVM");
    if (!create) {
        snprintf(L->error, sizeof L->error, "JNI_CreateJavaVM not found");
        L->result = -11;
        return NULL;
    }

    JavaVMOption *opts = calloc((size_t) L->nopts + 3, sizeof(JavaVMOption));
    int n = 0;
    for (int i = 0; i < L->nopts; i++) opts[n++].optionString = L->opts[i];
    opts[n].optionString = "vfprintf"; opts[n++].extraInfo = (void *) hook_vfprintf;
    opts[n].optionString = "exit";     opts[n++].extraInfo = (void *) hook_exit;
    opts[n].optionString = "abort";    opts[n++].extraInfo = (void *) hook_abort;

    JavaVMInitArgs init;
    memset(&init, 0, sizeof init);
    init.version = JNI_VERSION_1_8;
    init.nOptions = n;
    init.options = opts;
    init.ignoreUnrecognized = JNI_FALSE;

    JavaVM *vm = NULL;
    JNIEnv *env = NULL;
    log_line(ANDROID_LOG_INFO, "[craftxr] creating Java VM");
    jint rc = create(&vm, (void **) &env, &init);
    free(opts);
    if (rc != JNI_OK) {
        snprintf(L->error, sizeof L->error, "JNI_CreateJavaVM failed (%d)", (int) rc);
        L->result = -20;
        return NULL;
    }
    log_line(ANDROID_LOG_INFO, "[craftxr] Java VM created");

    for (char *c = L->main_class; *c; c++) if (*c == '.') *c = '/';
    jclass cls = (*env)->FindClass(env, L->main_class);
    jmethodID mid = cls ? (*env)->GetStaticMethodID(env, cls, "main", "([Ljava/lang/String;)V") : NULL;
    if (!mid) {
        (*env)->ExceptionDescribe(env);
        snprintf(L->error, sizeof L->error, "main class not found: %s", L->main_class);
        L->result = -30;
    } else {
        jclass strCls = (*env)->FindClass(env, "java/lang/String");
        jobjectArray jargs = (*env)->NewObjectArray(env, L->nargs, strCls, NULL);
        for (int i = 0; i < L->nargs; i++) {
            jstring s = (*env)->NewStringUTF(env, L->args[i]);
            (*env)->SetObjectArrayElement(env, jargs, i, s);
            (*env)->DeleteLocalRef(env, s);
        }
        (*env)->CallStaticVoidMethod(env, cls, mid, jargs);
        if ((*env)->ExceptionCheck(env)) {
            (*env)->ExceptionDescribe(env);
            snprintf(L->error, sizeof L->error, "main threw an exception");
            L->result = 1;
        } else {
            L->result = 0;
        }
    }
    log_line(ANDROID_LOG_INFO, "[craftxr] waiting for non-daemon threads (DestroyJavaVM)");
    (*vm)->DestroyJavaVM(vm);
    log_fmt(ANDROID_LOG_INFO, "[craftxr] Java VM finished, result %d", L->result);
    return NULL;
}

static char *dup_jstring(JNIEnv *env, jstring s) {
    if (!s) return strdup("");
    const char *c = (*env)->GetStringUTFChars(env, s, NULL);
    char *r = strdup(c);
    (*env)->ReleaseStringUTFChars(env, s, c);
    return r;
}

static char **dup_array(JNIEnv *env, jobjectArray a, int *count) {
    int n = a ? (*env)->GetArrayLength(env, a) : 0;
    char **out = calloc((size_t) n + 1, sizeof(char *));
    for (int i = 0; i < n; i++) {
        jstring s = (jstring) (*env)->GetObjectArrayElement(env, a, i);
        out[i] = dup_jstring(env, s);
        (*env)->DeleteLocalRef(env, s);
    }
    *count = n;
    return out;
}

static void free_array(char **a, int n) {
    for (int i = 0; i < n; i++) free(a[i]);
    free(a);
}

/*
 * int JvmBridge.nativeRun(String javaHome, String libraryPath, String[] vmOptions,
 *                         String mainClass, String[] args, String logFile, String[] errorOut)
 * Blocks until the VM is destroyed. Returns 0 on success, >0 if main threw, <0 on boot failure.
 * If Java code calls System.exit, the process ends inside the JVM (after the exit hook).
 */
JNIEXPORT jint JNICALL
Java_dev_craftxr_launcher_JvmBridge_nativeRun(JNIEnv *env, jclass clazz, jstring javaHome, jstring libraryPath,
                                              jobjectArray vmOptions, jstring mainClass, jobjectArray args,
                                              jstring logFile, jobjectArray errorOut) {
    (void) clazz;
    char *log_path = dup_jstring(env, logFile);
    open_log(log_path);
    free(log_path);

    launch_t L;
    memset(&L, 0, sizeof L);
    L.java_home = dup_jstring(env, javaHome);
    L.main_class = dup_jstring(env, mainClass);
    L.opts = dup_array(env, vmOptions, &L.nopts);
    L.args = dup_array(env, args, &L.nargs);
    L.result = -1;

    char *ld = dup_jstring(env, libraryPath);
    setenv("JAVA_HOME", L.java_home, 1);
    setenv("LD_LIBRARY_PATH", ld, 1);
    set_linker_path(ld);
    free(ld);

    pthread_attr_t attr;
    pthread_attr_init(&attr);
    pthread_attr_setstacksize(&attr, 8 * 1024 * 1024);
    pthread_t t;
    if (pthread_create(&t, &attr, vm_thread, &L) != 0) {
        snprintf(L.error, sizeof L.error, "pthread_create failed: %s", strerror(errno));
        L.result = -2;
    } else {
        pthread_join(t, NULL);
    }
    pthread_attr_destroy(&attr);
    if (L.error[0]) log_fmt(ANDROID_LOG_ERROR, "[craftxr] %s", L.error);
    flush_output();

    if (errorOut && (*env)->GetArrayLength(env, errorOut) > 0 && L.error[0]) {
        jstring e = (*env)->NewStringUTF(env, L.error);
        (*env)->SetObjectArrayElement(env, errorOut, 0, e);
    }
    jint result = L.result;
    free(L.java_home);
    free(L.main_class);
    free_array(L.opts, L.nopts);
    free_array(L.args, L.nargs);
    return result;
}

JNIEXPORT jint JNICALL
Java_dev_craftxr_launcher_JvmBridge_nativeChdir(JNIEnv *env, jclass clazz, jstring dir) {
    (void) clazz;
    const char *d = (*env)->GetStringUTFChars(env, dir, NULL);
    int rc = chdir(d) == 0 ? 0 : errno;
    log_fmt(rc ? ANDROID_LOG_ERROR : ANDROID_LOG_INFO, "chdir(%s) -> %s", d, rc ? strerror(rc) : "ok");
    (*env)->ReleaseStringUTFChars(env, dir, d);
    return rc;
}
