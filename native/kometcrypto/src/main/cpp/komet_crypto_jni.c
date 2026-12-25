#include <jni.h>
#include <stdlib.h>

#include "komet_crypto.h"


static void throw_status(JNIEnv *env, kc_status status)
{
    jclass cls;
    jmethodID ctor;
    jobject error;

    cls = (*env)->FindClass(env, "pw/kometcrypto/KometCryptoException");
    if (cls == NULL) {
        return;
    }
    ctor = (*env)->GetMethodID(env, cls, "<init>", "(I)V");
    if (ctor == NULL) {
        return;
    }
    error = (*env)->NewObject(env, cls, ctor, (jint)status);
    if (error != NULL) {
        (*env)->Throw(env, (jthrowable)error);
    }
}

static jbyteArray to_java(JNIEnv *env, const uint8_t *bytes, size_t len)
{
    jbyteArray result = (*env)->NewByteArray(env, (jsize)len);
    if (result != NULL && len != 0u) {
        (*env)->SetByteArrayRegion(env, result, 0, (jsize)len,
                                   (const jbyte *)bytes);
    }
    return result;
}

JNIEXPORT jbyteArray JNICALL
Java_pw_kometcrypto_NativeCrypto_deriveKey(JNIEnv *env,
                                           jobject self,
                                           jbyteArray password)
{
    jsize password_len;
    jbyte *password_bytes;
    uint8_t key[KC_KEY_SIZE];
    kc_status status;
    jbyteArray result;

    (void)self;
    password_len = (*env)->GetArrayLength(env, password);
    password_bytes = (*env)->GetByteArrayElements(env, password, NULL);
    if (password_bytes == NULL) {
        return NULL;
    }
    status = kc_derive_key((const uint8_t *)password_bytes,
                           (size_t)password_len, key, sizeof(key));
    (*env)->ReleaseByteArrayElements(env, password, password_bytes, JNI_ABORT);
    if (status != KC_OK) {
        throw_status(env, status);
        return NULL;
    }
    result = to_java(env, key, sizeof(key));
    kc_wipe(key, sizeof(key));
    return result;
}

JNIEXPORT jbyteArray JNICALL
Java_pw_kometcrypto_NativeCrypto_encryptMessage(JNIEnv *env,
                                                jobject self,
                                                jbyteArray plaintext,
                                                jbyteArray key,
                                                jbyteArray nonce)
{
    jsize plaintext_len;
    jbyte *plaintext_bytes;
    jbyte *key_bytes;
    jbyte *nonce_bytes;
    uint8_t *out;
    size_t capacity;
    size_t out_len = 0u;
    kc_status status;
    jbyteArray result = NULL;

    (void)self;
    plaintext_len = (*env)->GetArrayLength(env, plaintext);
    capacity = kc_encrypt_message_bound((size_t)plaintext_len);
    if (capacity == 0u) {
        throw_status(env, KC_ERR_INVALID_ARGUMENT);
        return NULL;
    }
    out = (uint8_t *)malloc(capacity);
    if (out == NULL) {
        throw_status(env, KC_ERR_OUT_OF_MEMORY);
        return NULL;
    }
    plaintext_bytes = (*env)->GetByteArrayElements(env, plaintext, NULL);
    key_bytes = (*env)->GetByteArrayElements(env, key, NULL);
    nonce_bytes = (*env)->GetByteArrayElements(env, nonce, NULL);
    if (plaintext_bytes == NULL || key_bytes == NULL || nonce_bytes == NULL) {
        free(out);
        return NULL;
    }
    status = kc_encrypt_message(
        (const uint8_t *)plaintext_bytes, (size_t)plaintext_len,
        (const uint8_t *)key_bytes,
        (size_t)(*env)->GetArrayLength(env, key),
        (const uint8_t *)nonce_bytes,
        (size_t)(*env)->GetArrayLength(env, nonce), out, capacity, &out_len);
    (*env)->ReleaseByteArrayElements(env, plaintext, plaintext_bytes, JNI_ABORT);
    (*env)->ReleaseByteArrayElements(env, key, key_bytes, JNI_ABORT);
    (*env)->ReleaseByteArrayElements(env, nonce, nonce_bytes, JNI_ABORT);
    if (status == KC_OK) {
        result = to_java(env, out, out_len);
    } else {
        throw_status(env, status);
    }
    kc_wipe(out, capacity);
    free(out);
    return result;
}

