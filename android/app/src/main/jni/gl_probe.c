/*
 * CraftXR - desktop OpenGL self-test through MobileGlues (Milestone 4).
 *
 * Loads libmobileglues.so (desktop GL on top of the Quest's OpenGL ES 3.2), asks its EGL front
 * end for an OpenGL 3.2 core context on an offscreen pbuffer, then does what Minecraft's renderer
 * does at its simplest: compiles "#version 150 core" shaders, uploads a vertex buffer, draws into
 * a texture-backed framebuffer and reads a pixel back. Returns a flat JSON object.
 *
 * Original CraftXR code.
 */
#include <EGL/egl.h>
#include <android/log.h>
#include <dlfcn.h>
#include <jni.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#define TAG "CraftXR/GL"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)

#ifndef EGL_OPENGL_API
#define EGL_OPENGL_API 0x30A2
#endif
#ifndef EGL_OPENGL_BIT
#define EGL_OPENGL_BIT 0x0008
#endif
#define X_EGL_CONTEXT_MAJOR_VERSION 0x3098
#define X_EGL_CONTEXT_MINOR_VERSION 0x30FB
#define X_EGL_CONTEXT_OPENGL_PROFILE_MASK 0x30FD
#define X_EGL_CONTEXT_OPENGL_CORE_PROFILE_BIT 0x00000001

/* Desktop GL enums used below (values shared with GLES). */
typedef unsigned int GLenum, GLuint, GLbitfield;
typedef int GLint, GLsizei;
typedef float GLfloat;
typedef char GLchar;
typedef unsigned char GLubyte, GLboolean;
typedef long GLsizeiptr;
#define GL_VENDOR 0x1F00
#define GL_RENDERER 0x1F01
#define GL_VERSION 0x1F02
#define GL_SHADING_LANGUAGE_VERSION 0x8B8C
#define GL_MAJOR_VERSION 0x821B
#define GL_MINOR_VERSION 0x821C
#define GL_VERTEX_SHADER 0x8B31
#define GL_FRAGMENT_SHADER 0x8B30
#define GL_COMPILE_STATUS 0x8B81
#define GL_LINK_STATUS 0x8B82
#define GL_ARRAY_BUFFER 0x8892
#define GL_STATIC_DRAW 0x88E4
#define GL_FLOAT 0x1406
#define GL_TRIANGLES 0x0004
#define GL_COLOR_BUFFER_BIT 0x4000
#define GL_RGBA 0x1908
#define GL_RGBA8 0x8058
#define GL_UNSIGNED_BYTE 0x1401
#define GL_TEXTURE_2D 0x0DE1
#define GL_TEXTURE_MIN_FILTER 0x2801
#define GL_NEAREST 0x2600
#define GL_FRAMEBUFFER 0x8D40
#define GL_COLOR_ATTACHMENT0 0x8CE0
#define GL_FRAMEBUFFER_COMPLETE 0x8CD5
#define GL_NO_ERROR 0

#define SIZE 64

/* ---- tiny JSON builder ---------------------------------------------------------------- */

typedef struct { char buf[4096]; size_t n; } json_t;

static void j_raw(json_t *j, const char *fmt, ...) {
    va_list ap;
    va_start(ap, fmt);
    int w = vsnprintf(j->buf + j->n, sizeof j->buf - j->n, fmt, ap);
    va_end(ap);
    if (w > 0) j->n += (size_t) w < sizeof j->buf - j->n ? (size_t) w : sizeof j->buf - j->n - 1;
}

static void j_key(json_t *j, const char *k) { j_raw(j, "%s\"%s\":", j->n > 1 ? "," : "", k); }

static void j_str(json_t *j, const char *k, const char *v) {
    j_key(j, k);
    if (!v) { j_raw(j, "null"); return; }
    j_raw(j, "\"");
    for (const char *c = v; *c && j->n < sizeof j->buf - 8; c++) {
        if (*c == '"' || *c == '\\') j_raw(j, "\\%c", *c);
        else if ((unsigned char) *c < 0x20) j_raw(j, " ");
        else j_raw(j, "%c", *c);
    }
    j_raw(j, "\"");
}

static void j_int(json_t *j, const char *k, long v) { j_key(j, k); j_raw(j, "%ld", v); }
static void j_bool(json_t *j, const char *k, int v) { j_key(j, k); j_raw(j, v ? "true" : "false"); }

static long now_ms(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return ts.tv_sec * 1000L + ts.tv_nsec / 1000000L;
}

/* ---- function tables -------------------------------------------------------------------- */

