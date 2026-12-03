// FluxerHooks pour Android. Le pont Rust est compilé par cargo-ndk pour chaque architecture.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val jniLibsDir = layout.projectDirectory.dir("src/main/jniLibs")

// Version : la plus récente du journal embarqué (core/data/changelog.json), comme DiscoAppHooks.
@Suppress("UNCHECKED_CAST")
val appVersion: String = run {
    val json = groovy.json.JsonSlurper().parse(rootDir.resolve("core/data/changelog.json")) as Map<String, Any>
    ((json["versions"] as List<Map<String, Any>>).first()["version"]) as String
}
// « beta-0.1 » → (0*10000 + 1*100 + 0) * 10 + étape, étape : alpha 0, beta 1, rc 2, finale 3
// (même formule que core/src/update.rs `version_code`) ; l'ancienne app s'arrêtait à 18.
val appVersionCode: Int = run {
    val n = Regex("\\d+").findAll(appVersion).map { it.value.toInt() }.take(3).toList() + listOf(0, 0, 0)
    val label = appVersion.filter { it.isLetter() }.lowercase().removePrefix("v")
    val stage = when {
        label.isEmpty() -> 3
        "alpha" in label -> 0
        "beta" in label || "bêta" in label -> 1
        "rc" in label || "pre" in label -> 2
        else -> 3
    }
    (n[0] * 10000 + n[1] * 100 + n[2]) * 10 + stage
}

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
        // Identifiant propre à la version Rust : elle s'installe à côté de l'ancienne app (app.fluxerhooks),
        // qui reste en place ; les données passent par une sauvegarde complète.
        applicationId = "app.fluxerhook"
        minSdk = 24
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersion
        // Seules les architectures pour lesquelles le cœur Rust est compilé (l'AAR de JNA en apporte d'autres).
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }

    buildFeatures {
        compose = true
    }

    // Clé dédiée à la version Rust (distincte de celle de l'ancienne app), fournie par
    // ~/.gradle/gradle.properties ou les secrets de la CI. Sans elle, l'APK release est signé en debug.
    val storeFile = providers.gradleProperty("FLUXERHOOKS_STORE_FILE").orNull
    // Clé de l'app FluxerHooks Dev : celle qui a signé l'app Dev déjà installée (clé de debug de ce
    // PC, copiée hors de ~/.android), pour que chaque version Dev la mette à jour sans la réinstaller.
    val devStoreFile = providers.gradleProperty("FLUXERHOOKS_DEV_STORE_FILE").orNull
    signingConfigs {
        if (storeFile != null) {
            create("release") {
                this.storeFile = rootProject.file(storeFile)
                storePassword = providers.gradleProperty("FLUXERHOOKS_STORE_PASSWORD").get()
                keyAlias = providers.gradleProperty("FLUXERHOOKS_KEY_ALIAS").get()
                keyPassword = providers.gradleProperty("FLUXERHOOKS_KEY_PASSWORD").get()
            }
        }
        if (devStoreFile != null) {
            create("dev") {
                this.storeFile = rootProject.file(devStoreFile)
                storePassword = providers.gradleProperty("FLUXERHOOKS_DEV_STORE_PASSWORD").get()
                keyAlias = providers.gradleProperty("FLUXERHOOKS_DEV_KEY_ALIAS").get()
                keyPassword = providers.gradleProperty("FLUXERHOOKS_DEV_KEY_PASSWORD").get()
            }
        }
    }
    val devSigning = signingConfigs.findByName("dev") ?: signingConfigs.getByName("debug")

    buildTypes {
        // FluxerHooks Dev (future Canary) : app à part, app.fluxerhooks.dev (voir androidComponents
        // plus bas), installée à côté de FluxerHooks et de l'ancienne app.
        debug {
            versionNameSuffix = "-dev"
            manifestPlaceholders["appLabel"] = "FluxerHooks Dev"
            signingConfig = devSigning
        }
        release {
            manifestPlaceholders["appLabel"] = "@string/app_name"
            // R8 : code compacté et optimisé (Compose est nettement plus fluide qu'en debug).
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
        // FluxerHooks Dev publiée (FluxerHooks-Dev-<version>.apk de chaque release) : réglages de la
        // release (R8, non débogable), identifiant et clé de l'app Dev, qu'elle met à jour.
        create("staging") {
            initWith(getByName("release"))
            versionNameSuffix = "-dev"
            manifestPlaceholders["appLabel"] = "FluxerHooks Dev"
            signingConfig = devSigning
            matchingFallbacks += listOf("release")
        }
    }
}

// Identifiant de l'app Dev : celui de l'app Dev déjà installée (ancien préfixe, avec un « s »). Il ne
// doit plus changer, sinon Android en fait une autre app ; pour « Canary », ne changer que le nom.
androidComponents {
    onVariants(selector().withBuildType("debug")) { it.applicationId.set("app.fluxerhooks.dev") }
    onVariants(selector().withBuildType("staging")) { it.applicationId.set("app.fluxerhooks.dev") }
}

tasks.named("preBuild") { dependsOn(buildRustAndroid) }

dependencies {
    implementation(project(":ui:shared"))
    implementation(libs.activity.compose)
    implementation(libs.work.runtime)
    // FileProvider : l'APK de mise à jour est confié à l'installateur du système.
    implementation(libs.androidx.core)
    implementation("net.java.dev.jna:jna:${libs.versions.jna.get()}@aar")
}
