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

typedef struct {
    jbyteArray array;
    jbyte *bytes;
    size_t len;
    jboolean copied;
} input;

typedef struct {
    size_t cap;
    uint8_t *bytes;
    size_t len;
} output;

typedef struct {
    input *inputs[5];
    output *outputs[3];
} crypto_call;

#define IN(arg) (const uint8_t *)(arg).bytes, (arg).len
#define OUT(arg) (arg).bytes, (arg).cap, &(arg).len

static void release_call(JNIEnv *env, const crypto_call *call)
{
    size_t i;
    for (i = 0; i < sizeof(call->inputs) / sizeof(call->inputs[0]); ++i) {
        input *in = call->inputs[i];
        if (in == NULL || in->bytes == NULL) {
            continue;
        }
        if (in->copied) {
            kc_wipe(in->bytes, in->len);
        }
        (*env)->ReleaseByteArrayElements(env, in->array, in->bytes, JNI_ABORT);
    }
    for (i = 0; i < sizeof(call->outputs) / sizeof(call->outputs[0]); ++i) {
        output *out = call->outputs[i];
        if (out != NULL && out->bytes != NULL) {
            kc_wipe(out->bytes, out->cap == 0u ? 1u : out->cap);
            free(out->bytes);
        }
    }
}

static int prepare_call(JNIEnv *env, const crypto_call *call)
{
    size_t i;
    for (i = 0; i < sizeof(call->outputs) / sizeof(call->outputs[0]); ++i) {
        output *out = call->outputs[i];
        if (out == NULL) {
            break;
        }
        if (out->cap > INT32_MAX) {
            release_call(env, call);
            throw_status(env, KC_ERR_TOO_LONG);
            return 0;
        }
        out->bytes = (uint8_t *)malloc(out->cap == 0u ? 1u : out->cap);
        if (out->bytes == NULL) {
            release_call(env, call);
            throw_status(env, KC_ERR_OUT_OF_MEMORY);
            return 0;
        }
    }
    for (i = 0; i < sizeof(call->inputs) / sizeof(call->inputs[0]); ++i) {
        input *in = call->inputs[i];
        if (in == NULL || in->array == NULL) {
            continue;
        }
        in->len = (size_t)(*env)->GetArrayLength(env, in->array);
        if (in->len == 0u) {
            continue;
        }
        in->bytes = (*env)->GetByteArrayElements(env, in->array, &in->copied);
        if (in->bytes == NULL) {
            release_call(env, call);
            return 0;
        }
    }
    return 1;
}

static jbyteArray finish_one(JNIEnv *env, const crypto_call *call, kc_status status)
{
    output *out = call->outputs[0];
    jbyteArray result = NULL;
    if (status == KC_OK) {
        result = to_java(env, out->bytes, out->len);
    } else {
        throw_status(env, status);
    }
    release_call(env, call);
    return result;
}

static jobjectArray finish_many(JNIEnv *env, const crypto_call *call, kc_status status)
{
    jobjectArray result = NULL;
    jclass cls;
    jsize i;
    jsize count = call->outputs[2] == NULL ? 2 : 3;
    if (status != KC_OK) {
        throw_status(env, status);
    } else {
        cls = (*env)->FindClass(env, "[B");
        if (cls != NULL) {
            result = (*env)->NewObjectArray(env, count, cls, NULL);
        }
        for (i = 0; result != NULL && i < count; ++i) {
            output *out = call->outputs[i];
            jbyteArray bytes = to_java(env, out->bytes, out->len);
            if (bytes == NULL) {
                break;
            }
            (*env)->SetObjectArrayElement(env, result, i, bytes);
            if ((*env)->ExceptionCheck(env)) {
                break;
            }
        }
    }
    release_call(env, call);
    return result;
}

JNIEXPORT jbyteArray JNICALL
Java_pw_kometcrypto_NativeCrypto_identityCreate(JNIEnv *env, jobject self,
                                                jbyteArray seed)
{
    input material = {.array = seed};
    output identity = {.cap = KC_IDENTITY_SIZE};
    crypto_call call = {{&material}, {&identity}};
    kc_status status;

    (void)self;
    if (!prepare_call(env, &call)) {
        return NULL;
    }
    status = kc_identity_create(IN(material), OUT(identity));
    return finish_one(env, &call, status);
}

