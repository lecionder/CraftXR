/*
 * CraftXR OpenXR self-test (Milestone 5).
 *
 * Proves the immersive path on the headset without Minecraft: Khronos loader -> Meta's OpenXR
 * runtime -> instance (XR_KHR_android_create_instance) -> HMD system -> GLES session on a real
 * EGL ES 3 context -> per-eye swapchains -> a few seconds of frames (a purple -> blue sweep) ->
 * clean shutdown. Returns a flat JSON object. Runs in the ":game" process before any JVM, and
 * destroys its session before returning, so the one-session-per-process rule still holds.
 *
 * Original CraftXR code.
 */
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES3/gl3.h>
#include <android/log.h>
#include <jni.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <math.h>
#include <time.h>

#define XR_USE_PLATFORM_ANDROID
#define XR_USE_GRAPHICS_API_OPENGL_ES
#include <openxr/openxr.h>
#include <openxr/openxr_platform.h>

#define TAG "CraftXR/XR"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, TAG, __VA_ARGS__)

/* ---- tiny JSON builder ---------------------------------------------------------------------- */
typedef struct { char buf[4096]; size_t len; } json_t;

static void jraw(json_t *j, const char *fmt, ...) {
    if (j->len >= sizeof j->buf) return;
    va_list ap;
    va_start(ap, fmt);
    int n = vsnprintf(j->buf + j->len, sizeof j->buf - j->len, fmt, ap);
    va_end(ap);
    if (n > 0) j->len += (size_t) n;
    if (j->len >= sizeof j->buf) j->len = sizeof j->buf - 1;
}
static void jsep(json_t *j) { jraw(j, j->len > 1 ? "," : ""); }
static void jsonStr(json_t *j, const char *k, const char *v) {
    jsep(j);
    jraw(j, "\"%s\":\"", k);
    for (const char *p = v ? v : ""; *p; p++) {
        if (*p == '"' || *p == '\\') jraw(j, "\\%c", *p);
        else if ((unsigned char) *p >= 0x20) jraw(j, "%c", *p);
    }
    jraw(j, "\"");
}
static void jsonInt(json_t *j, const char *k, long long v) { jsep(j); jraw(j, "\"%s\":%lld", k, v); }
static void jsonNum(json_t *j, const char *k, double v) { jsep(j); jraw(j, "\"%s\":%.1f", k, v); }
static void jsonBool(json_t *j, const char *k, int v) { jsep(j); jraw(j, "\"%s\":%s", k, v ? "true" : "false"); }

static double now_ms(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return ts.tv_sec * 1000.0 + ts.tv_nsec / 1e6;
}

static const char *state_name(XrSessionState s) {
    switch (s) {
        case XR_SESSION_STATE_IDLE: return "IDLE";
        case XR_SESSION_STATE_READY: return "READY";
        case XR_SESSION_STATE_SYNCHRONIZED: return "SYNCHRONIZED";
        case XR_SESSION_STATE_VISIBLE: return "VISIBLE";
        case XR_SESSION_STATE_FOCUSED: return "FOCUSED";
        case XR_SESSION_STATE_STOPPING: return "STOPPING";
        case XR_SESSION_STATE_LOSS_PENDING: return "LOSS_PENDING";
        case XR_SESSION_STATE_EXITING: return "EXITING";
        default: return "UNKNOWN";
    }
}

/* ---- probe state ------------------------------------------------------------------------------ */
#define MAX_IMAGES 8
typedef struct {
    XrSwapchain handle;
    int32_t width, height;
    uint32_t count;
    XrSwapchainImageOpenGLESKHR images[MAX_IMAGES];
} eye_t;

typedef struct {
    json_t out;
    char error[256];
    XrInstance instance;
    XrSystemId system;
    XrSession session;
    XrSpace space;
    eye_t eyes[2];
    EGLDisplay dpy;
    EGLContext ctx;
    EGLSurface surf;
    GLuint fbo;
    XrSessionState state;
    int running;
    int max_state;
} probe_t;

static int fail(probe_t *p, const char *what, XrResult r) {
    char name[XR_MAX_RESULT_STRING_SIZE] = "";
    if (p->instance != XR_NULL_HANDLE) xrResultToString(p->instance, r, name);
    snprintf(p->error, sizeof p->error, "%s failed: %s (%d)", what, name[0] ? name : "XrResult", (int) r);
    LOGW("%s", p->error);
    return 0;
}
#define XR_CHECK(p, call, what) do { XrResult _r = (call); if (XR_FAILED(_r)) return fail(p, what, _r); } while (0)

