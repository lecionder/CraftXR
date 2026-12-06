/*
 * CraftXR GLFW - an implementation of the GLFW 3.4 C API for Android/Horizon OS.
 *
 * Minecraft talks to the window system only through LWJGL's GLFW binding, which loads a
 * "libglfw.so" and resolves every GLFW 3.4 entry point. This library provides all of them:
 *  - contexts come from MobileGlues' EGL front end (desktop OpenGL on the Quest's GLES 3.2);
 *  - the "window" is an offscreen EGL pbuffer of the requested size (in VR, Vivecraft renders
 *    into OpenXR swapchains; the desktop window only matters as a mirror);
 *  - one fixed monitor; input arrives through craftxr_glfw_push_* (fed by the host, M7);
 *  - unsupported features (gamma, cursors, joysticks for now) are accepted and ignored.
 *
 * Original CraftXR code. API shape follows the public GLFW 3.4 headers (zlib license).
 */
#include <EGL/egl.h>
#include <android/log.h>
#include <dlfcn.h>
#include <pthread.h>
#include <stdarg.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#define API __attribute__((visibility("default")))
#define TAG "CraftXR/GLFW"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, TAG, __VA_ARGS__)

/* ---- GLFW constants used here ------------------------------------------------------------- */
#define GLFW_TRUE 1
#define GLFW_FALSE 0
#define GLFW_RELEASE 0
#define GLFW_PRESS 1
#define GLFW_REPEAT 2
#define GLFW_KEY_LAST 348
#define GLFW_MOUSE_BUTTON_LAST 7

#define GLFW_NO_ERROR 0
#define GLFW_NOT_INITIALIZED 0x00010001
#define GLFW_NO_CURRENT_CONTEXT 0x00010002
#define GLFW_INVALID_ENUM 0x00010003
#define GLFW_INVALID_VALUE 0x00010004
#define GLFW_API_UNAVAILABLE 0x00010006
#define GLFW_VERSION_UNAVAILABLE 0x00010007
#define GLFW_PLATFORM_ERROR 0x00010008
#define GLFW_NO_WINDOW_CONTEXT 0x0001000A
#define GLFW_FEATURE_UNAVAILABLE 0x0001000C

#define GLFW_FOCUSED 0x00020001
#define GLFW_ICONIFIED 0x00020002
#define GLFW_RESIZABLE 0x00020003
#define GLFW_VISIBLE 0x00020004
#define GLFW_DECORATED 0x00020005
#define GLFW_AUTO_ICONIFY 0x00020006
#define GLFW_FLOATING 0x00020007
#define GLFW_MAXIMIZED 0x00020008
#define GLFW_CENTER_CURSOR 0x00020009
#define GLFW_TRANSPARENT_FRAMEBUFFER 0x0002000A
#define GLFW_HOVERED 0x0002000B
#define GLFW_FOCUS_ON_SHOW 0x0002000C
#define GLFW_MOUSE_PASSTHROUGH 0x0002000D
#define GLFW_POSITION_X 0x0002000E
#define GLFW_POSITION_Y 0x0002000F
#define GLFW_RED_BITS 0x00021001
#define GLFW_REFRESH_RATE 0x0002100F
#define GLFW_DOUBLEBUFFER 0x00021010
#define GLFW_CLIENT_API 0x00022001
#define GLFW_CONTEXT_VERSION_MAJOR 0x00022002
#define GLFW_CONTEXT_VERSION_MINOR 0x00022003
#define GLFW_CONTEXT_REVISION 0x00022004
#define GLFW_CONTEXT_ROBUSTNESS 0x00022005
#define GLFW_OPENGL_FORWARD_COMPAT 0x00022006
#define GLFW_CONTEXT_DEBUG 0x00022007
#define GLFW_OPENGL_PROFILE 0x00022008
#define GLFW_CONTEXT_RELEASE_BEHAVIOR 0x00022009
#define GLFW_CONTEXT_NO_ERROR 0x0002200A
#define GLFW_CONTEXT_CREATION_API 0x0002200B
#define GLFW_SCALE_TO_MONITOR 0x0002200C
#define GLFW_SCALE_FRAMEBUFFER 0x0002200D
#define GLFW_COCOA_RETINA_FRAMEBUFFER 0x00023001
#define GLFW_COCOA_FRAME_NAME 0x00023002
#define GLFW_COCOA_GRAPHICS_SWITCHING 0x00023003
#define GLFW_X11_CLASS_NAME 0x00024001
#define GLFW_X11_INSTANCE_NAME 0x00024002
#define GLFW_WIN32_KEYBOARD_MENU 0x00025001
#define GLFW_WIN32_SHOWDEFAULT 0x00025002
#define GLFW_WAYLAND_APP_ID 0x00026001

#define GLFW_OPENGL_API 0x00030001
#define GLFW_OPENGL_ES_API 0x00030002
#define GLFW_NO_API 0
#define GLFW_OPENGL_ANY_PROFILE 0
#define GLFW_OPENGL_CORE_PROFILE 0x00032001
#define GLFW_OPENGL_COMPAT_PROFILE 0x00032002
#define GLFW_NATIVE_CONTEXT_API 0x00036001
#define GLFW_EGL_CONTEXT_API 0x00036002

