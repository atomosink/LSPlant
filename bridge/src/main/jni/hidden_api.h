#pragma once

#include <jni.h>

// Prepare while running JNI_OnLoad. This does not change enforcement policy.
void PrepareHiddenApi(JNIEnv* env);
// Returns false when preparation was unsupported. Invocation exceptions remain pending.
jboolean DisableHiddenApiRestrictions(JNIEnv* env);