static int has_ext(const XrExtensionProperties *exts, uint32_t n, const char *name) {
    for (uint32_t i = 0; i < n; i++) if (strcmp(exts[i].extensionName, name) == 0) return 1;
    return 0;
}

static int init_instance(probe_t *p, JavaVM *vm, jobject activity) {
    PFN_xrInitializeLoaderKHR initLoader = NULL;
    XR_CHECK(p, xrGetInstanceProcAddr(XR_NULL_HANDLE, "xrInitializeLoaderKHR", (PFN_xrVoidFunction *) &initLoader),
             "xrGetInstanceProcAddr(xrInitializeLoaderKHR)");
    XrLoaderInitInfoAndroidKHR li = {XR_TYPE_LOADER_INIT_INFO_ANDROID_KHR, NULL, vm, activity};
    XR_CHECK(p, initLoader((const XrLoaderInitInfoBaseHeaderKHR *) &li), "xrInitializeLoaderKHR");

    uint32_t n = 0;
    XR_CHECK(p, xrEnumerateInstanceExtensionProperties(NULL, 0, &n, NULL), "xrEnumerateInstanceExtensionProperties");
    XrExtensionProperties *exts = calloc(n, sizeof *exts);
    for (uint32_t i = 0; i < n; i++) exts[i].type = XR_TYPE_EXTENSION_PROPERTIES;
    xrEnumerateInstanceExtensionProperties(NULL, n, &n, exts);
    jsonInt(&p->out, "xrExtensions", n);
    int gles = has_ext(exts, n, XR_KHR_OPENGL_ES_ENABLE_EXTENSION_NAME);
    int android = has_ext(exts, n, XR_KHR_ANDROID_CREATE_INSTANCE_EXTENSION_NAME);
    int refresh = has_ext(exts, n, XR_FB_DISPLAY_REFRESH_RATE_EXTENSION_NAME);
    free(exts);
    if (!gles || !android) {
        snprintf(p->error, sizeof p->error, "runtime lacks %s", !gles ? "XR_KHR_opengl_es_enable" : "XR_KHR_android_create_instance");
        return 0;
    }
    const char *enabled[3] = {XR_KHR_OPENGL_ES_ENABLE_EXTENSION_NAME, XR_KHR_ANDROID_CREATE_INSTANCE_EXTENSION_NAME,
                              XR_FB_DISPLAY_REFRESH_RATE_EXTENSION_NAME};
    XrInstanceCreateInfoAndroidKHR ai = {XR_TYPE_INSTANCE_CREATE_INFO_ANDROID_KHR, NULL, vm, activity};
    XrInstanceCreateInfo ci = {XR_TYPE_INSTANCE_CREATE_INFO};
    ci.next = &ai;
    strcpy(ci.applicationInfo.applicationName, "CraftXR");
    ci.applicationInfo.applicationVersion = 1;
    strcpy(ci.applicationInfo.engineName, "CraftXR");
    ci.applicationInfo.apiVersion = XR_MAKE_VERSION(1, 0, 34);
    ci.enabledExtensionCount = refresh ? 3 : 2;
    ci.enabledExtensionNames = enabled;
    XR_CHECK(p, xrCreateInstance(&ci, &p->instance), "xrCreateInstance");

    XrInstanceProperties ip = {XR_TYPE_INSTANCE_PROPERTIES};
    if (XR_SUCCEEDED(xrGetInstanceProperties(p->instance, &ip))) {
        char v[64];
        snprintf(v, sizeof v, "%s %u.%u.%u", ip.runtimeName, XR_VERSION_MAJOR(ip.runtimeVersion),
                 XR_VERSION_MINOR(ip.runtimeVersion), XR_VERSION_PATCH(ip.runtimeVersion));
        jsonStr(&p->out, "xrRuntime", v);
    }
    XrSystemGetInfo sg = {XR_TYPE_SYSTEM_GET_INFO, NULL, XR_FORM_FACTOR_HEAD_MOUNTED_DISPLAY};
    XR_CHECK(p, xrGetSystem(p->instance, &sg, &p->system), "xrGetSystem");
    XrSystemProperties sp = {XR_TYPE_SYSTEM_PROPERTIES};
    if (XR_SUCCEEDED(xrGetSystemProperties(p->instance, p->system, &sp))) jsonStr(&p->out, "xrSystem", sp.systemName);
    jsonBool(&p->out, "xrRefreshExt", refresh);
    return 1;
}

