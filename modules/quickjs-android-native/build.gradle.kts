plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.script.quickjs.nativebridge"
    compileSdk = 36

    defaultConfig {
        minSdk = 24
        ndk {
            // arm64-v8a + armeabi-v7a 覆盖真机, 额外保留 x86_64 让通用包 all.apk 在 x86_64 模拟器也能跑 JS 书源
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
        externalNativeBuild {
            cmake {
                arguments += "-DANDROID_STL=c++_static"
                cppFlags += listOf("-std=c++17", "-fvisibility=hidden")
                cFlags += "-fvisibility=hidden"
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    lint {
        checkDependencies = true
        // x86_64 ABI 是刻意决策: 与 :app splits 对齐, 只编 arm64-v8a + armeabi-v7a
        disable += "ChromeOsAbiSupport"
    }
}
