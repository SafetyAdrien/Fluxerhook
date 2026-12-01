// Interface commune (Compose Multiplatform) et accès au cœur Rust.
// Les tâches ci-dessous compilent le pont Rust, génèrent ses bindings Kotlin (UniFFI)
// et embarquent la bibliothèque native dans les ressources (chargée par JNA).
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose)
    alias(libs.plugins.android.kmp.library)
}

val cargoRoot = rootDir
val generatedBindings = layout.buildDirectory.dir("generated/uniffi")
val generatedNative = layout.buildDirectory.dir("generated/native")

val buildRustDesktop = tasks.register<Exec>("buildRustDesktop") {
    description = "Compile le pont Rust pour Linux (release)."
    workingDir = cargoRoot
    commandLine("cargo", "build", "-p", "fluxerhooks-ffi", "--release")
}

val generateBindings = tasks.register<Exec>("generateBindings") {
    description = "Génère les bindings Kotlin du pont (UniFFI)."
    dependsOn(buildRustDesktop)
    workingDir = cargoRoot
    val out = generatedBindings.get().asFile
    // Entrée déclarée : les bindings sont régénérés dès que la bibliothèque Rust change.
    inputs.file(cargoRoot.resolve("target/release/libfluxerhooks.so"))
    outputs.dir(out)
    commandLine(
        "cargo", "run", "-q", "-p", "uniffi-bindgen", "--", "generate",
        "--library", "target/release/libfluxerhooks.so", "--language", "kotlin", "--no-format", "--out-dir", out.path,
    )
}

val copyNativeDesktop = tasks.register<Copy>("copyNativeDesktop") {
    description = "Embarque libfluxerhooks.so (linux-x86-64) dans les ressources JVM."
    dependsOn(buildRustDesktop)
    from(cargoRoot.resolve("target/release/libfluxerhooks.so")) { into("linux-x86-64") }
    into(generatedNative)
}

kotlin {
    jvm()
    android {
        namespace = "app.fluxerhooks.shared"
        compileSdk = 37
        minSdk = 24
        // Ressources Compose (police Radio Canada Big, avatars par défaut de Fluxer) dans l'APK :
        // désactivées par défaut pour une bibliothèque KMP Android.
        androidResources { enable = true }
    }

    sourceSets {
        // Code JVM commun au bureau et à Android : bindings UniFFI (JNA) et accès au cœur.
        val jvmShared = create("jvmShared") {
            dependsOn(commonMain.get())
            kotlin.srcDir(generateBindings)
            dependencies {
                compileOnly(libs.jna)
            }
        }
        getByName("androidMain") {
            dependsOn(jvmShared)
            dependencies {
                // JNA pour Android : l'AAR contient libjnidispatch pour chaque architecture.
                implementation("net.java.dev.jna:jna:${libs.versions.jna.get()}@aar")
                // Sélecteur de fichiers du système (pièces jointes).
                implementation(libs.activity.compose)
            }
        }
        commonMain.dependencies {
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.material3)
            implementation(libs.compose.resources)
            // Icônes Phosphor : celles de la vraie interface de Fluxer.
            implementation(libs.phosphor.icons)
            // Images distantes (avatars, émojis du serveur, images d'embed).
            implementation(libs.coil.compose)
            implementation(libs.coil.okhttp)
            implementation(libs.coil.svg)
            implementation(libs.coroutines.core)
            implementation(libs.serialization.json)
        }
        getByName("jvmMain") {
            dependsOn(jvmShared)
            resources.srcDir(copyNativeDesktop)
            dependencies {
                implementation(libs.jna)
            }
        }
        getByName("jvmTest").dependencies {
            implementation(libs.kotlin.test)
            // Rendu hors écran de l'interface (vérification visuelle des écrans portés).
            implementation(compose.desktop.currentOs)
            // Tests d'interface (clics, focus) : runComposeUiTest.
            @OptIn(org.jetbrains.compose.ExperimentalComposeLibrary::class)
            implementation(compose.uiTest)
        }
    }
}

compose.resources {
    packageOfResClass = "app.fluxerhooks.ui.res"
    publicResClass = false
}
