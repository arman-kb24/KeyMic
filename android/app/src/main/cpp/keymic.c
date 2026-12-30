/* The thin bridge between Kotlin and Telegram's TinyASR. All calls come from one thread (Ear's), pinned to the big cores. */
#define _GNU_SOURCE
#include <jni.h>
#include <sched.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include "tinyasr.h"
#include "tinylid.h"

#define FN(name) Java_app_keymic_Asr_##name

static char err[512];

/* With a clock the engine keeps its re-decodes to a third of real time, whatever the phone; without one it falls behind the voice. */
static double now(void) { struct timespec t; clock_gettime(CLOCK_MONOTONIC, &t); return t.tv_sec + t.tv_nsec * 1e-9; }

/* From tinyasr.h: pin the calling thread to the fastest cluster; the library's own threads inherit it. */
static int pin_to_big_cores(void) {
    int cap[CPU_SETSIZE], n = 0, max = 0, big = 0;
    for (; n < CPU_SETSIZE; n++) {
        char path[64];
        snprintf(path, sizeof path, "/sys/devices/system/cpu/cpu%d/cpu_capacity", n);
        FILE *f = fopen(path, "r");
        if (f == NULL) break;
        if (fscanf(f, "%d", &cap[n]) != 1) cap[n] = 0;
        fclose(f);
        if (cap[n] > max) max = cap[n];
    }
    cpu_set_t set;
    CPU_ZERO(&set);
    for (int i = 0; i < n; i++) if (max > 0 && cap[i] * 10 >= max * 9) { CPU_SET(i, &set); big++; }
    if (big > 0) sched_setaffinity(0, sizeof set, &set);
    return big;
}

/* UTF-8 bytes, not NewStringUTF: JNI's own string form is not plain UTF-8. */
static jbyteArray bytes(JNIEnv *e, const char *s) {
    if (s == NULL) return NULL;
    jsize n = (jsize) strlen(s);
    jbyteArray a = (*e)->NewByteArray(e, n);
    if (a != NULL) (*e)->SetByteArrayRegion(e, a, 0, n, (const jbyte *) s);
    return a;
}

JNIEXPORT jlong JNICALL FN(load)(JNIEnv *e, jobject o, jstring asr, jstring vad) {
    const char *a = (*e)->GetStringUTFChars(e, asr, NULL), *v = (*e)->GetStringUTFChars(e, vad, NULL);
    err[0] = 0;
    tinyasr_models *m = tinyasr_load_file(a, v, err, sizeof err);
    (*e)->ReleaseStringUTFChars(e, asr, a);
    (*e)->ReleaseStringUTFChars(e, vad, v);
    if (m != NULL) { int big = pin_to_big_cores(); tinyasr_set_threads(m, big > 1 ? 2 : 1); }
    return (jlong) (intptr_t) m;
}

JNIEXPORT jbyteArray JNICALL FN(lastError)(JNIEnv *e, jobject o) { return bytes(e, err); }

JNIEXPORT jlong JNICALL FN(open)(JNIEnv *e, jobject o, jlong m, jstring lang) {
    const char *l = (*e)->GetStringUTFChars(e, lang, NULL);
    err[0] = 0;
    tinyasr_session *s = tinyasr_session_new((tinyasr_models *) (intptr_t) m, l, now, 0, 0, err, sizeof err);
    (*e)->ReleaseStringUTFChars(e, lang, l);
    return (jlong) (intptr_t) s;
}

JNIEXPORT jbyteArray JNICALL FN(push)(JNIEnv *e, jobject o, jlong s, jfloatArray pcm, jint n) {
    jfloat *p = (*e)->GetFloatArrayElements(e, pcm, NULL);
    const char *json = tinyasr_session_push((tinyasr_session *) (intptr_t) s, p, (size_t) n);
    jbyteArray r = bytes(e, json);
    (*e)->ReleaseFloatArrayElements(e, pcm, p, JNI_ABORT);
    return r;
}

JNIEXPORT jbyteArray JNICALL FN(finish)(JNIEnv *e, jobject o, jlong s) {
    return bytes(e, tinyasr_session_finish((tinyasr_session *) (intptr_t) s));
}

JNIEXPORT void JNICALL FN(close)(JNIEnv *e, jobject o, jlong s) { tinyasr_session_free((tinyasr_session *) (intptr_t) s); }
JNIEXPORT void JNICALL FN(unload)(JNIEnv *e, jobject o, jlong m) { tinyasr_free((tinyasr_models *) (intptr_t) m); }

