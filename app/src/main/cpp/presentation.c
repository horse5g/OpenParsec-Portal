#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <jni.h>
#include <time.h>
#include <stdint.h>
#include <string.h>

// Per-render-thread, reset for every window. Query an older submission
// without waiting on a fence. No GL resources or Java references retained.
struct submission { EGLuint64KHR id; int64_t swap, expected; };
struct timing {
    PFNEGLGETNEXTFRAMEIDANDROIDPROC next;
    PFNEGLGETFRAMETIMESTAMPSANDROIDPROC read;
    EGLint names[3];
    int count, failures, head, size;
    struct submission ring[8];
};
static _Thread_local struct timing t;

static int64_t monotonic_ns(void) {
    struct timespec v;
    clock_gettime(CLOCK_MONOTONIC,&v);
    return v.tv_sec*1000000000LL+v.tv_nsec;
}

JNIEXPORT jboolean JNICALL
Java_com_example_parsecdemo_PortalEglView_enableTiming(JNIEnv *env,jclass cls) {
    memset(&t,0,sizeof(t));
    EGLDisplay d=eglGetCurrentDisplay();
    EGLSurface s=eglGetCurrentSurface(EGL_DRAW);
    const char *extensions=eglQueryString(d,EGL_EXTENSIONS);
    if (!extensions || !strstr(extensions,"EGL_ANDROID_get_frame_timestamps")) return JNI_FALSE;
    PFNEGLGETFRAMETIMESTAMPSUPPORTEDANDROIDPROC supported=
        (void *)eglGetProcAddress("eglGetFrameTimestampSupportedANDROID");
    t.next=(void *)eglGetProcAddress("eglGetNextFrameIdANDROID");
    t.read=(void *)eglGetProcAddress("eglGetFrameTimestampsANDROID");
    if (!supported || !t.next || !t.read ||
        !eglSurfaceAttrib(d,s,EGL_TIMESTAMPS_ANDROID,EGL_TRUE)) {
        eglGetError();
        return JNI_FALSE;
    }
    if (!supported(d,s,EGL_DISPLAY_PRESENT_TIME_ANDROID)) {
        eglSurfaceAttrib(d,s,EGL_TIMESTAMPS_ANDROID,EGL_FALSE);
        eglGetError();
        return JNI_FALSE;
    }
    t.names[t.count++]=EGL_DISPLAY_PRESENT_TIME_ANDROID;
    if (supported(d,s,EGL_RENDERING_COMPLETE_TIME_ANDROID))
        t.names[t.count++]=EGL_RENDERING_COMPLETE_TIME_ANDROID;
    if (supported(d,s,EGL_COMPOSITION_LATCH_TIME_ANDROID))
        t.names[t.count++]=EGL_COMPOSITION_LATCH_TIME_ANDROID;
    return JNI_TRUE;
}

// One JNI crossing per submission, including swap and optional sampling.
// -1 = swap failed, 0 = pending, 1 = sample, 2 = switch back to EGL14.
JNIEXPORT jint JNICALL
Java_com_example_parsecdemo_PortalEglView_swapTimed(JNIEnv *env,jclass cls,
        jlong expected,jlong period,jlongArray sample) {
    EGLDisplay d=eglGetCurrentDisplay();
    EGLSurface s=eglGetCurrentSurface(EGL_DRAW);
    struct submission item={.expected=expected};
    int tracked=t.next(d,s,&item.id);
    if (!tracked) { eglGetError(); t.failures++; }
    // Keep automatic buffer timestamps and Android's normal backpressure.
    // Predictions stay in the ring for diagnostics only.
    item.swap=monotonic_ns();
    if (!eglSwapBuffers(d,s)) return -1;
    if (tracked) {
        if (t.size==8) { t.head=(t.head+1)%8; t.size--; t.failures++; }
        t.ring[(t.head+t.size++)%8]=item;
    }
    if (t.failures>=8) {
        eglSurfaceAttrib(d,s,EGL_TIMESTAMPS_ANDROID,EGL_FALSE);
        eglGetError();
        return 2;
    }
    if (t.size<4) return 0;
    struct submission old=t.ring[t.head];
    EGLnsecsANDROID stamps[3]={0};
    int ok=t.read(d,s,old.id,t.count,t.names,stamps);
    if (ok && stamps[0]==EGL_TIMESTAMP_PENDING_ANDROID && t.size<8) return 0;
    t.head=(t.head+1)%8;
    t.size--;
    if (!ok || stamps[0]<=old.swap || stamps[0]>monotonic_ns()+period) {
        if (!ok) eglGetError();
        t.failures++;
        return 0;
    }
    t.failures=0;
    jlong out[5]={old.swap,stamps[0],old.expected,0,0};
    for (int i=1;i<t.count;i++)
        out[t.names[i]==EGL_RENDERING_COMPLETE_TIME_ANDROID?3:4]=stamps[i];
    (*env)->SetLongArrayRegion(env,sample,0,5,out);
    return 1;
}
