#include <jni.h>
#include <dobby.h>
#include <sys/mman.h>
#include <unistd.h>
#include <android/log.h>
#include <cstdint>
#include <string>
#include <string_view>
#include "xdl/include/xdl.h"
#include "hidden_api.h"

import lsplant;

namespace {
void* art_handle = nullptr;
size_t page_size = 0;

void* InlineHook(void* target, void* replacement) {
    const auto address = reinterpret_cast<uintptr_t>(target);
    const auto start = address - address % page_size;
    // Cover the address and up to a full page of instructions without assuming 4 KiB.
    const size_t length = address == start ? page_size : 2 * page_size;
    if (mprotect(reinterpret_cast<void*>(start), length,
                 PROT_READ | PROT_WRITE | PROT_EXEC) != 0) {
        __android_log_print(ANDROID_LOG_ERROR, "LSPlantBridge", "mprotect failed for %p", target);
        return nullptr;
    }
    void* backup = nullptr;
    return DobbyHook(target, replacement, &backup) == RS_SUCCESS ? backup : nullptr;
}

bool InlineUnhook(void* target) { return DobbyDestroy(target) == RT_SUCCESS; }

void* Resolve(std::string_view name, bool prefix) {
    // Resolvers accept string_view, whereas xDL requires a null-terminated string.
    const std::string symbol(name);
    size_t size = 0;
    void* address = xdl_sym(art_handle, symbol.c_str(), &size);
    if (!address) {
        address = prefix ? xdl_dsym_prefix(art_handle, symbol.c_str(), &size)
                         : xdl_dsym(art_handle, symbol.c_str(), &size);
    }
    return address;
}

jobject Hook(JNIEnv* env, jclass, jobject target, jobject owner, jobject callback) {
    // LSPlant owns the returned global reference for the installed hook's lifetime.
    return lsplant::Hook(env, target, owner, callback);
}

jboolean Deoptimize(JNIEnv* env, jclass, jobject target) {
    return lsplant::Deoptimize(env, target) ? JNI_TRUE : JNI_FALSE;
}

jboolean DisableHiddenApi(JNIEnv* env, jclass) {
    return DisableHiddenApiRestrictions(env);
}
} // namespace

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void*) {
    JNIEnv* env = nullptr;
    if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) return JNI_ERR;
    const long configured_page_size = sysconf(_SC_PAGESIZE);
    if (configured_page_size <= 0) return JNI_ERR;
    page_size = static_cast<size_t>(configured_page_size);
    art_handle = xdl_open("libart.so", XDL_DEFAULT);
    if (!art_handle) return JNI_ERR;

    auto bridge = env->FindClass("io/github/atomosink/lsplant/bridge/NativeBridge");
    if (!bridge) {
        xdl_close(art_handle);
        art_handle = nullptr;
        return JNI_ERR;
    }
    const JNINativeMethod methods[] = {
        {const_cast<char*>("hook"),
         const_cast<char*>("(Ljava/lang/reflect/Member;Lio/github/atomosink/lsplant/bridge/HookRecord;Ljava/lang/reflect/Method;)Ljava/lang/reflect/Method;"),
         reinterpret_cast<void*>(Hook)},
        {const_cast<char*>("deoptimize"), const_cast<char*>("(Ljava/lang/reflect/Member;)Z"),
         reinterpret_cast<void*>(Deoptimize)},
        {const_cast<char*>("disableHiddenApiRestrictions"), const_cast<char*>("()Z"),
         reinterpret_cast<void*>(DisableHiddenApi)},
    };
    const jint registration = env->RegisterNatives(bridge, methods,
        static_cast<jint>(sizeof(methods) / sizeof(methods[0])));
    env->DeleteLocalRef(bridge);
    if (registration != JNI_OK) {
        xdl_close(art_handle);
        art_handle = nullptr;
        return JNI_ERR;
    }

    PrepareHiddenApi(env);
    if (env->ExceptionCheck()) {
        xdl_close(art_handle);
        art_handle = nullptr;
        return JNI_ERR;
    }

    // Value-initialize every optional field and retain LSPlant's default names.
    // Assign required callbacks separately to avoid missing-field diagnostics.
    lsplant::InitInfo info{};
    info.inline_hooker = InlineHook;
    info.inline_unhooker = InlineUnhook;
    info.art_symbol_resolver = [](std::string_view name) { return Resolve(name, false); };
    info.art_symbol_prefix_resolver = [](std::string_view name) { return Resolve(name, true); };
    if (!lsplant::Init(env, info)) {
        __android_log_print(ANDROID_LOG_ERROR, "LSPlantBridge", "LSPlant initialization failed");
        return JNI_ERR;
    }
    // Keep the resolver handle valid for the process lifetime. No native unload API.
    return JNI_VERSION_1_6;
}