#define GLFW_CURSOR 0x00033001
#define GLFW_STICKY_KEYS 0x00033002
#define GLFW_STICKY_MOUSE_BUTTONS 0x00033003
#define GLFW_LOCK_KEY_MODS 0x00033004
#define GLFW_RAW_MOUSE_MOTION 0x00033005
#define GLFW_UNLIMITED_MOUSE_BUTTONS 0x00033006
#define GLFW_CURSOR_NORMAL 0x00034001

#define GLFW_PLATFORM_NULL 0x00060005
#define GLFW_CONNECTED 0x00040001

#define X_EGL_CONTEXT_MAJOR_VERSION 0x3098
#define X_EGL_CONTEXT_MINOR_VERSION 0x30FB
#define X_EGL_CONTEXT_OPENGL_PROFILE_MASK 0x30FD
#define X_EGL_CORE_BIT 0x1
#define X_EGL_COMPAT_BIT 0x2
#ifndef EGL_OPENGL_API
#define EGL_OPENGL_API 0x30A2
#endif
#ifndef EGL_OPENGL_BIT
#define EGL_OPENGL_BIT 0x0008
#endif

/* ---- public types ---------------------------------------------------------------------------- */
typedef struct GLFWvidmode { int width, height, redBits, greenBits, blueBits, refreshRate; } GLFWvidmode;
typedef struct GLFWgammaramp { unsigned short *red, *green, *blue; unsigned int size; } GLFWgammaramp;
typedef struct GLFWimage { int width, height; unsigned char *pixels; } GLFWimage;
typedef struct GLFWgamepadstate { unsigned char buttons[15]; float axes[6]; } GLFWgamepadstate;
typedef struct GLFWallocator { void *allocate, *reallocate, *deallocate, *user; } GLFWallocator;
typedef void (*GLFWglproc)(void);
typedef void (*GLFWerrorfun)(int, const char *);

typedef struct GLFWmonitor { const char *name; GLFWvidmode mode; void *user; } GLFWmonitor;
typedef struct GLFWcursor { int shape; } GLFWcursor;

typedef void (*fn_pos)(void *, int, int);
typedef void (*fn_size)(void *, int, int);
typedef void (*fn_win)(void *);
typedef void (*fn_bool)(void *, int);
typedef void (*fn_scale)(void *, float, float);
typedef void (*fn_key)(void *, int, int, int, int);
typedef void (*fn_char)(void *, unsigned int);
typedef void (*fn_charmods)(void *, unsigned int, int);
typedef void (*fn_button)(void *, int, int, int);
typedef void (*fn_cursor)(void *, double, double);
typedef void (*fn_scroll)(void *, double, double);
typedef void (*fn_drop)(void *, int, const char **);

typedef struct GLFWwindow {
    int width, height;          /* window and framebuffer size (1:1) */
    int should_close;
    char title[128];
    void *user;
    EGLSurface surface;
    EGLContext context;
    int input_cursor, sticky_keys, sticky_buttons, lock_mods, raw_motion;
    unsigned char keys[GLFW_KEY_LAST + 1];
    unsigned char buttons[GLFW_MOUSE_BUTTON_LAST + 1];
    double cursor_x, cursor_y;
    int ctx_major, ctx_minor, ctx_profile, client_api;
    struct {
        fn_pos pos; fn_size size, fbsize; fn_win close, refresh; fn_bool focus, iconify, maximize, enter;
        fn_scale scale; fn_key key; fn_char chr; fn_charmods charmods; fn_button button;
        fn_cursor cursor; fn_scroll scroll; fn_drop drop;
    } cb;
} GLFWwindow;

/* ---- state ----------------------------------------------------------------------------------- */
static int g_init;
static GLFWerrorfun g_error_cb;
static int g_last_error;
static char g_last_desc[256];
static void *g_monitor_cb, *g_joystick_cb;
static double g_time_offset;
static char *g_clipboard;
static GLFWmonitor g_monitor = {"Meta Quest 3S", {1920, 1080, 8, 8, 8, 72}, NULL};
static GLFWmonitor *g_monitors[1] = {&g_monitor};
static GLFWwindow *g_window;                 /* Minecraft uses exactly one */
static pthread_key_t g_current_key;
static pthread_once_t g_key_once = PTHREAD_ONCE_INIT;
static struct { int major, minor, profile, client_api, visible, focused; } g_hints;

/* EGL/GL entry points from MobileGlues */
static void *g_gl;
static EGLDisplay g_dpy = EGL_NO_DISPLAY;
static EGLConfig g_cfg;
static EGLDisplay (*p_eglGetDisplay)(EGLNativeDisplayType);
static EGLBoolean (*p_eglInitialize)(EGLDisplay, EGLint *, EGLint *);
static EGLBoolean (*p_eglBindAPI)(EGLenum);
static EGLBoolean (*p_eglChooseConfig)(EGLDisplay, const EGLint *, EGLConfig *, EGLint, EGLint *);
static EGLSurface (*p_eglCreatePbufferSurface)(EGLDisplay, EGLConfig, const EGLint *);
static EGLContext (*p_eglCreateContext)(EGLDisplay, EGLConfig, EGLContext, const EGLint *);
static EGLBoolean (*p_eglMakeCurrent)(EGLDisplay, EGLSurface, EGLSurface, EGLContext);
static EGLBoolean (*p_eglSwapBuffers)(EGLDisplay, EGLSurface);
static EGLBoolean (*p_eglSwapInterval)(EGLDisplay, EGLint);
static EGLBoolean (*p_eglDestroyContext)(EGLDisplay, EGLContext);
static EGLBoolean (*p_eglDestroySurface)(EGLDisplay, EGLSurface);
static EGLBoolean (*p_eglTerminate)(EGLDisplay);
static EGLint (*p_eglGetError)(void);
static void *(*p_getproc)(const char *);