typedef void *(*getproc_fn)(const char *);

#define EGL_FUNCS(X) \
    X(EGLDisplay, eglGetDisplay, (EGLNativeDisplayType)) \
    X(EGLBoolean, eglInitialize, (EGLDisplay, EGLint *, EGLint *)) \
    X(EGLBoolean, eglBindAPI, (EGLenum)) \
    X(EGLBoolean, eglChooseConfig, (EGLDisplay, const EGLint *, EGLConfig *, EGLint, EGLint *)) \
    X(EGLSurface, eglCreatePbufferSurface, (EGLDisplay, EGLConfig, const EGLint *)) \
    X(EGLContext, eglCreateContext, (EGLDisplay, EGLConfig, EGLContext, const EGLint *)) \
    X(EGLBoolean, eglMakeCurrent, (EGLDisplay, EGLSurface, EGLSurface, EGLContext)) \
    X(EGLBoolean, eglDestroyContext, (EGLDisplay, EGLContext)) \
    X(EGLBoolean, eglDestroySurface, (EGLDisplay, EGLSurface)) \
    X(EGLint, eglGetError, (void))

#define GL_FUNCS(X) \
    X(const GLubyte *, glGetString, (GLenum)) \
    X(void, glGetIntegerv, (GLenum, GLint *)) \
    X(GLenum, glGetError, (void)) \
    X(GLuint, glCreateShader, (GLenum)) \
    X(void, glShaderSource, (GLuint, GLsizei, const GLchar *const *, const GLint *)) \
    X(void, glCompileShader, (GLuint)) \
    X(void, glGetShaderiv, (GLuint, GLenum, GLint *)) \
    X(void, glGetShaderInfoLog, (GLuint, GLsizei, GLsizei *, GLchar *)) \
    X(GLuint, glCreateProgram, (void)) \
    X(void, glAttachShader, (GLuint, GLuint)) \
    X(void, glBindAttribLocation, (GLuint, GLuint, const GLchar *)) \
    X(void, glLinkProgram, (GLuint)) \
    X(void, glGetProgramiv, (GLuint, GLenum, GLint *)) \
    X(void, glGetProgramInfoLog, (GLuint, GLsizei, GLsizei *, GLchar *)) \
    X(void, glUseProgram, (GLuint)) \
    X(GLint, glGetUniformLocation, (GLuint, const GLchar *)) \
    X(void, glUniform4f, (GLint, GLfloat, GLfloat, GLfloat, GLfloat)) \
    X(void, glGenVertexArrays, (GLsizei, GLuint *)) \
    X(void, glBindVertexArray, (GLuint)) \
    X(void, glGenBuffers, (GLsizei, GLuint *)) \
    X(void, glBindBuffer, (GLenum, GLuint)) \
    X(void, glBufferData, (GLenum, GLsizeiptr, const void *, GLenum)) \
    X(void, glVertexAttribPointer, (GLuint, GLint, GLenum, GLboolean, GLsizei, const void *)) \
    X(void, glEnableVertexAttribArray, (GLuint)) \
    X(void, glGenTextures, (GLsizei, GLuint *)) \
    X(void, glBindTexture, (GLenum, GLuint)) \
    X(void, glTexParameteri, (GLenum, GLenum, GLint)) \
    X(void, glTexImage2D, (GLenum, GLint, GLint, GLsizei, GLsizei, GLint, GLenum, GLenum, const void *)) \
    X(void, glGenFramebuffers, (GLsizei, GLuint *)) \
    X(void, glBindFramebuffer, (GLenum, GLuint)) \
    X(void, glFramebufferTexture2D, (GLenum, GLenum, GLenum, GLuint, GLint)) \
    X(GLenum, glCheckFramebufferStatus, (GLenum)) \
    X(void, glViewport, (GLint, GLint, GLsizei, GLsizei)) \
    X(void, glClearColor, (GLfloat, GLfloat, GLfloat, GLfloat)) \
    X(void, glClear, (GLbitfield)) \
    X(void, glDrawArrays, (GLenum, GLint, GLsizei)) \
    X(void, glReadPixels, (GLint, GLint, GLsizei, GLsizei, GLenum, GLenum, void *)) \
    X(void, glFinish, (void))

#define DECL(ret, name, args) typedef ret (*name##_t) args; static name##_t p_##name;
EGL_FUNCS(DECL)
GL_FUNCS(DECL)

static const char *VS =
    "#version 150 core\n"
    "in vec3 Position;\n"
    "void main() { gl_Position = vec4(Position, 1.0); }\n";