static int init_egl(probe_t *p) {
    p->dpy = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    if (p->dpy == EGL_NO_DISPLAY || !eglInitialize(p->dpy, NULL, NULL)) {
        snprintf(p->error, sizeof p->error, "eglInitialize failed 0x%x", eglGetError());
        return 0;
    }
    const EGLint attr[] = {EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT_KHR, EGL_SURFACE_TYPE, EGL_PBUFFER_BIT,
                           EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8,
                           EGL_DEPTH_SIZE, 0, EGL_NONE};
    EGLConfig cfg;
    EGLint n = 0;
    if (!eglChooseConfig(p->dpy, attr, &cfg, 1, &n) || n < 1) {
        snprintf(p->error, sizeof p->error, "no EGL ES3 config");
        return 0;
    }
    const EGLint ctxAttr[] = {EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE};
    p->ctx = eglCreateContext(p->dpy, cfg, EGL_NO_CONTEXT, ctxAttr);
    const EGLint pb[] = {EGL_WIDTH, 16, EGL_HEIGHT, 16, EGL_NONE};
    p->surf = eglCreatePbufferSurface(p->dpy, cfg, pb);
    if (p->ctx == EGL_NO_CONTEXT || p->surf == EGL_NO_SURFACE || !eglMakeCurrent(p->dpy, p->surf, p->surf, p->ctx)) {
        snprintf(p->error, sizeof p->error, "EGL context failed 0x%x", eglGetError());
        return 0;
    }
    jsonStr(&p->out, "xrGlRenderer", (const char *) glGetString(GL_RENDERER));
    (void) cfg;
    return 1;
}