/* ---- input queue (host -> GLFW) -------------------------------------------------------------- */
enum { EV_KEY, EV_CHAR, EV_BUTTON, EV_CURSOR, EV_SCROLL, EV_SIZE, EV_FOCUS, EV_CLOSE };
typedef struct { int type; int a, b, c, d; double x, y; } event_t;
#define QSIZE 1024
static event_t g_queue[QSIZE];
static int g_qhead, g_qtail;
static pthread_mutex_t g_qlock = PTHREAD_MUTEX_INITIALIZER;

static void push(event_t e) {
    pthread_mutex_lock(&g_qlock);
    int next = (g_qtail + 1) % QSIZE;
    if (next != g_qhead) { g_queue[g_qtail] = e; g_qtail = next; }
    pthread_mutex_unlock(&g_qlock);
}

/* ---- helpers --------------------------------------------------------------------------------- */
static void error(int code, const char *fmt, ...) {
    char buf[256];
    va_list ap;
    va_start(ap, fmt);
    vsnprintf(buf, sizeof buf, fmt, ap);
    va_end(ap);
    g_last_error = code;
    snprintf(g_last_desc, sizeof g_last_desc, "%s", buf);
    LOGW("error 0x%x: %s", code, buf);
    if (g_error_cb) g_error_cb(code, g_last_desc);
}

#define REQUIRE_INIT(ret) do { if (!g_init) { error(GLFW_NOT_INITIALIZED, "The GLFW library is not initialized"); return ret; } } while (0)

static double now_s(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (double) ts.tv_sec + ts.tv_nsec / 1e9;
}

static void make_key(void) { pthread_key_create(&g_current_key, NULL); }

static int load_gl(void) {
    if (g_gl) return 1;
    const char *lib = getenv("CRAFTXR_GL_LIBRARY");
    if (!lib || !*lib) lib = "libmobileglues.so";
    g_gl = dlopen(lib, RTLD_NOW | RTLD_LOCAL);
    if (!g_gl) { error(GLFW_API_UNAVAILABLE, "Cannot load %s: %s", lib, dlerror()); return 0; }
#define L(name) if (!(*(void **) &p_##name = dlsym(g_gl, #name))) { error(GLFW_API_UNAVAILABLE, "Missing " #name); return 0; }
    L(eglGetDisplay) L(eglInitialize) L(eglBindAPI) L(eglChooseConfig) L(eglCreatePbufferSurface)
    L(eglCreateContext) L(eglMakeCurrent) L(eglSwapBuffers) L(eglSwapInterval) L(eglDestroyContext)
    L(eglDestroySurface) L(eglTerminate) L(eglGetError)
#undef L
    p_getproc = (void *(*)(const char *)) dlsym(g_gl, "glXGetProcAddress");
    if (!p_getproc) p_getproc = (void *(*)(const char *)) dlsym(g_gl, "eglGetProcAddress");
    if (!p_getproc) { error(GLFW_API_UNAVAILABLE, "Missing GetProcAddress"); return 0; }
    LOGI("using %s for OpenGL", lib);
    return 1;
}

static int init_egl(void) {
    if (g_dpy != EGL_NO_DISPLAY) return 1;
    if (!load_gl()) return 0;
    g_dpy = p_eglGetDisplay(EGL_DEFAULT_DISPLAY);
    if (g_dpy == EGL_NO_DISPLAY || !p_eglInitialize(g_dpy, NULL, NULL)) {
        error(GLFW_PLATFORM_ERROR, "eglInitialize failed (0x%x)", p_eglGetError());
        g_dpy = EGL_NO_DISPLAY;
        return 0;
    }
    if (!p_eglBindAPI(EGL_OPENGL_API)) { error(GLFW_API_UNAVAILABLE, "eglBindAPI(OpenGL) failed"); return 0; }
    const EGLint attr[] = {EGL_SURFACE_TYPE, EGL_PBUFFER_BIT, EGL_RENDERABLE_TYPE, EGL_OPENGL_BIT,
                           EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8,
                           EGL_DEPTH_SIZE, 24, EGL_STENCIL_SIZE, 8, EGL_NONE};
    EGLint n = 0;
    if (!p_eglChooseConfig(g_dpy, attr, &g_cfg, 1, &n) || n < 1) {
        error(GLFW_API_UNAVAILABLE, "No EGL config for desktop OpenGL");
        return 0;
    }
    return 1;
}

/* ---- init / errors / time -------------------------------------------------------------------- */
API int glfwInit(void) {
    if (g_init) return GLFW_TRUE;
    pthread_once(&g_key_once, make_key);
    g_time_offset = now_s();
    g_init = 1;
    extern void glfwDefaultWindowHints(void);
    glfwDefaultWindowHints();
    LOGI("glfwInit (CraftXR GLFW 3.4)");
    return GLFW_TRUE;
}

API void glfwTerminate(void) {
    if (!g_init) return;
    extern void glfwDestroyWindow(GLFWwindow *);
    if (g_window) glfwDestroyWindow(g_window);
    if (g_dpy != EGL_NO_DISPLAY) { p_eglTerminate(g_dpy); g_dpy = EGL_NO_DISPLAY; }
    free(g_clipboard);
    g_clipboard = NULL;
    g_init = 0;
}

