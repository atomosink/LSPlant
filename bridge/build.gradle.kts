plugins {
    alias(libs.plugins.agp.lib)
}

val androidCompileSdkVersion: Int by rootProject.extra
val androidMinSdkVersion: Int by rootProject.extra
val androidBuildToolsVersion: String by rootProject.extra
val androidNdkVersion: String by rootProject.extra
val androidCmakeVersion: String by rootProject.extra

android {
    namespace = "io.github.atomosink.lsplant.bridge"
    compileSdk = androidCompileSdkVersion
    buildToolsVersion = androidBuildToolsVersion
    ndkVersion = androidNdkVersion
    buildFeatures {
        buildConfig = false
        androidResources = false
        prefab = true
    }
    defaultConfig {
        minSdk = androidMinSdkVersion
        consumerProguardFiles("consumer-rules.pro")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // The bundled Dobby backend does not provide riscv64.
        ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64") }
        externalNativeBuild {
            cmake { arguments += "-DANDROID_STL=c++_shared" }
        }
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/jni/CMakeLists.txt")
            version = androidCmakeVersion
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation(project(":lsplant"))
    implementation(libs.dobby)
    androidTestImplementation(libs.test.ext.junit)
    androidTestImplementation(libs.test.runner)
}
