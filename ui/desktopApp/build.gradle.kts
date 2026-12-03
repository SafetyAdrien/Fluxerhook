// FluxerHooks pour Linux.
import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose)
}

// Version : la plus récente du journal embarqué (core/data/changelog.json). « beta-0.1 » donne
// 0.1.0 pour l'app et 0.1.0~beta pour le paquet .deb (une préversion passe avant la version finale).
@Suppress("UNCHECKED_CAST")
val appVersion: String = run {
    val json = groovy.json.JsonSlurper().parse(rootDir.resolve("core/data/changelog.json")) as Map<String, Any>
    ((json["versions"] as List<Map<String, Any>>).first()["version"]) as String
}
val numericVersion: String = (Regex("\\d+").findAll(appVersion).map { it.value }.take(3).toList() + listOf("0", "0", "0")).take(3).joinToString(".")
val debVersion: String = appVersion.filter { it.isLetter() }.lowercase().removePrefix("v").let { if (it.isEmpty()) numericVersion else "$numericVersion~$it" }

dependencies {
    implementation(project(":ui:shared"))
    implementation(compose.desktop.currentOs)
    implementation(libs.coroutines.swing)
}

compose.desktop {
    application {
        mainClass = "app.fluxerhooks.desktop.MainKt"
        // classe des fenêtres = entrée du menu (Main.kt › setWindowClass), pour l'icône de la barre des tâches
        jvmArgs += listOf("--add-opens=java.desktop/sun.awt.X11=ALL-UNNAMED")
        nativeDistributions {
            targetFormats(TargetFormat.Deb, TargetFormat.AppImage)
            packageName = "fluxerhooks"
            packageVersion = numericVersion
            description = "Éditeur de messages webhook pour Fluxer"
            linux {
                debPackageVersion = debVersion
                iconFile.set(project.file("icons/fluxerhooks.png"))
                shortcut = true
                menuGroup = "Network"
            }
        }
    }
}