static int init_session(probe_t *p) {
    PFN_xrGetOpenGLESGraphicsRequirementsKHR getReq = NULL;
    XR_CHECK(p, xrGetInstanceProcAddr(p->instance, "xrGetOpenGLESGraphicsRequirementsKHR", (PFN_xrVoidFunction *) &getReq),
             "xrGetInstanceProcAddr(GLES requirements)");
    XrGraphicsRequirementsOpenGLESKHR req = {XR_TYPE_GRAPHICS_REQUIREMENTS_OPENGL_ES_KHR};
    XR_CHECK(p, getReq(p->instance, p->system, &req), "xrGetOpenGLESGraphicsRequirementsKHR");

    EGLConfig cfg;
    EGLint id = 0, n = 0;
    eglQueryContext(p->dpy, p->ctx, EGL_CONFIG_ID, &id);
    const EGLint byId[] = {EGL_CONFIG_ID, id, EGL_NONE};
    eglChooseConfig(p->dpy, byId, &cfg, 1, &n);
    XrGraphicsBindingOpenGLESAndroidKHR gb = {XR_TYPE_GRAPHICS_BINDING_OPENGL_ES_ANDROID_KHR, NULL, p->dpy, cfg, p->ctx};
    XrSessionCreateInfo sc = {XR_TYPE_SESSION_CREATE_INFO, &gb, 0, p->system};
    XR_CHECK(p, xrCreateSession(p->instance, &sc, &p->session), "xrCreateSession");

    XrReferenceSpaceCreateInfo rs = {XR_TYPE_REFERENCE_SPACE_CREATE_INFO};
    rs.referenceSpaceType = XR_REFERENCE_SPACE_TYPE_LOCAL;
    rs.poseInReferenceSpace.orientation.w = 1.0f;
    XR_CHECK(p, xrCreateReferenceSpace(p->session, &rs, &p->space), "xrCreateReferenceSpace");

    uint32_t nv = 0;
    XrViewConfigurationView views[2] = {{XR_TYPE_VIEW_CONFIGURATION_VIEW}, {XR_TYPE_VIEW_CONFIGURATION_VIEW}};
    XR_CHECK(p, xrEnumerateViewConfigurationViews(p->instance, p->system, XR_VIEW_CONFIGURATION_TYPE_PRIMARY_STEREO, 2, &nv, views),
             "xrEnumerateViewConfigurationViews");
    char size[32];
    snprintf(size, sizeof size, "%ux%u", views[0].recommendedImageRectWidth, views[0].recommendedImageRectHeight);
    jsonStr(&p->out, "xrEyeSize", size);

    uint32_t nf = 0;
    XR_CHECK(p, xrEnumerateSwapchainFormats(p->session, 0, &nf, NULL), "xrEnumerateSwapchainFormats(count)");
    int64_t *formats = calloc(nf ? nf : 1, sizeof *formats);
    XrResult fr = xrEnumerateSwapchainFormats(p->session, nf, &nf, formats);
    if (XR_FAILED(fr)) {
        free(formats);
        return fail(p, "xrEnumerateSwapchainFormats", fr);
    }
    int64_t fmt = 0;
    for (uint32_t i = 0; i < nf && !fmt; i++) if (formats[i] == GL_SRGB8_ALPHA8) fmt = formats[i];
    for (uint32_t i = 0; i < nf && !fmt; i++) if (formats[i] == GL_RGBA8) fmt = formats[i];
    free(formats);
    jsonInt(&p->out, "xrSwapchainFormats", nf);
    if (!fmt) {
        snprintf(p->error, sizeof p->error, "no RGBA8 swapchain format");
        return 0;
    }
    jsonStr(&p->out, "xrSwapchainFormat", fmt == GL_SRGB8_ALPHA8 ? "SRGB8_ALPHA8" : "RGBA8");

    for (int e = 0; e < 2; e++) {
        XrSwapchainCreateInfo ci = {XR_TYPE_SWAPCHAIN_CREATE_INFO};
        ci.usageFlags = XR_SWAPCHAIN_USAGE_COLOR_ATTACHMENT_BIT | XR_SWAPCHAIN_USAGE_SAMPLED_BIT;
        ci.format = fmt;
        ci.sampleCount = 1;
        ci.width = views[e].recommendedImageRectWidth;
        ci.height = views[e].recommendedImageRectHeight;
        ci.faceCount = 1;
        ci.arraySize = 1;
        ci.mipCount = 1;
        XR_CHECK(p, xrCreateSwapchain(p->session, &ci, &p->eyes[e].handle), "xrCreateSwapchain");
        p->eyes[e].width = (int32_t) ci.width;
        p->eyes[e].height = (int32_t) ci.height;
        for (int i = 0; i < MAX_IMAGES; i++) p->eyes[e].images[i].type = XR_TYPE_SWAPCHAIN_IMAGE_OPENGL_ES_KHR;
        XR_CHECK(p, xrEnumerateSwapchainImages(p->eyes[e].handle, MAX_IMAGES, &p->eyes[e].count,
                                               (XrSwapchainImageBaseHeader *) p->eyes[e].images),
                 "xrEnumerateSwapchainImages");
    }
    glGenFramebuffers(1, &p->fbo);
    return 1;
}

/* Returns 0 when the session has ended or must end. */
static int poll_events(probe_t *p) {
    XrEventDataBuffer ev = {XR_TYPE_EVENT_DATA_BUFFER};
    while (xrPollEvent(p->instance, &ev) == XR_SUCCESS) {
        if (ev.type == XR_TYPE_EVENT_DATA_SESSION_STATE_CHANGED) {
            const XrEventDataSessionStateChanged *sc = (const XrEventDataSessionStateChanged *) &ev;
            p->state = sc->state;
            if ((int) sc->state > p->max_state && sc->state <= XR_SESSION_STATE_FOCUSED) p->max_state = (int) sc->state;
            LOGI("session state -> %s", state_name(sc->state));
            if (sc->state == XR_SESSION_STATE_READY) {
                XrSessionBeginInfo bi = {XR_TYPE_SESSION_BEGIN_INFO, NULL, XR_VIEW_CONFIGURATION_TYPE_PRIMARY_STEREO};
                if (XR_SUCCEEDED(xrBeginSession(p->session, &bi))) p->running = 1;
            } else if (sc->state == XR_SESSION_STATE_STOPPING) {
                xrEndSession(p->session);
                p->running = 0;
                return 0;
            } else if (sc->state == XR_SESSION_STATE_EXITING || sc->state == XR_SESSION_STATE_LOSS_PENDING) {
                p->running = 0;
                return 0;
            }
        } else if (ev.type == XR_TYPE_EVENT_DATA_INSTANCE_LOSS_PENDING) {
            p->running = 0;
            return 0;
        }
        ev.type = XR_TYPE_EVENT_DATA_BUFFER;
    }
    return 1;
}