API void glfwInitHint(int hint, int value) { (void) hint; (void) value; }
API void glfwInitAllocator(const GLFWallocator *allocator) { (void) allocator; }
API void glfwGetVersion(int *major, int *minor, int *rev) {
    if (major) *major = 3;
    if (minor) *minor = 4;
    if (rev) *rev = 0;
}
API const char *glfwGetVersionString(void) { return "3.4.0 CraftXR EGL (MobileGlues) Android"; }
API int glfwGetError(const char **description) {
    int code = g_last_error;
    if (description) *description = code ? g_last_desc : NULL;
    g_last_error = GLFW_NO_ERROR;
    return code;
}
API GLFWerrorfun glfwSetErrorCallback(GLFWerrorfun cb) { GLFWerrorfun old = g_error_cb; g_error_cb = cb; return old; }
API int glfwGetPlatform(void) { return GLFW_PLATFORM_NULL; }
API int glfwPlatformSupported(int platform) { return platform == GLFW_PLATFORM_NULL; }

API double glfwGetTime(void) { REQUIRE_INIT(0.0); return now_s() - g_time_offset; }
API void glfwSetTime(double t) { REQUIRE_INIT(); g_time_offset = now_s() - t; }
API uint64_t glfwGetTimerValue(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (uint64_t) ts.tv_sec * 1000000000ull + (uint64_t) ts.tv_nsec;
}
API uint64_t glfwGetTimerFrequency(void) { return 1000000000ull; }

/* ---- monitors -------------------------------------------------------------------------------- */
API GLFWmonitor **glfwGetMonitors(int *count) { if (count) *count = g_init ? 1 : 0; return g_init ? g_monitors : NULL; }
API GLFWmonitor *glfwGetPrimaryMonitor(void) { REQUIRE_INIT(NULL); return &g_monitor; }
API void glfwGetMonitorPos(GLFWmonitor *m, int *x, int *y) { (void) m; if (x) *x = 0; if (y) *y = 0; }
API void glfwGetMonitorWorkarea(GLFWmonitor *m, int *x, int *y, int *w, int *h) {
    (void) m;
    if (x) *x = 0;
    if (y) *y = 0;
    if (w) *w = g_monitor.mode.width;
    if (h) *h = g_monitor.mode.height;
}
API void glfwGetMonitorPhysicalSize(GLFWmonitor *m, int *w, int *h) { (void) m; if (w) *w = 600; if (h) *h = 340; }
API void glfwGetMonitorContentScale(GLFWmonitor *m, float *x, float *y) { (void) m; if (x) *x = 1.f; if (y) *y = 1.f; }
API const char *glfwGetMonitorName(GLFWmonitor *m) { return m ? m->name : NULL; }
API void glfwSetMonitorUserPointer(GLFWmonitor *m, void *p) { if (m) m->user = p; }
API void *glfwGetMonitorUserPointer(GLFWmonitor *m) { return m ? m->user : NULL; }
API void *glfwSetMonitorCallback(void *cb) { void *old = g_monitor_cb; g_monitor_cb = cb; return old; }
API const GLFWvidmode *glfwGetVideoModes(GLFWmonitor *m, int *count) { if (count) *count = 1; return m ? &m->mode : NULL; }
API const GLFWvidmode *glfwGetVideoMode(GLFWmonitor *m) { return m ? &m->mode : NULL; }
API void glfwSetGamma(GLFWmonitor *m, float g) { (void) m; (void) g; }
API const GLFWgammaramp *glfwGetGammaRamp(GLFWmonitor *m) { (void) m; error(GLFW_FEATURE_UNAVAILABLE, "Gamma ramps are not available"); return NULL; }
API void glfwSetGammaRamp(GLFWmonitor *m, const GLFWgammaramp *r) { (void) m; (void) r; }

/* ---- window hints ---------------------------------------------------------------------------- */
API void glfwDefaultWindowHints(void) {
    g_hints.major = 1;
    g_hints.minor = 0;
    g_hints.profile = GLFW_OPENGL_ANY_PROFILE;
    g_hints.client_api = GLFW_OPENGL_API;
    g_hints.visible = 1;
    g_hints.focused = 1;
}

API void glfwWindowHint(int hint, int value) {
    REQUIRE_INIT();
    switch (hint) {
        case GLFW_CONTEXT_VERSION_MAJOR: g_hints.major = value; return;
        case GLFW_CONTEXT_VERSION_MINOR: g_hints.minor = value; return;
        case GLFW_OPENGL_PROFILE: g_hints.profile = value; return;
        case GLFW_CLIENT_API: g_hints.client_api = value; return;
        case GLFW_VISIBLE: g_hints.visible = value; return;
        case GLFW_FOCUSED: g_hints.focused = value; return;
        default:
            if ((hint >= GLFW_FOCUSED && hint <= GLFW_POSITION_Y) || (hint >= GLFW_RED_BITS && hint <= GLFW_DOUBLEBUFFER) ||
                (hint >= GLFW_CLIENT_API && hint <= GLFW_SCALE_FRAMEBUFFER) ||
                (hint >= GLFW_COCOA_RETINA_FRAMEBUFFER && hint <= GLFW_COCOA_GRAPHICS_SWITCHING) ||
                hint == GLFW_X11_CLASS_NAME || hint == GLFW_X11_INSTANCE_NAME || hint == GLFW_WIN32_KEYBOARD_MENU ||
                hint == GLFW_WIN32_SHOWDEFAULT || hint == GLFW_WAYLAND_APP_ID) {
                return; /* accepted, no effect here */
            }
            error(GLFW_INVALID_ENUM, "Invalid window hint 0x%08X", hint);
    }
}
API void glfwWindowHintString(int hint, const char *value) { (void) hint; (void) value; }