JNIEXPORT jbyteArray JNICALL
Java_pw_kometcrypto_NativeCrypto_decryptMessage(JNIEnv *env,
                                                jobject self,
                                                jbyteArray text,
                                                jbyteArray key)
{
    jsize text_len;
    jbyte *text_bytes;
    jbyte *key_bytes;
    uint8_t *out;
    size_t capacity;
    size_t out_len = 0u;
    kc_status status;
    jbyteArray result = NULL;

    (void)self;
    text_len = (*env)->GetArrayLength(env, text);
    capacity = kc_decrypt_message_bound((size_t)text_len);
    out = (uint8_t *)malloc(capacity == 0u ? 1u : capacity);
    if (out == NULL) {
        throw_status(env, KC_ERR_OUT_OF_MEMORY);
        return NULL;
    }
    text_bytes = (*env)->GetByteArrayElements(env, text, NULL);
    key_bytes = (*env)->GetByteArrayElements(env, key, NULL);
    if (text_bytes == NULL || key_bytes == NULL) {
        free(out);
        return NULL;
    }
    status = kc_decrypt_message(
        (const uint8_t *)text_bytes, (size_t)text_len,
        (const uint8_t *)key_bytes,
        (size_t)(*env)->GetArrayLength(env, key), out, capacity, &out_len);
    (*env)->ReleaseByteArrayElements(env, text, text_bytes, JNI_ABORT);
    (*env)->ReleaseByteArrayElements(env, key, key_bytes, JNI_ABORT);
    if (status == KC_OK) {
        result = to_java(env, out, out_len);
    } else {
        throw_status(env, status);
    }
    kc_wipe(out, capacity == 0u ? 1u : capacity);
    free(out);
    return result;
}

