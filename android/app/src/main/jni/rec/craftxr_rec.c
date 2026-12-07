// libcraftxrrec.so: H.264/MP4 recorder for the CraftXR Camera (CraftXR Tools, dev.craftxr.tools.Recorder).
// Loaded by the game JVM. Frames arrive as RGBA (rows bottom-up) on the render thread; a worker thread converts
// them to NV12 and feeds Android's hardware encoder (AMediaCodec) and an MP4 muxer (AMediaMuxer). No audio.
#include <jni.h>
#include <android/log.h>
#include <fcntl.h>
#include <media/NdkMediaCodec.h>
#include <media/NdkMediaFormat.h>
#include <media/NdkMediaMuxer.h>
#include <pthread.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#define TAG "CraftXR/Rec"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)
#define COLOR_FormatYUV420SemiPlanar 21

typedef struct {
    AMediaCodec *codec;
    AMediaMuxer *muxer;
    int fd, track, muxing, width, height, stride, slice;
    uint8_t *frame;      // pending RGBA frame
    int64_t pts;
    int hasFrame, quit, failed;
    pthread_t thread;
    pthread_mutex_t lock;
    pthread_cond_t cond;
} Rec;

static Rec *rec;

static void drain(Rec *r, int64_t timeoutUs, int untilEos) {
    for (;;) {
        AMediaCodecBufferInfo info;
        ssize_t idx = AMediaCodec_dequeueOutputBuffer(r->codec, &info, timeoutUs);
        if (idx == AMEDIACODEC_INFO_TRY_AGAIN_LATER) {
            if (!untilEos) return;
            continue;
        }
        if (idx == AMEDIACODEC_INFO_OUTPUT_FORMAT_CHANGED) {
            AMediaFormat *fmt = AMediaCodec_getOutputFormat(r->codec);
            r->track = (int) AMediaMuxer_addTrack(r->muxer, fmt);
            AMediaFormat_delete(fmt);
            if (r->track < 0 || AMediaMuxer_start(r->muxer) != AMEDIA_OK) {
                LOGE("muxer start failed");
                r->failed = 1;
                return;
            }
            r->muxing = 1;
            continue;
        }
        if (idx < 0) continue; // buffers changed (old API)
        size_t size;
        uint8_t *data = AMediaCodec_getOutputBuffer(r->codec, (size_t) idx, &size);
        int config = (info.flags & AMEDIACODEC_BUFFER_FLAG_CODEC_CONFIG) != 0;
        if (data && info.size > 0 && r->muxing && !config) {
            AMediaMuxer_writeSampleData(r->muxer, (size_t) r->track, data, &info);
        }
        AMediaCodec_releaseOutputBuffer(r->codec, (size_t) idx, false);
        if (info.flags & AMEDIACODEC_BUFFER_FLAG_END_OF_STREAM) return;
    }
}

// RGBA (bottom-up rows) -> NV12 (top-down), BT.601 limited range.
static void convert(const uint8_t *rgba, uint8_t *out, int w, int h, int stride, int slice) {
    uint8_t *yPlane = out, *uv = out + (size_t) stride * slice;
    for (int y = 0; y < h; y++) {
        const uint8_t *src = rgba + (size_t) (h - 1 - y) * w * 4;
        uint8_t *dst = yPlane + (size_t) y * stride;
        for (int x = 0; x < w; x++) {
            int R = src[x * 4], G = src[x * 4 + 1], B = src[x * 4 + 2];
            dst[x] = (uint8_t) (((66 * R + 129 * G + 25 * B + 128) >> 8) + 16);
        }
        if ((y & 1) == 0) {
            uint8_t *d = uv + (size_t) (y / 2) * stride;
            for (int x = 0; x < w; x += 2) {
                int R = src[x * 4], G = src[x * 4 + 1], B = src[x * 4 + 2];
                int U = ((-38 * R - 74 * G + 112 * B + 128) >> 8) + 128;
                int V = ((112 * R - 94 * G - 18 * B + 128) >> 8) + 128;
                d[x] = (uint8_t) (U < 0 ? 0 : U > 255 ? 255 : U);
                d[x + 1] = (uint8_t) (V < 0 ? 0 : V > 255 ? 255 : V);
            }
        }
    }
}