JNIEXPORT jbyteArray JNICALL
Java_pw_kometcrypto_NativeCrypto_identityPublicKey(JNIEnv *env, jobject self,
                                                   jbyteArray identity)
{
    input id = {.array = identity};
    output key = {.cap = KC_PUBLIC_KEY_SIZE};
    crypto_call call = {{&id}, {&key}};
    kc_status status;

    (void)self;
    if (!prepare_call(env, &call)) {
        return NULL;
    }
    status = kc_identity_public_key(IN(id), OUT(key));
    return finish_one(env, &call, status);
}

JNIEXPORT jbyteArray JNICALL
Java_pw_kometcrypto_NativeCrypto_fingerprint(JNIEnv *env, jobject self,
                                             jlong my_id, jbyteArray my_public,
                                             jlong peer_id, jbyteArray peer_public)
{
    input mine = {.array = my_public};
    input peer = {.array = peer_public};
    output digits = {.cap = KC_FINGERPRINT_DIGITS};
    crypto_call call = {{&mine, &peer}, {&digits}};
    kc_status status;

    (void)self;
    if (!prepare_call(env, &call)) {
        return NULL;
    }
    status = kc_fingerprint(my_id, IN(mine), peer_id, IN(peer), OUT(digits));
    return finish_one(env, &call, status);
}

JNIEXPORT jint JNICALL
Java_pw_kometcrypto_NativeCrypto_classifyText(JNIEnv *env, jobject self,
                                              jbyteArray text)
{
    input message = {.array = text};
    crypto_call call = {.inputs = {&message}};
    int result;

    (void)self;
    if (!prepare_call(env, &call)) {
        return KC_TEXT_NONE;
    }
    result = kc_classify_text(IN(message));
    release_call(env, &call);
    return (jint)result;
}

JNIEXPORT jobjectArray JNICALL
Java_pw_kometcrypto_NativeCrypto_handshakePeek(JNIEnv *env, jobject self,
                                               jbyteArray text)
{
    input message = {.array = text};
    output type = {.cap = 1u, .len = 1u};
    output offer_id = {.cap = KC_OFFER_ID_SIZE, .len = KC_OFFER_ID_SIZE};
    output key = {.cap = KC_PUBLIC_KEY_SIZE, .len = KC_PUBLIC_KEY_SIZE};
    crypto_call call = {{&message}, {&type, &offer_id, &key}};
    kc_status status;

    (void)self;
    if (!prepare_call(env, &call)) {
        return NULL;
    }
    status = kc_handshake_peek(IN(message), type.bytes, offer_id.bytes,
                               offer_id.cap, key.bytes, key.cap);
    return finish_many(env, &call, status);
}

JNIEXPORT jobjectArray JNICALL
Java_pw_kometcrypto_NativeCrypto_sessionOffer(JNIEnv *env, jobject self,
                                              jbyteArray identity, jlong chat_id,
                                              jlong my_id, jlong peer_id,
                                              jbyteArray random)
{
    input id = {.array = identity};
    input material = {.array = random};
    output text = {.cap = KC_HANDSHAKE_TEXT_BOUND};
    output pending = {.cap = KC_PENDING_STATE_SIZE};
    crypto_call call = {{&id, &material}, {&text, &pending}};
    kc_status status;

    (void)self;
    if (!prepare_call(env, &call)) {
        return NULL;
    }
    status = kc_session_offer(IN(id), chat_id, my_id, peer_id, IN(material),
                              OUT(text), OUT(pending));
    return finish_many(env, &call, status);
}

JNIEXPORT jobjectArray JNICALL
Java_pw_kometcrypto_NativeCrypto_sessionAnswer(JNIEnv *env, jobject self,
                                               jbyteArray identity, jlong chat_id,
                                               jlong my_id, jlong peer_id,
                                               jbyteArray offer_text,
                                               jbyteArray old_state,
                                               jbyteArray random)
{
    input id = {.array = identity};
    input offer = {.array = offer_text};
    input previous = {.array = old_state};
    input material = {.array = random};
    output text = {.cap = KC_HANDSHAKE_TEXT_BOUND};
    output state = {.cap = KC_SESSION_STATE_MAX};
    crypto_call call = {{&id, &offer, &previous, &material}, {&text, &state}};
    kc_status status;

    (void)self;
    if (!prepare_call(env, &call)) {
        return NULL;
    }
    status = kc_session_answer(IN(id), chat_id, my_id, peer_id, IN(offer),
                               IN(previous), IN(material), OUT(text), OUT(state));
    return finish_many(env, &call, status);
}