JNIEXPORT jboolean JNICALL
Java_pw_kometcrypto_NativeCrypto_looksEncryptedMessage(JNIEnv *env,
                                                       jobject self,
                                                       jbyteArray text)
{
    jsize text_len;
    jbyte *text_bytes;
    int looks;

    (void)self;
    text_len = (*env)->GetArrayLength(env, text);
    text_bytes = (*env)->GetByteArrayElements(env, text, NULL);
    if (text_bytes == NULL) {
        return JNI_FALSE;
    }
    looks = kc_looks_encrypted_message((const uint8_t *)text_bytes,
                                       (size_t)text_len);
    (*env)->ReleaseByteArrayElements(env, text, text_bytes, JNI_ABORT);
    return looks ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jbyteArray JNICALL
Java_pw_kometcrypto_NativeCrypto_encryptImageBlob(JNIEnv *env,
                                                  jobject self,
                                                  jbyteArray plaintext,
                                                  jbyteArray key,
                                                  jbyteArray nonce)
{
    jsize plaintext_len;
    jbyte *plaintext_bytes;
    jbyte *key_bytes;
    jbyte *nonce_bytes;
    uint8_t *out;
    size_t capacity;
    size_t out_len = 0u;
    kc_status status;
    jbyteArray result = NULL;

    (void)self;
    plaintext_len = (*env)->GetArrayLength(env, plaintext);
    capacity = kc_encrypt_image_blob_bound((size_t)plaintext_len);
    if (capacity == 0u) {
        throw_status(env, KC_ERR_INVALID_ARGUMENT);
        return NULL;
    }
    out = (uint8_t *)malloc(capacity);
    if (out == NULL) {
        throw_status(env, KC_ERR_OUT_OF_MEMORY);
        return NULL;
    }
    plaintext_bytes = (*env)->GetByteArrayElements(env, plaintext, NULL);
    key_bytes = (*env)->GetByteArrayElements(env, key, NULL);
    nonce_bytes = (*env)->GetByteArrayElements(env, nonce, NULL);
    if (plaintext_bytes == NULL || key_bytes == NULL || nonce_bytes == NULL) {
        free(out);
        return NULL;
    }
    status = kc_encrypt_image_blob(
        (const uint8_t *)plaintext_bytes, (size_t)plaintext_len,
        (const uint8_t *)key_bytes,
        (size_t)(*env)->GetArrayLength(env, key),
        (const uint8_t *)nonce_bytes,
        (size_t)(*env)->GetArrayLength(env, nonce), out, capacity, &out_len);
    (*env)->ReleaseByteArrayElements(env, plaintext, plaintext_bytes, JNI_ABORT);
    (*env)->ReleaseByteArrayElements(env, key, key_bytes, JNI_ABORT);
    (*env)->ReleaseByteArrayElements(env, nonce, nonce_bytes, JNI_ABORT);
    if (status == KC_OK) {
        result = to_java(env, out, out_len);
    } else {
        throw_status(env, status);
    }
    free(out);
    return result;
}

JNIEXPORT jbyteArray JNICALL
Java_pw_kometcrypto_NativeCrypto_decryptImageBlob(JNIEnv *env,
                                                  jobject self,
                                                  jbyteArray blob,
                                                  jbyteArray key)
{
    jsize blob_len;
    jbyte *blob_bytes;
    jbyte *key_bytes;
    uint8_t *out;
    size_t capacity;
    size_t out_len = 0u;
    kc_status status;
    jbyteArray result = NULL;

    (void)self;
    blob_len = (*env)->GetArrayLength(env, blob);
    capacity = kc_decrypt_image_blob_bound((size_t)blob_len);
    out = (uint8_t *)malloc(capacity == 0u ? 1u : capacity);
    if (out == NULL) {
        throw_status(env, KC_ERR_OUT_OF_MEMORY);
        return NULL;
    }
    blob_bytes = (*env)->GetByteArrayElements(env, blob, NULL);
    key_bytes = (*env)->GetByteArrayElements(env, key, NULL);
    if (blob_bytes == NULL || key_bytes == NULL) {
        free(out);
        return NULL;
    }
    status = kc_decrypt_image_blob(
        (const uint8_t *)blob_bytes, (size_t)blob_len,
        (const uint8_t *)key_bytes,
        (size_t)(*env)->GetArrayLength(env, key), out, capacity, &out_len);
    (*env)->ReleaseByteArrayElements(env, blob, blob_bytes, JNI_ABORT);
    (*env)->ReleaseByteArrayElements(env, key, key_bytes, JNI_ABORT);
    if (status == KC_OK) {
        result = to_java(env, out, out_len);
    } else {
        throw_status(env, status);
    }
    kc_wipe(out, capacity == 0u ? 1u : capacity);
    free(out);
    return result;
}

JNIEXPORT jboolean JNICALL
Java_pw_kometcrypto_NativeCrypto_looksEncryptedImageBlob(JNIEnv *env,
                                                         jobject self,
                                                         jbyteArray blob)
{
    jsize blob_len;
    jbyte *blob_bytes;
    int looks;

    (void)self;
    blob_len = (*env)->GetArrayLength(env, blob);
    blob_bytes = (*env)->GetByteArrayElements(env, blob, NULL);
    if (blob_bytes == NULL) {
        return JNI_FALSE;
    }
    looks = kc_looks_encrypted_image_blob((const uint8_t *)blob_bytes,
                                          (size_t)blob_len);
    (*env)->ReleaseByteArrayElements(env, blob, blob_bytes, JNI_ABORT);
    return looks ? JNI_TRUE : JNI_FALSE;
}
