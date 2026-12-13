/* JNI bridge for com.gbalink.online.Native */
#include <android/log.h>
#include <android/native_window.h>
#include <android/native_window_jni.h>
#include <jni.h>
#include <pthread.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include "fsfront.h"

#define LOG(...) __android_log_print(ANDROID_LOG_INFO, "gbalink", __VA_ARGS__)
#define FN(name) Java_com_gbalink_online_Native_##name

static pthread_mutex_t g_winLock = PTHREAD_MUTEX_INITIALIZER;
static ANativeWindow* g_window;
static int32_t g_winW, g_winH;

JNIEXPORT jboolean JNICALL FN(load)(JNIEnv* env, jclass cls, jbyteArray rom, jint players, jboolean fsAssist) {
	(void) cls;
	jsize n = (*env)->GetArrayLength(env, rom);
	jbyte* data = (*env)->GetByteArrayElements(env, rom, NULL);
	bool ok = fs_load((const uint8_t*) data, (size_t) n, players, fsAssist);
	(*env)->ReleaseByteArrayElements(env, rom, data, JNI_ABORT);
	if (!ok) {
		LOG("load failed: %s", fs_last_log());
	}
	return ok;
}

JNIEXPORT void JNICALL FN(unload)(JNIEnv* env, jclass cls) {
	(void) env; (void) cls;
	fs_unload();
}

JNIEXPORT void JNICALL FN(setViewer)(JNIEnv* env, jclass cls, jint player, jboolean showAll) {
	(void) env; (void) cls;
	fs_set_viewer(player, showAll);
}

JNIEXPORT jbyteArray JNICALL FN(sramGet)(JNIEnv* env, jclass cls, jint seat) {
	(void) cls;
	size_t n = fs_sram_size(seat);
	const uint8_t* d = fs_sram_data(seat);
	if (!n || !d) {
		return NULL;
	}
	jbyteArray out = (*env)->NewByteArray(env, (jsize) n);
	(*env)->SetByteArrayRegion(env, out, 0, (jsize) n, (const jbyte*) d);
	return out;
}

JNIEXPORT jboolean JNICALL FN(sramSet)(JNIEnv* env, jclass cls, jint seat, jbyteArray data) {
	(void) cls;
	jsize n = (*env)->GetArrayLength(env, data);
	jbyte* d = (*env)->GetByteArrayElements(env, data, NULL);
	bool ok = fs_sram_write(seat, (const uint8_t*) d, (size_t) n);
	(*env)->ReleaseByteArrayElements(env, data, d, JNI_ABORT);
	return ok;
}

JNIEXPORT void JNICALL FN(reset)(JNIEnv* env, jclass cls) {
	(void) env; (void) cls;
	fs_reset();
}

JNIEXPORT jint JNICALL FN(stateCrc)(JNIEnv* env, jclass cls) {
	(void) env; (void) cls;
	return (jint) fs_state_crc();
}

/* Runs one frame; returns the number of stereo audio frames produced. */
JNIEXPORT jint JNICALL FN(runFrame)(JNIEnv* env, jclass cls, jintArray keys) {
	(void) cls;
	jint k[FS_MAX_PLAYERS] = {0};
	jsize n = (*env)->GetArrayLength(env, keys);
	(*env)->GetIntArrayRegion(env, keys, 0, n < FS_MAX_PLAYERS ? n : FS_MAX_PLAYERS, k);
	uint16_t kk[FS_MAX_PLAYERS];
	for (int i = 0; i < FS_MAX_PLAYERS; ++i) {
		kk[i] = (uint16_t) k[i];
	}
	fs_run_frame(kk);
	size_t frames;
	fs_audio(&frames, NULL);
	return (jint) frames;
}

/* Copies the last frame's audio (interleaved stereo) into out; returns frames. */
JNIEXPORT jint JNICALL FN(audio)(JNIEnv* env, jclass cls, jshortArray out) {
	(void) cls;
	size_t frames;
	const int16_t* a = fs_audio(&frames, NULL);
	jsize cap = (*env)->GetArrayLength(env, out) / 2;
	if (frames > (size_t) cap) {
		frames = (size_t) cap;
	}
	(*env)->SetShortArrayRegion(env, out, 0, (jsize) (frames * 2), a);
	return (jint) frames;
}

JNIEXPORT jint JNICALL FN(sampleRate)(JNIEnv* env, jclass cls) {
	(void) env; (void) cls;
	double rate;
	fs_audio(NULL, &rate);
	return (jint) (rate + 0.5);
}

JNIEXPORT void JNICALL FN(setSurface)(JNIEnv* env, jclass cls, jobject surface) {
	(void) cls;
	pthread_mutex_lock(&g_winLock);
	if (g_window) {
		ANativeWindow_release(g_window);
		g_window = NULL;
	}
	if (surface) {
		g_window = ANativeWindow_fromSurface(env, surface);
		g_winW = g_winH = 0;
	}
	pthread_mutex_unlock(&g_winLock);
}

