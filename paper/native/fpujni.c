/* fpujni.c: JNI bindings for the Java paper (class FpuJni).
   Build: gcc -O2 -fPIC -shared -I$JAVA_HOME/include -I$JAVA_HOME/include/linux -o libfpujni.so fpujni.c */
#include <jni.h>

JNIEXPORT jdouble JNICALL Java_FpuJni_sum(JNIEnv *env, jclass c, jdoubleArray arr) {
    jsize n = (*env)->GetArrayLength(env, arr);
    double *a = (*env)->GetPrimitiveArrayCritical(env, arr, 0);
    double s = 0.0;
    for (jsize i = 0; i < n; i++) s += a[i];
    (*env)->ReleasePrimitiveArrayCritical(env, arr, a, JNI_ABORT);
    return s;
}
JNIEXPORT jdouble JNICALL Java_FpuJni_sumLongDouble(JNIEnv *env, jclass c, jdoubleArray arr) {
    jsize n = (*env)->GetArrayLength(env, arr);
    double *a = (*env)->GetPrimitiveArrayCritical(env, arr, 0);
    long double s = 0.0L;                         /* compiled to x87 FADD by GCC */
    for (jsize i = 0; i < n; i++) s += a[i];
    (*env)->ReleasePrimitiveArrayCritical(env, arr, a, JNI_ABORT);
    return (double)s;
}
JNIEXPORT jdouble JNICALL Java_FpuJni_nop(JNIEnv *env, jclass c, jdouble x) { return x; }
JNIEXPORT jint JNICALL Java_FpuJni_getMxcsr(JNIEnv *env, jclass c) {
    unsigned v; __asm__ volatile("stmxcsr %0" : "=m"(v)); return (jint)v;     /* inline assembly */
}
JNIEXPORT void JNICALL Java_FpuJni_setMxcsr(JNIEnv *env, jclass c, jint v) {
    unsigned u = (unsigned)v; __asm__ volatile("ldmxcsr %0" : : "m"(u));
}
