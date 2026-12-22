#include <jni.h>

extern "C" JNIEXPORT jint JNICALL
Java_dev_mauricio_mclauncher_nativebridge_NativeBridge_add(
        JNIEnv* /* env */,
        jobject /* receiver */,
        jint left,
        jint right) {
    return left + right;
}