static int render_frame(probe_t *p, float t, int *rendered) {
    XrFrameState fs = {XR_TYPE_FRAME_STATE};
    XR_CHECK(p, xrWaitFrame(p->session, NULL, &fs), "xrWaitFrame");
    XR_CHECK(p, xrBeginFrame(p->session, NULL), "xrBeginFrame");
    XrCompositionLayerProjectionView pv[2] = {{XR_TYPE_COMPOSITION_LAYER_PROJECTION_VIEW},
                                              {XR_TYPE_COMPOSITION_LAYER_PROJECTION_VIEW}};
    XrCompositionLayerProjection layer = {XR_TYPE_COMPOSITION_LAYER_PROJECTION};
    const XrCompositionLayerBaseHeader *layers[1] = {(const XrCompositionLayerBaseHeader *) &layer};
    uint32_t layerCount = 0;
    if (fs.shouldRender) {
        XrView views[2] = {{XR_TYPE_VIEW}, {XR_TYPE_VIEW}};
        XrViewState vs = {XR_TYPE_VIEW_STATE};
        XrViewLocateInfo li = {XR_TYPE_VIEW_LOCATE_INFO, NULL, XR_VIEW_CONFIGURATION_TYPE_PRIMARY_STEREO, fs.predictedDisplayTime, p->space};
        uint32_t nv = 0;
        XR_CHECK(p, xrLocateViews(p->session, &li, &vs, 2, &nv, views), "xrLocateViews");
        /* CraftXR purple (0.45,0.25,0.85) sweeping to blue (0.20,0.45,1.0) */
        float k = 0.5f + 0.5f * sinf(t * 2.0f);
        glBindFramebuffer(GL_FRAMEBUFFER, p->fbo);
        for (int e = 0; e < 2; e++) {
            uint32_t idx = 0;
            XR_CHECK(p, xrAcquireSwapchainImage(p->eyes[e].handle, NULL, &idx), "xrAcquireSwapchainImage");
            XrSwapchainImageWaitInfo wi = {XR_TYPE_SWAPCHAIN_IMAGE_WAIT_INFO, NULL, XR_INFINITE_DURATION};
            XR_CHECK(p, xrWaitSwapchainImage(p->eyes[e].handle, &wi), "xrWaitSwapchainImage");
            glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, p->eyes[e].images[idx].image, 0);
            glViewport(0, 0, p->eyes[e].width, p->eyes[e].height);
            glClearColor(0.45f + (0.20f - 0.45f) * k, 0.25f + (0.45f - 0.25f) * k, 0.85f + (1.0f - 0.85f) * k, 1.0f);
            glClear(GL_COLOR_BUFFER_BIT);
            XR_CHECK(p, xrReleaseSwapchainImage(p->eyes[e].handle, NULL), "xrReleaseSwapchainImage");
            pv[e].pose = views[e].pose;
            pv[e].fov = views[e].fov;
            pv[e].subImage.swapchain = p->eyes[e].handle;
            pv[e].subImage.imageRect.extent.width = p->eyes[e].width;
            pv[e].subImage.imageRect.extent.height = p->eyes[e].height;
        }
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
        layer.space = p->space;
        layer.viewCount = 2;
        layer.views = pv;
        layerCount = 1;
        (*rendered)++;
    }
    XrFrameEndInfo fe = {XR_TYPE_FRAME_END_INFO, NULL, fs.predictedDisplayTime, XR_ENVIRONMENT_BLEND_MODE_OPAQUE, layerCount, layers};
    XR_CHECK(p, xrEndFrame(p->session, &fe), "xrEndFrame");
    return 1;
}