/* ---- windows ----------------------------------------------------------------------------------- */
static EGLSurface make_surface(int w, int h) {
    const EGLint attr[] = {EGL_WIDTH, w, EGL_HEIGHT, h, EGL_NONE};
    return p_eglCreatePbufferSurface(g_dpy, g_cfg, attr);
}

API GLFWwindow *glfwCreateWindow(int width, int height, const char *title, GLFWmonitor *monitor, GLFWwindow *share) {
    (void) monitor;
    REQUIRE_INIT(NULL);
    if (width <= 0 || height <= 0) { error(GLFW_INVALID_VALUE, "Invalid window size %dx%d", width, height); return NULL; }
    if (g_hints.client_api != GLFW_OPENGL_API && g_hints.client_api != GLFW_NO_API) {
        error(GLFW_API_UNAVAILABLE, "Only desktop OpenGL is provided");
        return NULL;
    }
    if (g_hints.client_api == GLFW_OPENGL_API && (g_hints.major > 4 || (g_hints.major == 4 && g_hints.minor > 0))) {
        error(GLFW_VERSION_UNAVAILABLE, "OpenGL %d.%d is not available (max 4.0)", g_hints.major, g_hints.minor);
        return NULL;
    }
    if (!init_egl()) return NULL;
    GLFWwindow *w = calloc(1, sizeof *w);
    w->width = width;
    w->height = height;
    snprintf(w->title, sizeof w->title, "%s", title ? title : "");
    w->input_cursor = GLFW_CURSOR_NORMAL;
    w->client_api = g_hints.client_api;
    w->surface = make_surface(width, height);
    if (w->surface == EGL_NO_SURFACE) {
        error(GLFW_PLATFORM_ERROR, "eglCreatePbufferSurface failed (0x%x)", p_eglGetError());
        free(w);
        return NULL;
    }
    if (g_hints.client_api == GLFW_OPENGL_API) {
        int major = g_hints.major < 3 || (g_hints.major == 3 && g_hints.minor < 2) ? 3 : g_hints.major;
        int minor = major == 3 && g_hints.major < 3 ? 2 : (g_hints.major == 3 && g_hints.minor < 2 ? 2 : g_hints.minor);
        EGLint profile = g_hints.profile == GLFW_OPENGL_COMPAT_PROFILE ? X_EGL_COMPAT_BIT : X_EGL_CORE_BIT;
        const EGLint attr[] = {X_EGL_CONTEXT_MAJOR_VERSION, major, X_EGL_CONTEXT_MINOR_VERSION, minor,
                               X_EGL_CONTEXT_OPENGL_PROFILE_MASK, profile, EGL_NONE};
        w->context = p_eglCreateContext(g_dpy, g_cfg, share ? share->context : EGL_NO_CONTEXT, attr);
        if (w->context == EGL_NO_CONTEXT) {
            error(GLFW_VERSION_UNAVAILABLE, "OpenGL %d.%d context failed (0x%x)", major, minor, p_eglGetError());
            p_eglDestroySurface(g_dpy, w->surface);
            free(w);
            return NULL;
        }
        w->ctx_major = major;
        w->ctx_minor = minor;
        w->ctx_profile = profile == X_EGL_CORE_BIT ? GLFW_OPENGL_CORE_PROFILE : GLFW_OPENGL_COMPAT_PROFILE;
    }
    g_window = w;
    LOGI("window %dx%d \"%s\" (GL %d.%d)", width, height, w->title, w->ctx_major, w->ctx_minor);
    return w;
}