JNIEXPORT jbyteArray JNICALL
Java_pw_kometcrypto_NativeCrypto_sessionAccept(JNIEnv *env, jobject self,
                                               jbyteArray identity,
                                               jbyteArray pending,
                                               jbyteArray answer_text,
                                               jbyteArray expected_peer,
                                               jbyteArray random)
{
    input id = {.array = identity};
    input offer = {.array = pending};
    input answer = {.array = answer_text};
    input peer = {.array = expected_peer};
    input material = {.array = random};
    output state = {.cap = KC_SESSION_STATE_MAX};
    crypto_call call = {{&id, &offer, &answer, &peer, &material}, {&state}};
    kc_status status;

    (void)self;
    if (!prepare_call(env, &call)) {
        return NULL;
    }
    status = kc_session_accept(IN(id), IN(offer), IN(answer), IN(peer),
                               IN(material), OUT(state));
    return finish_one(env, &call, status);
}

JNIEXPORT jobjectArray JNICALL
Java_pw_kometcrypto_NativeCrypto_sessionEncrypt(JNIEnv *env, jobject self,
                                                jbyteArray state, jint content_type,
                                                jbyteArray plaintext,
                                                jbyteArray random)
{
    input current = {.array = state};
    input plain = {.array = plaintext};
    input material = {.array = random};
    size_t len = (size_t)(*env)->GetArrayLength(env, plaintext);
    output text = {.cap = kc_session_encrypt_bound(len)};
    output next = {.cap = KC_SESSION_STATE_MAX};
    crypto_call call = {{&current, &plain, &material}, {&text, &next}};
    kc_status status;

    (void)self;
    if (text.cap == 0u) {
        throw_status(env, KC_ERR_TOO_LONG);
        return NULL;
    }
    if (!prepare_call(env, &call)) {
        return NULL;
    }
    status = kc_session_encrypt(IN(current), (uint8_t)content_type, IN(plain),
                                IN(material), OUT(text), OUT(next));
    return finish_many(env, &call, status);
}

JNIEXPORT jobjectArray JNICALL
Java_pw_kometcrypto_NativeCrypto_sessionDecrypt(JNIEnv *env, jobject self,
                                                jbyteArray state, jbyteArray text)
{
    input current = {.array = state};
    input message = {.array = text};
    output type = {.cap = 1u, .len = 1u};
    output plain = {.cap = (size_t)(*env)->GetArrayLength(env, text)};
    output next = {.cap = KC_SESSION_STATE_MAX};
    crypto_call call = {{&current, &message}, {&type, &plain, &next}};
    kc_status status;

    (void)self;
    if (!prepare_call(env, &call)) {
        return NULL;
    }
    status = kc_session_decrypt(IN(current), IN(message), type.bytes,
                                OUT(plain), OUT(next));
    return finish_many(env, &call, status);
}

JNIEXPORT jbyteArray JNICALL
Java_pw_kometcrypto_NativeCrypto_sessionPeerPublicKey(JNIEnv *env, jobject self,
                                                      jbyteArray state)
{
    input current = {.array = state};
    output key = {.cap = KC_PUBLIC_KEY_SIZE};
    crypto_call call = {{&current}, {&key}};
    kc_status status;

    (void)self;
    if (!prepare_call(env, &call)) {
        return NULL;
    }
    status = kc_session_peer_public_key(IN(current), OUT(key));
    return finish_one(env, &call, status);
}

JNIEXPORT jbyteArray JNICALL
Java_pw_kometcrypto_NativeCrypto_localSeal(JNIEnv *env, jobject self,
                                           jbyteArray key, jbyteArray plaintext,
                                           jbyteArray aad, jbyteArray nonce)
{
    input secret = {.array = key};
    input plain = {.array = plaintext};
    input label = {.array = aad};
    input iv = {.array = nonce};
    size_t len = (size_t)(*env)->GetArrayLength(env, plaintext);
    output blob = {.cap = kc_local_seal_bound(len)};
    crypto_call call = {{&secret, &plain, &label, &iv}, {&blob}};
    kc_status status;

    (void)self;
    if (!prepare_call(env, &call)) {
        return NULL;
    }
    status = kc_local_seal(IN(secret), IN(iv), IN(label), IN(plain), OUT(blob));
    return finish_one(env, &call, status);
}