static void *worker(void *arg) {
    Rec *r = arg;
    uint8_t *rgba = malloc((size_t) r->width * r->height * 4);
    for (;;) {
        pthread_mutex_lock(&r->lock);
        while (!r->hasFrame && !r->quit) pthread_cond_wait(&r->cond, &r->lock);
        int quit = r->quit && !r->hasFrame;
        int64_t pts = r->pts;
        if (r->hasFrame) memcpy(rgba, r->frame, (size_t) r->width * r->height * 4);
        r->hasFrame = 0;
        pthread_mutex_unlock(&r->lock);
        if (quit || r->failed) break;

        ssize_t in = AMediaCodec_dequeueInputBuffer(r->codec, 20000);
        if (in >= 0) {
            size_t cap;
            uint8_t *buf = AMediaCodec_getInputBuffer(r->codec, (size_t) in, &cap);
            size_t need = (size_t) r->stride * r->slice + (size_t) r->stride * ((r->height + 1) / 2);
            if (buf && cap >= need) {
                convert(rgba, buf, r->width, r->height, r->stride, r->slice);
                AMediaCodec_queueInputBuffer(r->codec, (size_t) in, 0, need, (uint64_t) pts, 0);
            } else {
                LOGE("input buffer too small: %zu < %zu", cap, need);
                AMediaCodec_queueInputBuffer(r->codec, (size_t) in, 0, 0, (uint64_t) pts, 0);
            }
        }
        drain(r, 0, 0);
    }
    // end of stream
    ssize_t in = AMediaCodec_dequeueInputBuffer(r->codec, 500000);
    if (in >= 0) {
        AMediaCodec_queueInputBuffer(r->codec, (size_t) in, 0, 0, 0, AMEDIACODEC_BUFFER_FLAG_END_OF_STREAM);
        if (!r->failed) drain(r, 10000, 1);
    }
    free(rgba);
    return NULL;
}

static jstring err(JNIEnv *env, const char *msg) {
    LOGE("%s", msg);
    return (*env)->NewStringUTF(env, msg);
}

static void destroy(Rec *r) {
    if (r->codec) {
        AMediaCodec_stop(r->codec);
        AMediaCodec_delete(r->codec);
    }
    if (r->muxer) {
        if (r->muxing) AMediaMuxer_stop(r->muxer);
        AMediaMuxer_delete(r->muxer);
    }
    if (r->fd >= 0) close(r->fd);
    free(r->frame);
    pthread_mutex_destroy(&r->lock);
    pthread_cond_destroy(&r->cond);
    free(r);
}