static void run(probe_t *p, JavaVM *vm, jobject activity, int seconds) {
    double t0 = now_ms();
    if (!init_instance(p, vm, activity)) return;
    jsonNum(&p->out, "xrInstanceMs", now_ms() - t0);
    if (!init_egl(p) || !init_session(p)) return;
    jsonNum(&p->out, "xrSessionMs", now_ms() - t0);

    /* Wait for READY (runtime decides when the app may render). */
    double deadline = now_ms() + 5000;
    while (!p->running && now_ms() < deadline) {
        if (!poll_events(p)) break;
        struct timespec ts = {0, 10 * 1000000};
        nanosleep(&ts, NULL);
    }
    if (!p->running) {
        snprintf(p->error, sizeof p->error, "session never became ready (last state %s)", state_name(p->state));
        return;
    }
    jsonNum(&p->out, "xrReadyMs", now_ms() - t0);

    PFN_xrGetDisplayRefreshRateFB getRate = NULL;
    if (XR_SUCCEEDED(xrGetInstanceProcAddr(p->instance, "xrGetDisplayRefreshRateFB", (PFN_xrVoidFunction *) &getRate)) && getRate) {
        float hz = 0;
        if (XR_SUCCEEDED(getRate(p->session, &hz))) jsonNum(&p->out, "xrRefreshHz", hz);
    }

    int frames = 0, rendered = 0;
    double start = now_ms(), end = start + seconds * 1000.0;
    while (now_ms() < end && p->running) {
        if (!poll_events(p) || !p->running) break;
        if (!render_frame(p, (float) ((now_ms() - start) / 1000.0), &rendered)) return;
        frames++;
    }
    double elapsed = now_ms() - start;
    jsonInt(&p->out, "xrFrames", frames);
    jsonInt(&p->out, "xrFramesRendered", rendered);
    jsonNum(&p->out, "xrFps", elapsed > 0 ? frames * 1000.0 / elapsed : 0);
    jsonStr(&p->out, "xrMaxState", state_name((XrSessionState) p->max_state));

    /* Clean exit: ask the runtime to stop, keep pumping frames until STOPPING. */
    if (p->running) {
        xrRequestExitSession(p->session);
        double stopBy = now_ms() + 3000;
        while (p->running && now_ms() < stopBy) {
            if (!poll_events(p)) break;
            if (p->running && (p->state == XR_SESSION_STATE_SYNCHRONIZED || p->state == XR_SESSION_STATE_VISIBLE ||
                               p->state == XR_SESSION_STATE_FOCUSED)) {
                if (!render_frame(p, 0, &rendered)) break;
            }
        }
    }
    jsonBool(&p->out, "xrCleanExit", !p->running);
}

static void cleanup(probe_t *p) {
    if (p->fbo) glDeleteFramebuffers(1, &p->fbo);
    for (int e = 0; e < 2; e++) if (p->eyes[e].handle) xrDestroySwapchain(p->eyes[e].handle);
    if (p->space) xrDestroySpace(p->space);
    if (p->session) {
        if (p->running) xrEndSession(p->session);
        xrDestroySession(p->session);
    }
    if (p->instance) xrDestroyInstance(p->instance);
    if (p->dpy != EGL_NO_DISPLAY) {
        eglMakeCurrent(p->dpy, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        if (p->surf != EGL_NO_SURFACE) eglDestroySurface(p->dpy, p->surf);
        if (p->ctx != EGL_NO_CONTEXT) eglDestroyContext(p->dpy, p->ctx);
    }
}

JNIEXPORT jstring JNICALL
Java_dev_craftxr_launcher_XrProbe_nativeRun(JNIEnv *env, jclass clazz, jobject activity, jint seconds) {
    (void) clazz;
    probe_t *p = calloc(1, sizeof *p);
    p->dpy = EGL_NO_DISPLAY;
    p->ctx = EGL_NO_CONTEXT;
    p->surf = EGL_NO_SURFACE;
    p->out.buf[0] = '{';
    p->out.len = 1;
    JavaVM *vm = NULL;
    (*env)->GetJavaVM(env, &vm);
    jobject act = (*env)->NewGlobalRef(env, activity);
    double t0 = now_ms();
    run(p, vm, act, seconds);
    cleanup(p);
    (*env)->DeleteGlobalRef(env, act);
    jsonNum(&p->out, "xrTotalMs", now_ms() - t0);
    int ok = p->error[0] == 0;
    if (!ok) jsonStr(&p->out, "xrError", p->error);
    jsonBool(&p->out, "xrOk", ok);
    jraw(&p->out, "}");
    LOGI("%s", p->out.buf);
    jstring s = (*env)->NewStringUTF(env, p->out.buf);
    free(p);
    return s;
}
