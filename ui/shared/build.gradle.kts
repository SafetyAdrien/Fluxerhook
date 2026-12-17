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

// Version de l'app : la plus récente du journal embarqué (core/data/changelog.json), seule source
// du numéro de version (comme DiscoAppHooks) ; source des mises à jour lue dans gradle.properties.
@Suppress("UNCHECKED_CAST")
val appVersion: String = run {
    val json = groovy.json.JsonSlurper().parse(cargoRoot.resolve("core/data/changelog.json")) as Map<String, Any>
    ((json["versions"] as List<Map<String, Any>>).first()["version"]) as String
}
// Où les nouvelles versions sont annoncées : « owner/repo » (releases GitHub) ou l'URL d'un manifeste.
// Vide : pas de vérification des mises à jour.
val updateSource: String = providers.gradleProperty("fluxerhooks.updateSource").orNull?.trim() ?: ""
// Dépôt GitHub (« owner/repo ») des liens des notes de version et du pied de page.
val githubRepo: String = updateSource.takeIf { Regex("^[\\w.-]+/[\\w.-]+$").matches(it) } ?: ""
// Commit de cette version (« (abc1234) » dans les notes de version).
val gitSha: String = providers.exec {
    commandLine("git", "rev-parse", "--short=7", "HEAD")
    workingDir = cargoRoot
    isIgnoreExitValue = true
}.standardOutput.asText.get().trim()

val generatedBuildInfo = layout.buildDirectory.dir("generated/buildinfo")
val generateBuildInfo = tasks.register("generateBuildInfo") {
    description = "Écrit BuildInfo.kt : version (journal), source des mises à jour, dépôt et commit."
    val out = generatedBuildInfo
    val values = mapOf("VERSION_NAME" to appVersion, "UPDATE_SOURCE" to updateSource, "GITHUB_REPO" to githubRepo, "GIT_SHA" to gitSha)
    inputs.properties(values)
    outputs.dir(out)
    doLast {
        val dir = out.get().asFile.resolve("app/fluxerhooks/ui").apply { mkdirs() }
        val fields = values.entries.joinToString("\n") { (k, v) -> "    const val $k: String = \"${v.replace("\\", "\\\\").replace("\"", "\\\"")}\"" }
        dir.resolve("BuildInfo.kt").writeText(
            "// Généré par ui/shared/build.gradle.kts (generateBuildInfo) : ne pas modifier.\n" +
                "package app.fluxerhooks.ui\n\n/** Informations de la version, fixées à la compilation. */\nobject BuildInfo {\n$fields\n}\n",
        )
    }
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
        commonMain.get().kotlin.srcDir(generateBuildInfo)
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

// Profilage des tests (-Pjfr=<fichier>) : enregistrement Java Flight Recorder.
providers.gradleProperty("jfr").orNull?.let { out ->
    tasks.withType<Test>().configureEach { jvmArgs("-XX:StartFlightRecording=filename=$out,settings=profile") }
}

// Audit des traductions en mode rapport (-Pi18nReport) : relève sans échouer.
providers.gradleProperty("i18nReport").orNull?.let {
    tasks.withType<Test>().configureEach { systemProperty("i18n.report", "1") }
}