API void glfwDestroyWindow(GLFWwindow *w) {
    if (!w) return;
    if (pthread_getspecific(g_current_key) == w) {
        p_eglMakeCurrent(g_dpy, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        pthread_setspecific(g_current_key, NULL);
    }
    if (w->context != EGL_NO_CONTEXT) p_eglDestroyContext(g_dpy, w->context);
    if (w->surface != EGL_NO_SURFACE) p_eglDestroySurface(g_dpy, w->surface);
    if (g_window == w) g_window = NULL;
    free(w);
}

API int glfwWindowShouldClose(GLFWwindow *w) { return w ? w->should_close : 0; }
API void glfwSetWindowShouldClose(GLFWwindow *w, int v) { if (w) w->should_close = v; }
API void glfwSetWindowTitle(GLFWwindow *w, const char *t) { if (w && t) snprintf(w->title, sizeof w->title, "%s", t); }
API void glfwSetWindowIcon(GLFWwindow *w, int n, const GLFWimage *images) { (void) w; (void) n; (void) images; }
API void glfwGetWindowPos(GLFWwindow *w, int *x, int *y) { (void) w; if (x) *x = 0; if (y) *y = 0; }
API void glfwSetWindowPos(GLFWwindow *w, int x, int y) { (void) w; (void) x; (void) y; }
API void glfwGetWindowSize(GLFWwindow *w, int *width, int *height) {
    if (width) *width = w ? w->width : 0;
    if (height) *height = w ? w->height : 0;
}
API void glfwGetFramebufferSize(GLFWwindow *w, int *width, int *height) { glfwGetWindowSize(w, width, height); }
API void glfwSetWindowSizeLimits(GLFWwindow *w, int a, int b, int c, int d) { (void) w; (void) a; (void) b; (void) c; (void) d; }
API void glfwSetWindowAspectRatio(GLFWwindow *w, int n, int d) { (void) w; (void) n; (void) d; }
API void glfwSetWindowSize(GLFWwindow *w, int width, int height) {
    if (!w || width <= 0 || height <= 0) return;
    event_t e = {EV_SIZE, width, height, 0, 0, 0, 0};
    push(e);
}
API void glfwGetWindowFrameSize(GLFWwindow *w, int *l, int *t, int *r, int *b) {
    (void) w;
    if (l) *l = 0;
    if (t) *t = 0;
    if (r) *r = 0;
    if (b) *b = 0;
}
API void glfwGetWindowContentScale(GLFWwindow *w, float *x, float *y) { (void) w; if (x) *x = 1.f; if (y) *y = 1.f; }
API float glfwGetWindowOpacity(GLFWwindow *w) { (void) w; return 1.f; }
API void glfwSetWindowOpacity(GLFWwindow *w, float o) { (void) w; (void) o; }
API void glfwIconifyWindow(GLFWwindow *w) { (void) w; }
API void glfwRestoreWindow(GLFWwindow *w) { (void) w; }
API void glfwMaximizeWindow(GLFWwindow *w) { (void) w; }
API void glfwShowWindow(GLFWwindow *w) { (void) w; }
API void glfwHideWindow(GLFWwindow *w) { (void) w; }
API void glfwFocusWindow(GLFWwindow *w) { (void) w; }
API void glfwRequestWindowAttention(GLFWwindow *w) { (void) w; }
API GLFWmonitor *glfwGetWindowMonitor(GLFWwindow *w) { (void) w; return NULL; }
API void glfwSetWindowMonitor(GLFWwindow *w, GLFWmonitor *m, int x, int y, int width, int height, int rate) {
    (void) m; (void) x; (void) y; (void) rate;
    glfwSetWindowSize(w, width, height);
}

API int glfwGetWindowAttrib(GLFWwindow *w, int attrib) {
    if (!w) return 0;
    switch (attrib) {
        case GLFW_FOCUSED: case GLFW_VISIBLE: case GLFW_HOVERED: case GLFW_DOUBLEBUFFER: return 1;
        case GLFW_ICONIFIED: case GLFW_MAXIMIZED: case GLFW_FLOATING: case GLFW_TRANSPARENT_FRAMEBUFFER: return 0;
        case GLFW_RESIZABLE: case GLFW_DECORATED: case GLFW_AUTO_ICONIFY: case GLFW_FOCUS_ON_SHOW: return 1;
        case GLFW_CLIENT_API: return w->client_api;
        case GLFW_CONTEXT_CREATION_API: return GLFW_EGL_CONTEXT_API;
        case GLFW_CONTEXT_VERSION_MAJOR: return w->ctx_major;
        case GLFW_CONTEXT_VERSION_MINOR: return w->ctx_minor;
        case GLFW_CONTEXT_REVISION: return 0;
        case GLFW_OPENGL_PROFILE: return w->ctx_profile;
        case GLFW_OPENGL_FORWARD_COMPAT: return w->ctx_profile == GLFW_OPENGL_CORE_PROFILE;
        default: return 0;
    }
}
API void glfwSetWindowAttrib(GLFWwindow *w, int attrib, int value) { (void) w; (void) attrib; (void) value; }
API void glfwSetWindowUserPointer(GLFWwindow *w, void *p) { if (w) w->user = p; }
API void *glfwGetWindowUserPointer(GLFWwindow *w) { return w ? w->user : NULL; }

#define SETCB(fn, field, type) \
    API type fn(GLFWwindow *w, type cb) { if (!w) return NULL; type old = w->cb.field; w->cb.field = cb; return old; }
SETCB(glfwSetWindowPosCallback, pos, fn_pos)
SETCB(glfwSetWindowSizeCallback, size, fn_size)
SETCB(glfwSetWindowCloseCallback, close, fn_win)
SETCB(glfwSetWindowRefreshCallback, refresh, fn_win)
SETCB(glfwSetWindowFocusCallback, focus, fn_bool)
SETCB(glfwSetWindowIconifyCallback, iconify, fn_bool)
SETCB(glfwSetWindowMaximizeCallback, maximize, fn_bool)
SETCB(glfwSetFramebufferSizeCallback, fbsize, fn_size)
SETCB(glfwSetWindowContentScaleCallback, scale, fn_scale)
SETCB(glfwSetKeyCallback, key, fn_key)
SETCB(glfwSetCharCallback, chr, fn_char)
SETCB(glfwSetCharModsCallback, charmods, fn_charmods)
SETCB(glfwSetMouseButtonCallback, button, fn_button)
SETCB(glfwSetCursorPosCallback, cursor, fn_cursor)
SETCB(glfwSetCursorEnterCallback, enter, fn_bool)
SETCB(glfwSetScrollCallback, scroll, fn_scroll)
SETCB(glfwSetDropCallback, drop, fn_drop)

/* ---- events ------------------------------------------------------------------------------------ */
static void dispatch(GLFWwindow *w, const event_t *e) {
    switch (e->type) {
        case EV_KEY:
            if (e->a >= 0 && e->a <= GLFW_KEY_LAST) w->keys[e->a] = (unsigned char) (e->c != GLFW_RELEASE);
            if (w->cb.key) w->cb.key(w, e->a, e->b, e->c, e->d);
            break;
        case EV_CHAR:
            if (w->cb.chr) w->cb.chr(w, (unsigned int) e->a);
            if (w->cb.charmods) w->cb.charmods(w, (unsigned int) e->a, e->b);
            break;
        case EV_BUTTON:
            if (e->a >= 0 && e->a <= GLFW_MOUSE_BUTTON_LAST) w->buttons[e->a] = (unsigned char) (e->b == GLFW_PRESS);
            if (w->cb.button) w->cb.button(w, e->a, e->b, e->c);
            break;
        case EV_CURSOR:
            w->cursor_x = e->x;
            w->cursor_y = e->y;
            if (w->cb.cursor) w->cb.cursor(w, e->x, e->y);
            break;
        case EV_SCROLL:
            if (w->cb.scroll) w->cb.scroll(w, e->x, e->y);
            break;
        case EV_SIZE:
            if (e->a == w->width && e->b == w->height) break;
            w->width = e->a;
            w->height = e->b;
            if (g_dpy != EGL_NO_DISPLAY) {
                EGLSurface s = make_surface(w->width, w->height);
                if (s != EGL_NO_SURFACE) {
                    int current = pthread_getspecific(g_current_key) == w;
                    if (current) p_eglMakeCurrent(g_dpy, s, s, w->context);
                    p_eglDestroySurface(g_dpy, w->surface);
                    w->surface = s;
                }
            }
            if (w->cb.size) w->cb.size(w, w->width, w->height);
            if (w->cb.fbsize) w->cb.fbsize(w, w->width, w->height);
            break;
        case EV_FOCUS:
            if (w->cb.focus) w->cb.focus(w, e->a);
            break;
        case EV_CLOSE:
            w->should_close = 1;
            if (w->cb.close) w->cb.close(w);
            break;
        default:
            break;
    }
}

API void glfwPollEvents(void) {
    REQUIRE_INIT();
    for (;;) {
        event_t e;
        pthread_mutex_lock(&g_qlock);
        if (g_qhead == g_qtail) { pthread_mutex_unlock(&g_qlock); break; }
        e = g_queue[g_qhead];
        g_qhead = (g_qhead + 1) % QSIZE;
        pthread_mutex_unlock(&g_qlock);
        if (g_window) dispatch(g_window, &e);
    }
}
API void glfwWaitEvents(void) { glfwPollEvents(); }
API void glfwWaitEventsTimeout(double t) { (void) t; glfwPollEvents(); }
API void glfwPostEmptyEvent(void) {}

/* ---- input ------------------------------------------------------------------------------------- */
API int glfwGetInputMode(GLFWwindow *w, int mode) {
    if (!w) return 0;
    switch (mode) {
        case GLFW_CURSOR: return w->input_cursor;
        case GLFW_STICKY_KEYS: return w->sticky_keys;
        case GLFW_STICKY_MOUSE_BUTTONS: return w->sticky_buttons;
        case GLFW_LOCK_KEY_MODS: return w->lock_mods;
        case GLFW_RAW_MOUSE_MOTION: return w->raw_motion;
        default: error(GLFW_INVALID_ENUM, "Invalid input mode 0x%08X", mode); return 0;
    }
}
API void glfwSetInputMode(GLFWwindow *w, int mode, int value) {
    if (!w) return;
    switch (mode) {
        case GLFW_CURSOR: w->input_cursor = value; break;
        case GLFW_STICKY_KEYS: w->sticky_keys = value; break;
        case GLFW_STICKY_MOUSE_BUTTONS: w->sticky_buttons = value; break;
        case GLFW_LOCK_KEY_MODS: w->lock_mods = value; break;
        case GLFW_RAW_MOUSE_MOTION: w->raw_motion = value; break;
        case GLFW_UNLIMITED_MOUSE_BUTTONS: break;
        default: error(GLFW_INVALID_ENUM, "Invalid input mode 0x%08X", mode);
    }
}
API int glfwRawMouseMotionSupported(void) { return GLFW_TRUE; }
API const char *glfwGetKeyName(int key, int scancode) { (void) key; (void) scancode; return NULL; }
API int glfwGetKeyScancode(int key) { return key; }
API int glfwGetKey(GLFWwindow *w, int key) { return w && key >= 0 && key <= GLFW_KEY_LAST ? w->keys[key] : GLFW_RELEASE; }
API int glfwGetMouseButton(GLFWwindow *w, int b) { return w && b >= 0 && b <= GLFW_MOUSE_BUTTON_LAST ? w->buttons[b] : GLFW_RELEASE; }
API void glfwGetCursorPos(GLFWwindow *w, double *x, double *y) {
    if (x) *x = w ? w->cursor_x : 0;
    if (y) *y = w ? w->cursor_y : 0;
}
API void glfwSetCursorPos(GLFWwindow *w, double x, double y) { if (w) { w->cursor_x = x; w->cursor_y = y; } }
API GLFWcursor *glfwCreateCursor(const GLFWimage *image, int xhot, int yhot) {
    (void) image; (void) xhot; (void) yhot;
    return calloc(1, sizeof(GLFWcursor));
}
API GLFWcursor *glfwCreateStandardCursor(int shape) {
    GLFWcursor *c = calloc(1, sizeof(GLFWcursor));
    if (c) c->shape = shape;
    return c;
}
API void glfwDestroyCursor(GLFWcursor *c) { free(c); }
API void glfwSetCursor(GLFWwindow *w, GLFWcursor *c) { (void) w; (void) c; }

/* Joysticks/gamepads: none yet (Quest controllers reach the game through Vivecraft/OpenXR). */
API int glfwJoystickPresent(int jid) { (void) jid; return GLFW_FALSE; }
API const float *glfwGetJoystickAxes(int jid, int *count) { (void) jid; if (count) *count = 0; return NULL; }
API const unsigned char *glfwGetJoystickButtons(int jid, int *count) { (void) jid; if (count) *count = 0; return NULL; }
API const unsigned char *glfwGetJoystickHats(int jid, int *count) { (void) jid; if (count) *count = 0; return NULL; }
API const char *glfwGetJoystickName(int jid) { (void) jid; return NULL; }
API const char *glfwGetJoystickGUID(int jid) { (void) jid; return NULL; }
API void glfwSetJoystickUserPointer(int jid, void *p) { (void) jid; (void) p; }
API void *glfwGetJoystickUserPointer(int jid) { (void) jid; return NULL; }
API int glfwJoystickIsGamepad(int jid) { (void) jid; return GLFW_FALSE; }
API void *glfwSetJoystickCallback(void *cb) { void *old = g_joystick_cb; g_joystick_cb = cb; return old; }
API int glfwUpdateGamepadMappings(const char *s) { (void) s; return GLFW_TRUE; }
API const char *glfwGetGamepadName(int jid) { (void) jid; return NULL; }
API int glfwGetGamepadState(int jid, GLFWgamepadstate *state) { (void) jid; (void) state; return GLFW_FALSE; }

API void glfwSetClipboardString(GLFWwindow *w, const char *s) {
    (void) w;
    free(g_clipboard);
    g_clipboard = s ? strdup(s) : NULL;
}
API const char *glfwGetClipboardString(GLFWwindow *w) { (void) w; return g_clipboard ? g_clipboard : ""; }

/* ---- context ----------------------------------------------------------------------------------- */
API void glfwMakeContextCurrent(GLFWwindow *w) {
    REQUIRE_INIT();
    if (!w) {
        if (g_dpy != EGL_NO_DISPLAY) p_eglMakeCurrent(g_dpy, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        pthread_setspecific(g_current_key, NULL);
        return;
    }
    if (w->context == EGL_NO_CONTEXT) { error(GLFW_NO_WINDOW_CONTEXT, "Window has no context"); return; }
    if (!p_eglMakeCurrent(g_dpy, w->surface, w->surface, w->context)) {
        error(GLFW_PLATFORM_ERROR, "eglMakeCurrent failed (0x%x)", p_eglGetError());
        return;
    }
    pthread_setspecific(g_current_key, w);
}
API GLFWwindow *glfwGetCurrentContext(void) { return g_init ? pthread_getspecific(g_current_key) : NULL; }
API void glfwSwapBuffers(GLFWwindow *w) { if (w && g_dpy != EGL_NO_DISPLAY) p_eglSwapBuffers(g_dpy, w->surface); }
API void glfwSwapInterval(int interval) { if (g_dpy != EGL_NO_DISPLAY) p_eglSwapInterval(g_dpy, interval); }
API int glfwExtensionSupported(const char *ext) {
    if (!glfwGetCurrentContext()) { error(GLFW_NO_CURRENT_CONTEXT, "No current context"); return GLFW_FALSE; }
    void (*getIntegerv)(unsigned int, int *) = (void (*)(unsigned int, int *)) p_getproc("glGetIntegerv");
    const unsigned char *(*getStringi)(unsigned int, unsigned int) =
        (const unsigned char *(*)(unsigned int, unsigned int)) p_getproc("glGetStringi");
    if (!getIntegerv || !getStringi || !ext) return GLFW_FALSE;
    int n = 0;
    getIntegerv(0x821D /* GL_NUM_EXTENSIONS */, &n);
    for (int i = 0; i < n; i++) {
        const unsigned char *s = getStringi(0x1F03 /* GL_EXTENSIONS */, (unsigned) i);
        if (s && strcmp((const char *) s, ext) == 0) return GLFW_TRUE;
    }
    return GLFW_FALSE;
}
API GLFWglproc glfwGetProcAddress(const char *name) {
    if (!glfwGetCurrentContext()) { error(GLFW_NO_CURRENT_CONTEXT, "No current context"); return NULL; }
    return (GLFWglproc) p_getproc(name);
}

/* ---- host input injection (used by CraftXR's controller/keyboard bridge) ---------------------------- */
API void craftxr_glfw_push_key(int key, int scancode, int action, int mods) {
    event_t e = {EV_KEY, key, scancode, action, mods, 0, 0};
    push(e);
}
API void craftxr_glfw_push_char(unsigned int codepoint, int mods) {
    event_t e = {EV_CHAR, (int) codepoint, mods, 0, 0, 0, 0};
    push(e);
}
API void craftxr_glfw_push_mouse_button(int button, int action, int mods) {
    event_t e = {EV_BUTTON, button, action, mods, 0, 0, 0};
    push(e);
}
API void craftxr_glfw_push_cursor(double x, double y) {
    event_t e = {EV_CURSOR, 0, 0, 0, 0, x, y};
    push(e);
}
API void craftxr_glfw_push_scroll(double dx, double dy) {
    event_t e = {EV_SCROLL, 0, 0, 0, 0, dx, dy};
    push(e);
}
API void craftxr_glfw_request_close(void) {
    event_t e = {EV_CLOSE, 0, 0, 0, 0, 0, 0};
    push(e);
}
