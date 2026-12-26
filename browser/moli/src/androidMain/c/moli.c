#include <jni.h>
#include <limits.h>
#include "moli_headless.h"

#define API(name) Java_it_skrape_browser_moli_MoliJni_##name
_Static_assert(MOLI_HEADLESS_ABI_VERSION == 2, "Update the Moli bindings before changing the ABI");

JNIEXPORT jint JNICALL API(version)(JNIEnv *env, jobject self) {
    return moli_headless_abi_version();
}

JNIEXPORT jlong JNICALL API(create)(JNIEnv *env, jobject self) {
    return (jlong)moli_headless_create();
}

JNIEXPORT void JNICALL API(cancel)(JNIEnv *env, jobject self, jlong job) {
    moli_headless_cancel((MoliHeadless *)job);
}

JNIEXPORT void JNICALL API(destroy)(JNIEnv *env, jobject self, jlong job) {
    moli_headless_destroy((MoliHeadless *)job);
}

// Standard UTF-8 bytes from Kotlin, including a terminating NUL. JNI strings use modified UTF-8.
JNIEXPORT jint JNICALL API(render)(JNIEnv *env, jobject self, jlong job, jbyteArray url,
                                  jbyteArray css, jbyteArray root, jbyteArray script, jint timeout) {
    jbyteArray args[] = {url, css, root, script};
    jbyte *fields[4] = {0};
    int result = MOLI_HEADLESS_ENGINE_ERROR;
    for (int i = 0; i < 4; ++i) {
        if (!args[i]) continue;
        fields[i] = (*env)->GetByteArrayElements(env, args[i], NULL);
        if (!fields[i]) goto release;
    }
    MoliHeadlessRequest request = {
        .url = (const char *)fields[0],
        .wait_selector = (const char *)fields[1],
        .temporary_root = (const char *)fields[2],
        .javascript = (const char *)fields[3],
        .timeout_ms = (uint32_t)timeout
    };
    result = moli_headless_render((MoliHeadless *)job, &request, sizeof(request));
release:
    for (int i = 0; i < 4; ++i) {
        if (fields[i]) (*env)->ReleaseByteArrayElements(env, args[i], fields[i], JNI_ABORT);
    }
    return result;
}

static jbyteArray copy(JNIEnv *env, MoliHeadlessBytes value) {
    if (value.len > INT_MAX) {
        (*env)->ThrowNew(env, (*env)->FindClass(env, "java/lang/IllegalStateException"), "Moli buffer too large");
        return NULL;
    }
    jbyteArray bytes = (*env)->NewByteArray(env, (jsize)value.len);
    if (bytes && value.len) (*env)->SetByteArrayRegion(env, bytes, 0, (jsize)value.len, (const jbyte *)value.data);
    return bytes;
}

static int put(JNIEnv *env, jobjectArray out, jsize i, MoliHeadlessBytes value) {
    jbyteArray bytes = copy(env, value);
    if (!bytes || (*env)->ExceptionCheck(env)) return 0;
    (*env)->SetObjectArrayElement(env, out, i, bytes);
    (*env)->DeleteLocalRef(env, bytes);
    return !(*env)->ExceptionCheck(env);
}

// Copy every borrowed span before destroying the job. Keep duplicate header fields in order.
JNIEXPORT jobjectArray JNICALL API(response)(JNIEnv *env, jobject self, jlong job) {
    MoliHeadlessResponse r = moli_headless_response((MoliHeadless *)job);
    if (r.header_count > (INT_MAX - 4) / 2) return NULL;
    jclass bytes = (*env)->FindClass(env, "[B");
    if (!bytes) return NULL;
    jobjectArray out = (*env)->NewObjectArray(env, 4 + 2 * (jsize)r.header_count, bytes, NULL);
    uint8_t status[] = {(uint8_t)r.http_status, (uint8_t)(r.http_status >> 8)};
    if (!out || !put(env, out, 0, r.html) || !put(env, out, 1, r.final_url) || !put(env, out, 2, r.error)
        || !put(env, out, 3, (MoliHeadlessBytes){status, 2})) return NULL;
    for (jsize i = 0; i < (jsize)r.header_count; ++i) {
        MoliHeadlessHeader h = moli_headless_header((MoliHeadless *)job, i);
        if (!put(env, out, 4 + 2 * i, h.name) || !put(env, out, 5 + 2 * i, h.value)) return NULL;
    }
    return out;
}

JNIEXPORT jlong JNICALL API(openCdp)(JNIEnv *env, jobject self, jbyteArray dir) {
    jbyte *root = (*env)->GetByteArrayElements(env, dir, NULL);
    if (!root) return 0;
    MoliCdp *session = moli_cdp_create((const char *)root, NULL);
    (*env)->ReleaseByteArrayElements(env, dir, root, JNI_ABORT);
    return (jlong)session;
}

JNIEXPORT jint JNICALL API(send)(JNIEnv *env, jobject self, jlong session, jbyteArray data, jint timeout) {
    jbyte *bytes = (*env)->GetByteArrayElements(env, data, NULL);
    if (!bytes) return MOLI_HEADLESS_ENGINE_ERROR;
    int result = moli_cdp_send((MoliCdp *)session, (const uint8_t *)bytes,
                               (*env)->GetArrayLength(env, data), timeout);
    (*env)->ReleaseByteArrayElements(env, data, bytes, JNI_ABORT);
    return result;
}

JNIEXPORT jbyteArray JNICALL API(receive)(JNIEnv *env, jobject self, jlong session, jint timeout) {
    MoliHeadlessBytes value = {0};
    int code = moli_cdp_receive((MoliCdp *)session, &value, timeout);
    if (code == MOLI_HEADLESS_TIMEOUT) return NULL;
    if (code != MOLI_HEADLESS_OK) {
        (*env)->ThrowNew(env, (*env)->FindClass(env, "java/lang/IllegalStateException"), "CDP receive failed");
        return NULL;
    }
    return copy(env, value);
}

JNIEXPORT void JNICALL API(closeCdp)(JNIEnv *env, jobject self, jlong session) {
    moli_cdp_close((MoliCdp *)session);
}

JNIEXPORT jint JNICALL API(destroyCdp)(JNIEnv *env, jobject self, jlong session) {
    return moli_cdp_destroy((MoliCdp *)session);
}
