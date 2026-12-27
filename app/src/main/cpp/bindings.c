#include <stdlib.h>
#include <stdatomic.h>
#include <stdbool.h>
#include <memory.h>
#include <string.h>
#include <pthread.h>

#include <unistd.h>

#include <jni.h>
#include <android/log.h>

#include "parsec.h"
#include "aaudio.h"

/* ---- Client-event state, updated from the event reader via
 *      clientPollEvents and read from the UI thread via the getters below.
 *      The app only ever has one active client, so module statics are fine. */
static atomic_int g_cursorRelative;
static atomic_int g_rumble=-1;
static pthread_mutex_t g_clipLock = PTHREAD_MUTEX_INITIALIZER;
static char *g_pendingClipboard = NULL;     // owned malloc'd copy of latest host user-data text

/* User-data message id used for clipboard interop. The official Parsec
 * desktop host's reserved clipboard id isn't in this public header, so the
 * SEND path is best-effort/experimental; the RECEIVE path treats ANY host
 * user-data as clipboard text (a desktop host's only user-data to a guest
 * is the clipboard). */
#define CLIPBOARD_MSG_ID 1

// Resolve inherited fields once in Parsec class initialization.
static jfieldID client_id, audio_id;

JNIEXPORT void JNICALL
Java_parsec_bindings_Parsec_cacheFields(JNIEnv *env, jclass cls)
{
    client_id=(*env)->GetFieldID(env,cls,"parsec","J");
    audio_id=(*env)->GetFieldID(env,cls,"aaudio","J");
}

static void *getPointer(JNIEnv *env, jobject instance, jfieldID id)
{
    return (void *) (*env)->GetLongField(env, instance, id);
}

static void setPointer(JNIEnv *env, jobject instance, jfieldID id, void *ptr)
{
    (*env)->SetLongField(env, instance, id, (long)ptr);
}

JNIEXPORT void JNICALL
Java_parsec_bindings_Parsec_setLogCallback(JNIEnv *env, jobject instance)
{
    // SDK messages may contain session URLs. Suppress in every build.
}

JNIEXPORT void JNICALL
Java_parsec_bindings_Parsec_init(JNIEnv *env, jobject instance)
{
    Parsec *parsec = NULL;
    ParsecInit(PARSEC_VER, NULL, NULL, &parsec);

    struct aaudio *aaudio = NULL;
    aaudio_init(&aaudio);

    setPointer(env, instance, client_id, parsec);
    setPointer(env, instance, audio_id, aaudio);
}

JNIEXPORT void JNICALL
Java_parsec_bindings_Parsec_destroy(JNIEnv *env, jobject instance)
{
    struct aaudio *aaudio = getPointer(env, instance, audio_id);
    aaudio_destroy(&aaudio);

    Parsec *parsec = getPointer(env, instance, client_id);
    ParsecDestroy(parsec);

    setPointer(env, instance, client_id, NULL);
    setPointer(env, instance, audio_id, NULL);
}

JNIEXPORT jint JNICALL
Java_parsec_bindings_Parsec_clientConnect(JNIEnv *env, jobject instance, jstring sessionID,
    jstring peerID, jint decoderSoftware, jint resolutionX, jint resolutionY, jint refreshRate)
{
    Parsec *parsec = getPointer(env, instance, client_id);

    const char *cSessionID = (*env)->GetStringUTFChars(env, sessionID, 0);
    const char *cPeerID = (*env)->GetStringUTFChars(env, peerID, 0);

    // Build a real ParsecClientConfig instead of passing NULL so the user's
    // Settings actually reach the SDK. NOTE: resolutionX/Y + refreshRate only
    // take effect when this client is the FIRST connection AND the owner of a
    // HOST_DESKTOP machine (per the SDK docs) — i.e. when streaming your own
    // PC. They're harmlessly ignored otherwise. Bitrate / H.265 / encoder-FPS
    // are host-side encoder settings (ParsecHostConfig) with no client field,
    // so they are intentionally NOT here.
    ParsecClientConfig cfg = {0};
    cfg.mediaContainer = CONTAINER_PARSEC; // native decode path
    cfg.protocol = PROTO_MODE_BUD;         // Parsec's low-latency transport
    cfg.decoderSoftware = decoderSoftware ? 1 : 0;
    cfg.resolutionX = resolutionX;
    cfg.resolutionY = resolutionY;
    cfg.refreshRate = refreshRate;
    cfg.pngCursor = false;                 // we render our own cursor

    // Fresh session — clear any stale event state.
    g_cursorRelative = 0;
    g_rumble = -1;
    pthread_mutex_lock(&g_clipLock);
    free(g_pendingClipboard);
    g_pendingClipboard=NULL;
    pthread_mutex_unlock(&g_clipLock);

    ParsecStatus e = ParsecClientConnect(parsec, &cfg, (char *) cSessionID, (char *) cPeerID);

    (*env)->ReleaseStringUTFChars(env, sessionID, cSessionID);
    (*env)->ReleaseStringUTFChars(env, peerID, cPeerID);

    return (jint) e;
}

