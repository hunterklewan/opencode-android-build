import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// The release version lives in version.properties so the build, the packaging script and the APK
// verifier cannot drift apart. Missing values fail the build instead of silently shipping 0.
val versionProps = Properties().apply {
    val file = rootProject.file("version.properties")
    check(file.isFile) { "Missing ${file.path}; it holds versionCode and versionName." }
    file.inputStream().use { load(it) }
}
val releaseVersionCode = versionProps.getProperty("versionCode")?.trim()?.toIntOrNull()
    ?: error("version.properties needs an integer versionCode")
val releaseVersionName = versionProps.getProperty("versionName")?.trim()
    ?.takeIf { it.isNotEmpty() }
    ?: error("version.properties needs a versionName")

android {
    namespace = "ai.opencode.infinite"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.oc.inf"
        minSdk = 26
        targetSdk = 28 // Execute installed tools inside the private prefix.
        versionCode = releaseVersionCode
        versionName = releaseVersionName
        ndk {
            // `-Parm64Only` packages the phone build alone; the default keeps the emulator ABIs too.
            abiFilters += if (project.hasProperty("arm64Only")) {
                listOf("arm64-v8a")
            } else {
                listOf("arm64-v8a", "x86_64")
            }
        }
    }

    // The server is a Bun-compiled ELF executable shipped as libopencode.so. Android only
    // executes files from the native library directory when the app targets API 29+, so the
    // libraries are extracted at install time and launched from there.
    packaging {
        jniLibs {
            useLegacyPackaging = true
            keepDebugSymbols += "**/*.so"
        }
    }

    // Sideload-only shell build. Play distribution requires a newer target.
    lint {
        disable += "ExpiredTargetSdkVersion"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "tools-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    sourceSets["main"].jniLibs.srcDirs("src/main/jniLibs")
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.compose.ui:ui:1.6.7")
    implementation("androidx.compose.ui:ui-graphics:1.6.7")
    implementation("androidx.compose.foundation:foundation:1.6.7")
    implementation("androidx.compose.material3:material3:1.2.1")
    implementation("androidx.compose.material:material-icons-extended:1.6.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.2")
    implementation("androidx.webkit:webkit:1.11.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    testImplementation("junit:junit:4.13.2")
}
