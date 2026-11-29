rootProject.name = "FluxerHooks"

pluginManagement {
    repositories {
        gradlePluginPortal()
        google()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

include(":ui:shared", ":ui:desktopApp", ":ui:androidApp")