JNIEXPORT jstring JNICALL Java_dev_craftxr_tools_Recorder_nStart(JNIEnv *env, jclass cls, jstring jpath, jint w, jint h,
                                                                  jint fps, jint bitrate) {
    (void) cls;
    if (rec) return err(env, "already recording");
    if (w <= 0 || h <= 0 || (w & 1) || (h & 1)) return err(env, "bad size");
    Rec *r = calloc(1, sizeof(Rec));
    r->fd = -1;
    r->width = w;
    r->height = h;
    pthread_mutex_init(&r->lock, NULL);
    pthread_cond_init(&r->cond, NULL);

    const char *path = (*env)->GetStringUTFChars(env, jpath, NULL);
    r->fd = open(path, O_CREAT | O_RDWR | O_TRUNC, 0644);
    (*env)->ReleaseStringUTFChars(env, jpath, path);
    if (r->fd < 0) {
        destroy(r);
        return err(env, "cannot create the file");
    }
    r->muxer = AMediaMuxer_new(r->fd, AMEDIAMUXER_OUTPUT_FORMAT_MPEG_4);
    r->codec = AMediaCodec_createEncoderByType("video/avc");
    if (!r->muxer || !r->codec) {
        destroy(r);
        return err(env, "no H.264 encoder");
    }
    AMediaFormat *fmt = AMediaFormat_new();
    AMediaFormat_setString(fmt, AMEDIAFORMAT_KEY_MIME, "video/avc");
    AMediaFormat_setInt32(fmt, AMEDIAFORMAT_KEY_WIDTH, w);
    AMediaFormat_setInt32(fmt, AMEDIAFORMAT_KEY_HEIGHT, h);
    AMediaFormat_setInt32(fmt, AMEDIAFORMAT_KEY_COLOR_FORMAT, COLOR_FormatYUV420SemiPlanar);
    AMediaFormat_setInt32(fmt, AMEDIAFORMAT_KEY_BIT_RATE, bitrate);
    AMediaFormat_setInt32(fmt, AMEDIAFORMAT_KEY_FRAME_RATE, fps);
    AMediaFormat_setInt32(fmt, AMEDIAFORMAT_KEY_I_FRAME_INTERVAL, 1);
    media_status_t st = AMediaCodec_configure(r->codec, fmt, NULL, NULL, AMEDIACODEC_CONFIGURE_FLAG_ENCODE);
    AMediaFormat_delete(fmt);
    if (st != AMEDIA_OK) {
        destroy(r);
        return err(env, "encoder configure failed");
    }
    r->stride = w;
    r->slice = h;
    AMediaFormat *inFmt = AMediaCodec_getInputFormat(r->codec);
    if (inFmt) {
        int32_t v;
        if (AMediaFormat_getInt32(inFmt, AMEDIAFORMAT_KEY_STRIDE, &v) && v >= w) r->stride = v;
        if (AMediaFormat_getInt32(inFmt, "slice-height", &v) && v >= h) r->slice = v;
        AMediaFormat_delete(inFmt);
    }
    if (AMediaCodec_start(r->codec) != AMEDIA_OK) {
        destroy(r);
        return err(env, "encoder start failed");
    }
    r->frame = malloc((size_t) w * h * 4);
    if (pthread_create(&r->thread, NULL, worker, r) != 0) {
        destroy(r);
        return err(env, "no thread");
    }
    LOGI("recording %dx%d stride %d slice %d", w, h, r->stride, r->slice);
    rec = r;
    return NULL;
}

JNIEXPORT jboolean JNICALL Java_dev_craftxr_tools_Recorder_nFrame(JNIEnv *env, jclass cls, jobject buffer, jlong ptsUs) {
    (void) cls;
    Rec *r = rec;
    if (!r) return JNI_FALSE;
    uint8_t *src = (*env)->GetDirectBufferAddress(env, buffer);
    jlong cap = (*env)->GetDirectBufferCapacity(env, buffer);
    if (!src || cap < (jlong) r->width * r->height * 4) return JNI_FALSE;
    if (pthread_mutex_trylock(&r->lock) != 0) return JNI_FALSE;
    jboolean taken = JNI_FALSE;
    if (!r->hasFrame) {
        memcpy(r->frame, src, (size_t) r->width * r->height * 4);
        r->pts = ptsUs;
        r->hasFrame = 1;
        taken = JNI_TRUE;
        pthread_cond_signal(&r->cond);
    }
    pthread_mutex_unlock(&r->lock);
    return taken;
}

JNIEXPORT jstring JNICALL Java_dev_craftxr_tools_Recorder_nStop(JNIEnv *env, jclass cls) {
    (void) cls;
    Rec *r = rec;
    if (!r) return err(env, "not recording");
    rec = NULL;
    pthread_mutex_lock(&r->lock);
    r->quit = 1;
    pthread_cond_signal(&r->cond);
    pthread_mutex_unlock(&r->lock);
    pthread_join(r->thread, NULL);
    int wrote = r->muxing && !r->failed;
    destroy(r);
    LOGI("recording stopped (%s)", wrote ? "saved" : "nothing written");
    return wrote ? NULL : err(env, "nothing was recorded");
}