JNIEXPORT jbyteArray JNICALL
Java_pw_kometcrypto_NativeCrypto_localOpen(JNIEnv *env, jobject self,
                                           jbyteArray key, jbyteArray blob,
                                           jbyteArray aad)
{
    input secret = {.array = key};
    input sealed = {.array = blob};
    input label = {.array = aad};
    output plain = {.cap = (size_t)(*env)->GetArrayLength(env, blob)};
    crypto_call call = {{&secret, &sealed, &label}, {&plain}};
    kc_status status;

    (void)self;
    if (!prepare_call(env, &call)) {
        return NULL;
    }
    status = kc_local_open(IN(secret), IN(label), IN(sealed), OUT(plain));
    return finish_one(env, &call, status);
}

JNIEXPORT jbyteArray JNICALL
Java_pw_kometcrypto_NativeCrypto_exportSeal(JNIEnv *env, jobject self,
                                            jbyteArray password, jint memory_kib,
                                            jint passes, jbyteArray container,
                                            jbyteArray random)
{
    input pass = {.array = password};
    input plain = {.array = container};
    input material = {.array = random};
    size_t len = (size_t)(*env)->GetArrayLength(env, container);
    output blob = {.cap = kc_export_seal_bound(len)};
    crypto_call call = {{&pass, &plain, &material}, {&blob}};
    kc_status status;

    (void)self;
    if (!prepare_call(env, &call)) {
        return NULL;
    }
    status = kc_export_seal(IN(pass), (uint32_t)memory_kib, (uint32_t)passes,
                            IN(material), IN(plain), OUT(blob));
    return finish_one(env, &call, status);
}

JNIEXPORT jbyteArray JNICALL
Java_pw_kometcrypto_NativeCrypto_exportOpen(JNIEnv *env, jobject self,
                                            jbyteArray password, jbyteArray blob)
{
    input pass = {.array = password};
    input sealed = {.array = blob};
    size_t len = (size_t)(*env)->GetArrayLength(env, blob);
    output container = {.cap = kc_export_open_bound(len)};
    crypto_call call = {{&pass, &sealed}, {&container}};
    kc_status status;

    (void)self;
    if (!prepare_call(env, &call)) {
        return NULL;
    }
    status = kc_export_open(IN(pass), IN(sealed), OUT(container));
    return finish_one(env, &call, status);
}

JNIEXPORT jbyteArray JNICALL
Java_pw_kometcrypto_NativeCrypto_fileInit(JNIEnv *env, jobject self,
                                          jbyteArray key, jbyteArray nonce,
                                          jboolean seal)
{
    input secret = {.array = key};
    input iv = {.array = nonce};
    output context = {.cap = KC_FILE_CTX_SIZE, .len = KC_FILE_CTX_SIZE};
    crypto_call call = {{&secret, &iv}, {&context}};
    kc_status status;

    (void)self;
    if (!prepare_call(env, &call)) {
        return NULL;
    }
    status = seal ? kc_file_seal_init(context.bytes, context.cap, IN(secret), IN(iv))
                  : kc_file_open_init(context.bytes, context.cap, IN(secret), IN(iv));
    return finish_one(env, &call, status);
}

JNIEXPORT jbyteArray JNICALL
Java_pw_kometcrypto_NativeCrypto_fileChunk(JNIEnv *env, jobject self,
                                           jbyteArray context, jbyteArray data,
                                           jboolean last, jboolean seal)
{
    uint8_t ctx[KC_FILE_CTX_SIZE];
    input chunk = {.array = data};
    size_t len = (size_t)(*env)->GetArrayLength(env, data);
    output result = {.cap = seal ? len + KC_TAG_SIZE : len};
    crypto_call call = {{&chunk}, {&result}};
    kc_status status;
    jbyteArray bytes;

    (void)self;
    if ((*env)->GetArrayLength(env, context) != KC_FILE_CTX_SIZE) {
        throw_status(env, KC_ERR_INVALID_ARGUMENT);
        return NULL;
    }
    if (!prepare_call(env, &call)) {
        return NULL;
    }
    (*env)->GetByteArrayRegion(env, context, 0, sizeof(ctx), (jbyte *)ctx);
    status = seal ? kc_file_seal_chunk(ctx, sizeof(ctx), IN(chunk), last, OUT(result))
                  : kc_file_open_chunk(ctx, sizeof(ctx), IN(chunk), last, OUT(result));
    bytes = finish_one(env, &call, status);
    if (bytes != NULL) {
        (*env)->SetByteArrayRegion(env, context, 0, sizeof(ctx), (const jbyte *)ctx);
    }
    kc_wipe(ctx, sizeof(ctx));
    return bytes;
}