JNIEXPORT void JNICALL
Java_parsec_bindings_Parsec_clientAudioDelay(JNIEnv *env, jobject instance, jint millis)
{
    aaudio_set_delay(getPointer(env, instance, audio_id), millis);
}

JNIEXPORT void JNICALL
Java_parsec_bindings_Parsec_clientPollAudio(JNIEnv *env, jobject instance)
{
    Parsec *parsec = getPointer(env, instance, client_id);
    struct aaudio *aaudio = getPointer(env, instance, audio_id);

    // Bound each nonblocking pass. After a scheduling gap feed recent
    // samples to the bounded PCM ring instead of waiting for video swaps.
    if (!parsec || !aaudio) return;
    aaudio_tick(aaudio);
    for (int i = 0; i < 4; ++i) {
        if (ParsecClientPollAudio(parsec, aaudio_play, 0, aaudio) != PARSEC_OK) break;
    }
}

JNIEXPORT void JNICALL
Java_parsec_bindings_Parsec_clientDestroy(JNIEnv *env, jobject instance)
{
    Parsec *parsec = getPointer(env, instance, client_id);
    ParsecClientDisconnect(parsec);
}

JNIEXPORT void JNICALL
Java_parsec_bindings_Parsec_clientSetDimensions(JNIEnv *env, jobject instance,
    jint x, jint y)
{
    Parsec *parsec = getPointer(env, instance, client_id);
    ParsecClientSetDimensions(parsec, (uint32_t) x, (uint32_t) y, 1.0f);
}

JNIEXPORT void JNICALL
Java_parsec_bindings_Parsec_clientGLDestroy(JNIEnv *env, jobject instance)
{
    Parsec *parsec = getPointer(env, instance, client_id);
    if (parsec) ParsecClientGLDestroy(parsec);
}

JNIEXPORT jint JNICALL
Java_parsec_bindings_Parsec_clientGLRenderStatus(JNIEnv *env, jobject instance)
{
    Parsec *parsec = getPointer(env, instance, client_id);
    return parsec ? (jint) ParsecClientGLRenderFrame(parsec, 0) : PARSEC_NOT_RUNNING;
}

JNIEXPORT jint JNICALL
Java_parsec_bindings_Parsec_clientSendMouseMotion(JNIEnv *env, jobject instance,
    jboolean relative, jint x, jint y)
{
    Parsec *parsec = getPointer(env, instance, client_id);

    ParsecMessage msg = {};
    msg.type = MESSAGE_MOUSE_MOTION;
    msg.mouseMotion.relative = relative;
    msg.mouseMotion.x = x;
    msg.mouseMotion.y = y;

    return (jint) ParsecClientSendMessage(parsec, &msg);
}

JNIEXPORT jint JNICALL
Java_parsec_bindings_Parsec_clientSendMouseWheel(JNIEnv *env, jobject instance, jint x, jint y)
{
    Parsec *parsec = getPointer(env, instance, client_id);

    ParsecMessage msg = {};
    msg.type = MESSAGE_MOUSE_WHEEL;
    msg.mouseWheel.x = x;
    msg.mouseWheel.y = y;

    return (jint) ParsecClientSendMessage(parsec, &msg);
}

JNIEXPORT jint JNICALL
Java_parsec_bindings_Parsec_clientSendGamepadButton(JNIEnv *env, jobject instance,
        jint gamepadID, jint button, jboolean pressed)
{
    Parsec *parsec = getPointer(env, instance, client_id);

    ParsecMessage msg = {};
    msg.type = MESSAGE_GAMEPAD_BUTTON;
    msg.gamepadButton.button = (ParsecGamepadButton) button;
    msg.gamepadButton.id = (uint32_t) gamepadID;
    msg.gamepadButton.pressed = pressed;

    return (jint) ParsecClientSendMessage(parsec, &msg);
}

JNIEXPORT jint JNICALL
Java_parsec_bindings_Parsec_clientSendGamepadAxis(JNIEnv *env, jobject instance,
        jint gamepadID, jint axis, jint value)
{
    Parsec *parsec = getPointer(env, instance, client_id);

    ParsecMessage msg = {};
    msg.type = MESSAGE_GAMEPAD_AXIS;
    msg.gamepadAxis.axis = (ParsecGamepadAxis) axis;
    msg.gamepadAxis.id = (uint32_t) gamepadID;
    // ParsecGamepadAxisMessage.value is int16_t; cast through that so the
    // sign bit is preserved when the Java side passes a negative axis value.
    msg.gamepadAxis.value = (int16_t) value;

    return (jint) ParsecClientSendMessage(parsec, &msg);
}

