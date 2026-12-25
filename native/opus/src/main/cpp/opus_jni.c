#include <jni.h>
#include <stdint.h>

#include "opus.h"

#define EXPORT __attribute__((visibility("default")))

static void throw_opus(JNIEnv *env, int error)
{
    jclass cls = (*env)->FindClass(env, "pw/opus/OpusException");
    if (cls != NULL) {
        (*env)->ThrowNew(env, cls, opus_strerror(error));
    }
}

EXPORT JNIEXPORT jlong JNICALL
Java_pw_opus_NativeOpus_encoderCreate(JNIEnv *env, jobject self, jint sample_rate,
                                      jint channels, jint application)
{
    int error = OPUS_OK;
    OpusEncoder *encoder;
    (void)self;

    encoder = opus_encoder_create((opus_int32)sample_rate, (int)channels,
                                  (int)application, &error);
    if (error != OPUS_OK || encoder == NULL) {
        throw_opus(env, error != OPUS_OK ? error : OPUS_ALLOC_FAIL);
        return 0;
    }
    return (jlong)(intptr_t)encoder;
}

EXPORT JNIEXPORT jint JNICALL
Java_pw_opus_NativeOpus_lookahead(JNIEnv *env, jobject self, jlong handle)
{
    OpusEncoder *encoder = (OpusEncoder *)(intptr_t)handle;
    opus_int32 lookahead = 0;
    int status;
    (void)self;

    if (encoder == NULL) {
        throw_opus(env, OPUS_INVALID_STATE);
        return 0;
    }
    status = opus_encoder_ctl(encoder, OPUS_GET_LOOKAHEAD(&lookahead));
    if (status != OPUS_OK) {
        throw_opus(env, status);
        return 0;
    }
    return (jint)lookahead;
}

/* One frame of 16-bit PCM in, one Opus packet out; answers the packet's length. */
EXPORT JNIEXPORT jint JNICALL
Java_pw_opus_NativeOpus_encode(JNIEnv *env, jobject self, jlong handle, jshortArray pcm,
                               jint frame_size, jbyteArray out)
{
    OpusEncoder *encoder = (OpusEncoder *)(intptr_t)handle;
    jshort *samples;
    jbyte *packet;
    jsize capacity;
    opus_int32 written;
    (void)self;

    if (encoder == NULL || pcm == NULL || out == NULL) {
        throw_opus(env, OPUS_BAD_ARG);
        return 0;
    }
    capacity = (*env)->GetArrayLength(env, out);
    samples = (*env)->GetShortArrayElements(env, pcm, NULL);
    packet = (*env)->GetByteArrayElements(env, out, NULL);
    if (samples == NULL || packet == NULL) {
        if (samples != NULL) (*env)->ReleaseShortArrayElements(env, pcm, samples, JNI_ABORT);
        if (packet != NULL) (*env)->ReleaseByteArrayElements(env, out, packet, JNI_ABORT);
        return 0;
    }
    written = opus_encode(encoder, (const opus_int16 *)samples, (int)frame_size,
                          (unsigned char *)packet, (opus_int32)capacity);
    (*env)->ReleaseShortArrayElements(env, pcm, samples, JNI_ABORT);
    (*env)->ReleaseByteArrayElements(env, out, packet, written > 0 ? 0 : JNI_ABORT);
    if (written < 0) {
        throw_opus(env, (int)written);
        return 0;
    }
    return (jint)written;
}

EXPORT JNIEXPORT void JNICALL
Java_pw_opus_NativeOpus_encoderDestroy(JNIEnv *env, jobject self, jlong handle)
{
    (void)env;
    (void)self;
    opus_encoder_destroy((OpusEncoder *)(intptr_t)handle);
}
