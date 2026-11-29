// FluxerHooks pour Android. Le pont Rust est compilé par cargo-ndk pour chaque architecture.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val jniLibsDir = layout.projectDirectory.dir("src/main/jniLibs")

val buildRustAndroid = tasks.register<Exec>("buildRustAndroid") {
    description = "Compile libfluxerhooks.so pour arm64-v8a, armeabi-v7a et x86_64 (cargo-ndk)."
    workingDir = rootDir
    val ndk = System.getenv("ANDROID_NDK_HOME")
        ?: file("${System.getProperty("user.home")}/Android/Sdk/ndk").listFiles()?.maxByOrNull { it.name }?.path
    if (ndk != null) environment("ANDROID_NDK_HOME", ndk)
    commandLine(
        "cargo", "ndk", "-t", "arm64-v8a", "-t", "armeabi-v7a", "-t", "x86_64",
        "-P", "24", "-o", jniLibsDir.asFile.path, "build", "-p", "fluxerhooks-ffi", "--release",
    )
}

android {
    namespace = "app.fluxerhooks"
    compileSdk = 37

    defaultConfig {
        applicationId = "app.fluxerhooks"
        minSdk = 24
        targetSdk = 36
        versionCode = 100
        versionName = "1.0.0"
        // Seules les architectures pour lesquelles le cœur Rust est compilé (l'AAR de JNA en apporte d'autres).
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }

    buildFeatures {
        compose = true
    }

    // Même clé que l'ancienne app : la nouvelle la remplace comme une mise à jour et reprend ses
    // données (voir importLegacyData). Fournie par gradle.properties ou les secrets de la CI.
    val storeFile = providers.gradleProperty("FLUXERHOOKS_STORE_FILE").orNull
    signingConfigs {
        if (storeFile != null) {
            create("release") {
                this.storeFile = rootProject.file(storeFile)
                storePassword = providers.gradleProperty("FLUXERHOOKS_STORE_PASSWORD").get()
                keyAlias = providers.gradleProperty("FLUXERHOOKS_KEY_ALIAS").get()
                keyPassword = providers.gradleProperty("FLUXERHOOKS_KEY_PASSWORD").get()
            }
        }
    }

    buildTypes {
        // Version d'essai : identifiant à part, installée à côté de l'ancienne app sans la toucher.
        debug {
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
            manifestPlaceholders["appLabel"] = "FluxerHooks Dev"
        }
        release {
            manifestPlaceholders["appLabel"] = "@string/app_name"
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
}

tasks.named("preBuild") { dependsOn(buildRustAndroid) }

dependencies {
    implementation(project(":ui:shared"))
    implementation(libs.activity.compose)
    implementation(libs.work.runtime)
    implementation("net.java.dev.jna:jna:${libs.versions.jna.get()}@aar")
}