JNIEXPORT jint JNICALL
Java_parsec_bindings_Parsec_clientSendGamepadUnplug(JNIEnv *env, jobject instance,
        jint gamepadID)
{
    Parsec *parsec = getPointer(env, instance, client_id);
    ParsecMessage msg = {};
    msg.type = MESSAGE_GAMEPAD_UNPLUG;
    msg.gamepadUnplug.id = (uint32_t) gamepadID;
    return (jint) ParsecClientSendMessage(parsec, &msg);
}

JNIEXPORT jint JNICALL
Java_parsec_bindings_Parsec_clientSendKeyboard(JNIEnv *env, jobject instance,
        jint keyCode, jint keyMod, jboolean pressed)
{
    Parsec *parsec = getPointer(env, instance, client_id);

    ParsecMessage msg = {};
    msg.type = MESSAGE_KEYBOARD;
    msg.keyboard.code = (ParsecKeycode) keyCode;
    msg.keyboard.mod = (ParsecKeymod) keyMod;
    msg.keyboard.pressed = pressed;

    return (jint) ParsecClientSendMessage(parsec, &msg);
}

JNIEXPORT jint JNICALL
Java_parsec_bindings_Parsec_clientSendMouseButton(JNIEnv *env, jobject instance,
    jint button, jboolean pressed)
{
    Parsec *parsec = getPointer(env, instance, client_id);

    ParsecMessage msg = {};
    msg.type = MESSAGE_MOUSE_BUTTON;
    msg.mouseButton.button = (ParsecMouseButton) button;
    msg.mouseButton.pressed = pressed;

    return (jint) ParsecClientSendMessage(parsec, &msg);
}

JNIEXPORT jint JNICALL
Java_parsec_bindings_Parsec_clientConnectionStatus(JNIEnv *env, jobject instance)
{
    Parsec *parsec = getPointer(env, instance, client_id);
    if (!parsec) return PARSEC_NOT_RUNNING;
    ParsecClientStatus status = {0};
    ParsecStatus rc = ParsecClientGetStatus(parsec, &status);
    if (rc != PARSEC_OK) return (jint) rc;
    return status.networkFailure ? NETWORK_ERR_INTERRUPTED : PARSEC_OK;
}

/* ---- Latency / decoder metrics for the stats overlay ---- */
JNIEXPORT jfloat JNICALL
Java_parsec_bindings_Parsec_clientGetDecodeLatency(JNIEnv *env, jobject instance)
{
    Parsec *parsec = getPointer(env, instance, client_id);
    if (!parsec) return 0.0f;
    ParsecClientStatus status = {0};
    if (ParsecClientGetStatus(parsec, &status) != PARSEC_OK) return 0.0f;
    return status.metrics.decodeLatency;
}

JNIEXPORT jfloat JNICALL
Java_parsec_bindings_Parsec_clientGetNetworkLatency(JNIEnv *env, jobject instance)
{
    Parsec *parsec = getPointer(env, instance, client_id);
    if (!parsec) return 0.0f;
    ParsecClientStatus status = {0};
    if (ParsecClientGetStatus(parsec, &status) != PARSEC_OK) return 0.0f;
    return status.metrics.networkLatency;
}

JNIEXPORT jfloat JNICALL
Java_parsec_bindings_Parsec_clientGetEncodeLatency(JNIEnv *env, jobject instance)
{
    Parsec *parsec = getPointer(env, instance, client_id);
    if (!parsec) return 0.0f;
    ParsecClientStatus status = {0};
    if (ParsecClientGetStatus(parsec, &status) != PARSEC_OK) return 0.0f;
    return status.metrics.encodeLatency;
}

JNIEXPORT jboolean JNICALL
Java_parsec_bindings_Parsec_clientDecoderFellBack(JNIEnv *env, jobject instance)
{
    Parsec *parsec = getPointer(env, instance, client_id);
    if (!parsec) return JNI_FALSE;
    ParsecClientStatus status = {0};
    if (ParsecClientGetStatus(parsec, &status) != PARSEC_OK) return JNI_FALSE;
    return status.decoderFallback ? JNI_TRUE : JNI_FALSE;
}

/* ---- Client event pump. Called from the GL render thread once per frame.
 *      Drains all pending events (timeout 0) and stashes their state for the
 *      UI thread to consume via the getters below. */