/* One stretch of sound heard as a whole: a JSON array of the engine's own arrays of timed words. */
JNIEXPORT jbyteArray JNICALL FN(hear)(JNIEnv *e, jobject o, jlong m, jstring lang, jfloat lean, jfloatArray pcm, jint n) {
    const char *l = (*e)->GetStringUTFChars(e, lang, NULL);
    char why[256] = ""; tinyasr_file *f = tinyasr_file_new((tinyasr_models *) (intptr_t) m, l, 0, why, sizeof why);
    (*e)->ReleaseStringUTFChars(e, lang, l);
    if (f == NULL) return NULL;
    tinyasr_set_lean((tinyasr_models *) (intptr_t) m, lean);
    jfloat *p = (*e)->GetFloatArrayElements(e, pcm, NULL);
    tinyasr_file_push(f, p, (size_t) n);
    (*e)->ReleaseFloatArrayElements(e, pcm, p, JNI_ABORT);
    tinyasr_file_finish(f);
    size_t len = 1, cap = 4096; char *out = malloc(cap); const char *j; out[0] = '[';
    while ((j = tinyasr_file_next(f)) != NULL) {
        size_t k = strlen(j);
        if (len + k + 3 > cap) { cap = (len + k + 3) * 2; out = realloc(out, cap); }
        if (len > 1) out[len++] = ',';
        memcpy(out + len, j, k); len += k;
    }
    out[len++] = ']'; out[len] = 0;
    tinyasr_file_free(f); tinyasr_set_lean((tinyasr_models *) (intptr_t) m, 0);
    jbyteArray r = bytes(e, out); free(out);
    return r;
}

/* How sure one language is of a stretch of sound: «log-probability tokens». */
JNIEXPORT jbyteArray JNICALL FN(sure)(JNIEnv *e, jobject o, jlong m, jstring lang, jfloatArray pcm, jint n) {
    const char *l = (*e)->GetStringUTFChars(e, lang, NULL); jfloat *p = (*e)->GetFloatArrayElements(e, pcm, NULL); uint32_t t = 0;
    float s = tinyasr_sure((tinyasr_models *) (intptr_t) m, l, p, (size_t) n, &t);
    (*e)->ReleaseFloatArrayElements(e, pcm, p, JNI_ABORT); (*e)->ReleaseStringUTFChars(e, lang, l);
    char out[48]; snprintf(out, sizeof out, "%d %u", (int) (s * 100), t);
    return bytes(e, out);
}

static uint8_t *slurp(const char *path, size_t *n) {
    FILE *f = fopen(path, "rb");
    if (f == NULL) return NULL;
    fseek(f, 0, SEEK_END); long len = ftell(f); rewind(f);
    uint8_t *b = len > 0 ? malloc((size_t) len) : NULL;
    if (b != NULL && fread(b, 1, (size_t) len, f) != (size_t) len) { free(b); b = NULL; }
    fclose(f); *n = len > 0 ? (size_t) len : 0;
    return b;
}

JNIEXPORT jlong JNICALL FN(lidLoad)(JNIEnv *e, jobject o, jstring lid, jstring vad) {
    const char *l = (*e)->GetStringUTFChars(e, lid, NULL), *v = (*e)->GetStringUTFChars(e, vad, NULL);
    size_t nl = 0, nv = 0; uint8_t *bl = slurp(l, &nl), *bv = slurp(v, &nv);
    (*e)->ReleaseStringUTFChars(e, lid, l);
    (*e)->ReleaseStringUTFChars(e, vad, v);
    TinylidModel *m = bl != NULL && bv != NULL ? tinylid_load(bl, nl) : NULL;
    if (m != NULL) tinylid_set_vad(m, bv, nv);
    free(bl); free(bv);
    return (jlong) (intptr_t) m;
}

JNIEXPORT jbyteArray JNICALL FN(lidDetect)(JNIEnv *e, jobject o, jlong lid, jfloatArray pcm, jint n, jstring among, jfloat least) {
    TinylidModel *m = (TinylidModel *) (intptr_t) lid; char code[32] = ""; float p = 0;
    if (m == NULL || n <= 0) return NULL;
    jfloat *x = (*e)->GetFloatArrayElements(e, pcm, NULL); float *speech = malloc((size_t) n * sizeof(float));
    int64_t k = speech != NULL ? tinylid_speech(m, x, (size_t) n, speech) : 0; int32_t ok = 0;
    if (k >= (int64_t) (least * 16000)) {
        const char *a = (*e)->GetStringUTFChars(e, among, NULL);
        ok = tinylid_detect(m, x, (size_t) n, a, code, sizeof code, &p);
        (*e)->ReleaseStringUTFChars(e, among, a);
    }
    free(speech); (*e)->ReleaseFloatArrayElements(e, pcm, x, JNI_ABORT);
    char said[64]; snprintf(said, sizeof said, "%s %d", code, (int) (p * 100));
    return ok == 1 ? bytes(e, said) : NULL;
}