/* Frame hand-off: the emulation thread captures (and optionally blends) each
 * frame into g_frame; a separate render thread presents it, so a slow or
 * vsync-blocked window never stalls emulation. Blending averages the frame
 * with the previous one, like the GBA LCD's ghosting: games that flicker
 * sprites every other frame (Four Swords shadows) look solid instead. */
static pthread_mutex_t g_frameLock = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t g_frameCond = PTHREAD_COND_INITIALIZER;
static uint16_t* g_frame;      /* what gets presented (w*h, tight) */
static uint16_t* g_prev;       /* last raw frame, for blending */
static unsigned g_fw, g_fh, g_fcap;
static unsigned g_seq, g_shown;

JNIEXPORT void JNICALL FN(capture)(JNIEnv* env, jclass cls, jboolean blend) {
	(void) env; (void) cls;
	unsigned w, h;
	size_t pitch;
	const uint16_t* px = fs_video(&w, &h, &pitch);
	if (!px || !w || !h) {
		return;
	}
	pthread_mutex_lock(&g_frameLock);
	bool fresh = false;
	if (w * h > g_fcap) {
		free(g_frame);
		free(g_prev);
		g_fcap = w * h;
		g_frame = malloc(g_fcap * 2);
		g_prev = malloc(g_fcap * 2);
		fresh = true;
	}
	if (w != g_fw || h != g_fh) {
		fresh = true;
	}
	g_fw = w;
	g_fh = h;
	for (unsigned y = 0; y < h; ++y) {
		const uint16_t* src = (const uint16_t*) ((const uint8_t*) px + y * pitch);
		uint16_t* dst = g_frame + (size_t) y * w;
		uint16_t* prev = g_prev + (size_t) y * w;
		if (blend && !fresh) {
			for (unsigned x = 0; x < w; ++x) {
				uint16_t a = src[x], b = prev[x];
				/* per-channel average of RGB565 without unpacking */
				dst[x] = (uint16_t) ((a & b) + (((a ^ b) & 0xF7DE) >> 1));
				prev[x] = a;
			}
		} else {
			memcpy(dst, src, w * 2);
			memcpy(prev, src, w * 2);
		}
	}
	++g_seq;
	pthread_cond_signal(&g_frameCond);
	pthread_mutex_unlock(&g_frameLock);
}

/* Render thread: waits up to timeoutMs for a new frame and shows it. */
JNIEXPORT jboolean JNICALL FN(present)(JNIEnv* env, jclass cls, jint timeoutMs) {
	(void) env; (void) cls;
	pthread_mutex_lock(&g_frameLock);
	if (g_seq == g_shown) {
		struct timespec ts;
		clock_gettime(CLOCK_REALTIME, &ts);
		ts.tv_nsec += (long) timeoutMs * 1000000L;
		ts.tv_sec += ts.tv_nsec / 1000000000L;
		ts.tv_nsec %= 1000000000L;
		pthread_cond_timedwait(&g_frameCond, &g_frameLock, &ts);
	}
	if (g_seq == g_shown || !g_frame) {
		pthread_mutex_unlock(&g_frameLock);
		return JNI_FALSE;
	}
	g_shown = g_seq;
	unsigned w = g_fw, h = g_fh;
	pthread_mutex_lock(&g_winLock);
	if (g_window) {
		if ((int32_t) w != g_winW || (int32_t) h != g_winH) {
			ANativeWindow_setBuffersGeometry(g_window, (int32_t) w, (int32_t) h, WINDOW_FORMAT_RGB_565);
			g_winW = (int32_t) w;
			g_winH = (int32_t) h;
		}
		ANativeWindow_Buffer buf;
		if (ANativeWindow_lock(g_window, &buf, NULL) == 0) {
			uint16_t* dst = buf.bits;
			unsigned rows = (unsigned) buf.height < h ? (unsigned) buf.height : h;
			unsigned cols = (unsigned) buf.width < w ? (unsigned) buf.width : w;
			for (unsigned y = 0; y < rows; ++y) {
				memcpy(dst + (size_t) y * buf.stride, g_frame + (size_t) y * w, cols * 2);
			}
			pthread_mutex_unlock(&g_frameLock); /* emulation may capture while we post */
			ANativeWindow_unlockAndPost(g_window);
			pthread_mutex_unlock(&g_winLock);
			return JNI_TRUE;
		}
	}
	pthread_mutex_unlock(&g_winLock);
	pthread_mutex_unlock(&g_frameLock);
	return JNI_FALSE;
}

JNIEXPORT jintArray JNICALL FN(videoSize)(JNIEnv* env, jclass cls) {
	(void) cls;
	unsigned w, h;
	fs_video(&w, &h, NULL);
	jint v[2] = { (jint) w, (jint) h };
	jintArray out = (*env)->NewIntArray(env, 2);
	(*env)->SetIntArrayRegion(env, out, 0, 2, v);
	return out;
}