static const char *FS =
    "#version 150 core\n"
    "uniform vec4 ColorModulator;\n"
    "out vec4 fragColor;\n"
    "void main() { fragColor = ColorModulator; }\n";

static GLuint compile(GLenum type, const char *src, json_t *j, const char *key) {
    GLuint s = p_glCreateShader(type);
    p_glShaderSource(s, 1, &src, NULL);
    p_glCompileShader(s);
    GLint ok = 0;
    p_glGetShaderiv(s, GL_COMPILE_STATUS, &ok);
    if (!ok) {
        char log[512] = {0};
        p_glGetShaderInfoLog(s, sizeof log, NULL, log);
        j_str(j, key, log);
        return 0;
    }
    return s;
}

static int run(json_t *j, const char *mg_dir) {
    long t0 = now_ms();
    setenv("MG_DIR_PATH", mg_dir, 1);
    void *mg = dlopen("libmobileglues.so", RTLD_NOW | RTLD_LOCAL);
    if (!mg) { j_str(j, "glError", dlerror()); return 0; }
    j_int(j, "glLoadMs", now_ms() - t0);

#define LOAD_EGL(ret, name, args) \
    if (!(p_##name = (name##_t) dlsym(mg, #name))) { j_str(j, "glError", "missing " #name); return 0; }
    EGL_FUNCS(LOAD_EGL)
    getproc_fn getproc = (getproc_fn) dlsym(mg, "glXGetProcAddress");
    if (!getproc) { j_str(j, "glError", "missing glXGetProcAddress"); return 0; }
#define LOAD_GL(ret, name, args) \
    if (!(p_##name = (name##_t) getproc(#name))) { j_str(j, "glError", "missing " #name); return 0; }
    GL_FUNCS(LOAD_GL)

    EGLDisplay dpy = p_eglGetDisplay(EGL_DEFAULT_DISPLAY);
    if (dpy == EGL_NO_DISPLAY || !p_eglInitialize(dpy, NULL, NULL)) { j_str(j, "glError", "eglInitialize failed"); return 0; }
    if (!p_eglBindAPI(EGL_OPENGL_API)) { j_str(j, "glError", "eglBindAPI(OpenGL) failed"); return 0; }
    const EGLint cfg_attr[] = {EGL_SURFACE_TYPE, EGL_PBUFFER_BIT, EGL_RENDERABLE_TYPE, EGL_OPENGL_BIT,
                               EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8,
                               EGL_DEPTH_SIZE, 24, EGL_NONE};
    EGLConfig cfg;
    EGLint ncfg = 0;
    if (!p_eglChooseConfig(dpy, cfg_attr, &cfg, 1, &ncfg) || ncfg < 1) {
        j_str(j, "glError", "no EGL config for desktop GL");
        return 0;
    }
    const EGLint surf_attr[] = {EGL_WIDTH, SIZE, EGL_HEIGHT, SIZE, EGL_NONE};
    EGLSurface surf = p_eglCreatePbufferSurface(dpy, cfg, surf_attr);
    const EGLint ctx_attr[] = {X_EGL_CONTEXT_MAJOR_VERSION, 3, X_EGL_CONTEXT_MINOR_VERSION, 2,
                               X_EGL_CONTEXT_OPENGL_PROFILE_MASK, X_EGL_CONTEXT_OPENGL_CORE_PROFILE_BIT, EGL_NONE};
    EGLContext ctx = p_eglCreateContext(dpy, cfg, EGL_NO_CONTEXT, ctx_attr);
    if (surf == EGL_NO_SURFACE || ctx == EGL_NO_CONTEXT || !p_eglMakeCurrent(dpy, surf, surf, ctx)) {
        char msg[64];
        snprintf(msg, sizeof msg, "GL 3.2 core context failed (EGL 0x%x)", p_eglGetError());
        j_str(j, "glError", msg);
        return 0;
    }

    j_str(j, "glVendor", (const char *) p_glGetString(GL_VENDOR));
    j_str(j, "glRenderer", (const char *) p_glGetString(GL_RENDERER));
    j_str(j, "glVersion", (const char *) p_glGetString(GL_VERSION));
    j_str(j, "glslVersion", (const char *) p_glGetString(GL_SHADING_LANGUAGE_VERSION));
    GLint major = 0, minor = 0;
    p_glGetIntegerv(GL_MAJOR_VERSION, &major);
    p_glGetIntegerv(GL_MINOR_VERSION, &minor);
    j_int(j, "glMajor", major);
    j_int(j, "glMinor", minor);

    long ts = now_ms();
    GLuint vs = compile(GL_VERTEX_SHADER, VS, j, "glVertexLog");
    GLuint fs = compile(GL_FRAGMENT_SHADER, FS, j, "glFragmentLog");
    if (!vs || !fs) { j_str(j, "glError", "GLSL 150 core shader did not compile"); return 0; }
    GLuint prog = p_glCreateProgram();
    p_glAttachShader(prog, vs);
    p_glAttachShader(prog, fs);
    p_glBindAttribLocation(prog, 0, "Position");
    p_glLinkProgram(prog);
    GLint linked = 0;
    p_glGetProgramiv(prog, GL_LINK_STATUS, &linked);
    if (!linked) {
        char log[512] = {0};
        p_glGetProgramInfoLog(prog, sizeof log, NULL, log);
        j_str(j, "glLinkLog", log);
        j_str(j, "glError", "program did not link");
        return 0;
    }
    j_int(j, "glShaderMs", now_ms() - ts);

    GLuint tex, fbo, vao, vbo;
    p_glGenTextures(1, &tex);
    p_glBindTexture(GL_TEXTURE_2D, tex);
    p_glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
    p_glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, SIZE, SIZE, 0, GL_RGBA, GL_UNSIGNED_BYTE, NULL);
    p_glGenFramebuffers(1, &fbo);
    p_glBindFramebuffer(GL_FRAMEBUFFER, fbo);
    p_glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, tex, 0);
    GLenum status = p_glCheckFramebufferStatus(GL_FRAMEBUFFER);
    j_bool(j, "glFramebufferComplete", status == GL_FRAMEBUFFER_COMPLETE);

    /* One triangle that covers the whole viewport. */
    static const GLfloat verts[] = {-1.f, -1.f, 0.f, 3.f, -1.f, 0.f, -1.f, 3.f, 0.f};
    p_glGenVertexArrays(1, &vao);
    p_glBindVertexArray(vao);
    p_glGenBuffers(1, &vbo);
    p_glBindBuffer(GL_ARRAY_BUFFER, vbo);
    p_glBufferData(GL_ARRAY_BUFFER, sizeof verts, verts, GL_STATIC_DRAW);
    p_glVertexAttribPointer(0, 3, GL_FLOAT, 0, 0, NULL);
    p_glEnableVertexAttribArray(0);

    p_glViewport(0, 0, SIZE, SIZE);
    p_glClearColor(0.f, 0.f, 0.f, 1.f);
    p_glClear(GL_COLOR_BUFFER_BIT);
    p_glUseProgram(prog);
    p_glUniform4f(p_glGetUniformLocation(prog, "ColorModulator"), 0.2f, 0.6f, 1.0f, 1.0f);
    p_glDrawArrays(GL_TRIANGLES, 0, 3);
    unsigned char px[4] = {0};
    p_glReadPixels(SIZE / 2, SIZE / 2, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, px);
    p_glFinish();
    char pixel[32];
    snprintf(pixel, sizeof pixel, "%u,%u,%u,%u", px[0], px[1], px[2], px[3]);
    j_str(j, "glPixel", pixel);
    GLenum err = p_glGetError();
    j_int(j, "glErrorCode", (long) err);
    int pixel_ok = abs(px[0] - 51) <= 2 && abs(px[1] - 153) <= 2 && px[2] >= 253;

    p_eglMakeCurrent(dpy, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    p_eglDestroyContext(dpy, ctx);
    p_eglDestroySurface(dpy, surf);
    j_int(j, "glTotalMs", now_ms() - t0);
    if (!pixel_ok) j_str(j, "glError", "rendered pixel has the wrong colour");
    return pixel_ok && status == GL_FRAMEBUFFER_COMPLETE && err == GL_NO_ERROR;
}

/* String JvmBridge.nativeGlProbe(String mobileGluesDir) - JSON with "glOk" and details. */
JNIEXPORT jstring JNICALL
Java_dev_craftxr_launcher_JvmBridge_nativeGlProbe(JNIEnv *env, jclass clazz, jstring mgDir) {
    (void) clazz;
    json_t j;
    memset(&j, 0, sizeof j);
    j_raw(&j, "{");
    const char *dir = (*env)->GetStringUTFChars(env, mgDir, NULL);
    int ok = run(&j, dir);
    (*env)->ReleaseStringUTFChars(env, mgDir, dir);
    j_bool(&j, "glOk", ok);
    j_raw(&j, "}");
    LOGI("%s", j.buf);
    return (*env)->NewStringUTF(env, j.buf);
}