JNIEXPORT void JNICALL
Java_parsec_bindings_Parsec_clientPollEvents(JNIEnv *env, jobject instance)
{
    Parsec *parsec = getPointer(env, instance, client_id);
    if (!parsec) return;

    ParsecClientEvent evt;
    for (int i=0; i<32 && ParsecClientPollEvents(parsec, 0, &evt); i++) {
        switch (evt.type) {
            case CLIENT_EVENT_CURSOR:
                if (evt.cursor.cursor.modeUpdate)
                    g_cursorRelative = evt.cursor.cursor.relative ? 1 : 0;
                // We render our own cursor, so drain any image buffer to
                // avoid leaking it.
                if (evt.cursor.cursor.imageUpdate && evt.cursor.key) {
                    void *buf = ParsecGetBuffer(parsec, evt.cursor.key);
                    if (buf) ParsecFree(buf);
                }
                break;
            case CLIENT_EVENT_RUMBLE:
                g_rumble=((evt.rumble.motorBig & 255)<<8) | (evt.rumble.motorSmall & 255);
                break;
            case CLIENT_EVENT_USER_DATA: {
                void *buf = ParsecGetBuffer(parsec, evt.userData.key);
                if (buf) {
                    char *copy = strdup((const char *) buf);
                    ParsecFree(buf);
                    if (copy) {
                        pthread_mutex_lock(&g_clipLock);
                        free(g_pendingClipboard);
                        g_pendingClipboard = copy;
                        pthread_mutex_unlock(&g_clipLock);
                    }
                }
                break;
            }
            default:
                break;
        }
    }
}

JNIEXPORT jboolean JNICALL
Java_parsec_bindings_Parsec_clientGetCursorRelative(JNIEnv *env, jobject instance)
{
    return g_cursorRelative ? JNI_TRUE : JNI_FALSE;
}

/** Returns packed (big<<8 | small) rumble values if a new rumble event is
 *  pending, clearing the flag; otherwise -1. */
JNIEXPORT jint JNICALL
Java_parsec_bindings_Parsec_clientPollRumble(JNIEnv *env, jobject instance)
{
    return atomic_exchange(&g_rumble,-1);
}

JNIEXPORT jboolean JNICALL
Java_parsec_bindings_Parsec_clientRumblePending(JNIEnv *env,jobject instance)
{
    return atomic_load(&g_rumble)>=0;
}

JNIEXPORT jboolean JNICALL
Java_parsec_bindings_Parsec_clientMetrics(JNIEnv *env,jobject instance,jfloatArray metrics)
{
    Parsec *ps=getPointer(env,instance,client_id);
    ParsecClientStatus status={0};
    if (!ps || !metrics || (*env)->GetArrayLength(env,metrics)<4 ||
        ParsecClientGetStatus(ps,&status)!=PARSEC_OK) return JNI_FALSE;
    jfloat data[]={status.metrics.networkLatency,status.metrics.encodeLatency,
                   status.metrics.decodeLatency,status.decoderFallback};
    (*env)->SetFloatArrayRegion(env,metrics,0,4,data);
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_parsec_bindings_Parsec_clientAudioStats(JNIEnv *env,jobject instance,jlongArray data)
{
    int64_t values[AUDIO_STATS];
    if (!data || (*env)->GetArrayLength(env,data)<AUDIO_STATS ||
        !aaudio_stats(getPointer(env,instance,audio_id),values)) return JNI_FALSE;
    (*env)->SetLongArrayRegion(env,data,0,AUDIO_STATS,values);
    return JNI_TRUE;
}

/** Returns the latest host user-data (clipboard) text and clears it, or null. */
JNIEXPORT jstring JNICALL
Java_parsec_bindings_Parsec_clientPollClipboard(JNIEnv *env, jobject instance)
{
    char *s = NULL;
    pthread_mutex_lock(&g_clipLock);
    s = g_pendingClipboard;
    g_pendingClipboard = NULL;
    pthread_mutex_unlock(&g_clipLock);
    if (!s) return NULL;
    jstring js = (*env)->NewStringUTF(env, s);
    free(s);
    return js;
}

JNIEXPORT jint JNICALL
Java_parsec_bindings_Parsec_clientSendUserData(JNIEnv *env, jobject instance,
    jint id, jstring text)
{
    Parsec *parsec = getPointer(env, instance, client_id);
    if (!parsec || !text) return -1;
    const char *c = (*env)->GetStringUTFChars(env, text, 0);
    ParsecStatus e = ParsecClientSendUserData(parsec, (uint32_t) id, (char *) c);
    (*env)->ReleaseStringUTFChars(env, text, c);
    return (jint) e;
}
