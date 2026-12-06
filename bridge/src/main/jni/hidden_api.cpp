#include "hidden_api.h"

#include <android/log.h>

namespace {
bool unnecessary = false;
jobject runtime = nullptr;
jobjectArray exemptions = nullptr;
jmethodID set_exemptions = nullptr;

// Only absence of the optional private interface is treated as unsupported.
// OOM and unexpected initialization failures remain pending for JNI_OnLoad.
bool ClearMissingInterface(JNIEnv* env, jclass missing_class, jclass missing_method) {
    if (!env->ExceptionCheck()) return false;
    jthrowable error = env->ExceptionOccurred();
    env->ExceptionClear();
    const bool missing = env->IsInstanceOf(error, missing_class) ||
                         env->IsInstanceOf(error, missing_method);
    if (!missing) env->Throw(error);
    env->DeleteLocalRef(error);
    if (missing) {
        __android_log_print(ANDROID_LOG_WARN, "LSPlantBridge",
                            "Optional hidden API exemption interface unavailable");
    }
    return missing;
}
} // namespace

void PrepareHiddenApi(JNIEnv* env) {
    jclass version = env->FindClass("android/os/Build$VERSION");
    if (!version) return;
    jfieldID sdk_field = env->GetStaticFieldID(version, "SDK_INT", "I");
    if (!sdk_field) { env->DeleteLocalRef(version); return; }
    const jint sdk = env->GetStaticIntField(version, sdk_field);
    env->DeleteLocalRef(version);
    if (env->ExceptionCheck()) return;
    if (sdk < 28) { unnecessary = true; return; }

    jclass missing_class = env->FindClass("java/lang/NoClassDefFoundError");
    if (!missing_class) return;
    jclass missing_method = env->FindClass("java/lang/NoSuchMethodError");
    if (!missing_method) { env->DeleteLocalRef(missing_class); return; }
    jclass vm_runtime = env->FindClass("dalvik/system/VMRuntime");
    if (!vm_runtime) {
        ClearMissingInterface(env, missing_class, missing_method);
    } else {
        jmethodID get_runtime = env->GetStaticMethodID(vm_runtime, "getRuntime", "()Ldalvik/system/VMRuntime;");
        if (!get_runtime) {
            ClearMissingInterface(env, missing_class, missing_method);
        } else {
            jmethodID setter = env->GetMethodID(vm_runtime, "setHiddenApiExemptions", "([Ljava/lang/String;)V");
            if (!setter) {
                ClearMissingInterface(env, missing_class, missing_method);
            } else {
                jobject local_runtime = env->CallStaticObjectMethod(vm_runtime, get_runtime);
                if (!env->ExceptionCheck() && local_runtime) {
                    runtime = env->NewGlobalRef(local_runtime);
                    env->DeleteLocalRef(local_runtime);
                    if (runtime) {
                        jclass strings = env->FindClass("java/lang/String");
                        if (strings) {
                            jstring prefix = env->NewStringUTF("L");
                            if (prefix) {
                                jobjectArray array = env->NewObjectArray(1, strings, prefix);
                                env->DeleteLocalRef(prefix);
                                if (array) {
                                    exemptions = static_cast<jobjectArray>(env->NewGlobalRef(array));
                                    env->DeleteLocalRef(array);
                                    if (exemptions) set_exemptions = setter;
                                }
                            }
                            env->DeleteLocalRef(strings);
                        }
                    }
                } else if (local_runtime) {
                    env->DeleteLocalRef(local_runtime);
                }
            }
        }
        env->DeleteLocalRef(vm_runtime);
    }
    env->DeleteLocalRef(missing_class);
    env->DeleteLocalRef(missing_method);
    if (!set_exemptions && runtime) {
        env->DeleteGlobalRef(runtime);
        runtime = nullptr;
    }
}

jboolean DisableHiddenApiRestrictions(JNIEnv* env) {
    if (unnecessary) return JNI_TRUE;
    if (!set_exemptions) return JNI_FALSE;
    // No success cache: other components may subsequently replace exemptions.
    env->CallVoidMethod(runtime, set_exemptions, exemptions);
    return env->ExceptionCheck() ? JNI_FALSE : JNI_TRUE;
}
