# Règles R8 de FluxerHooks (release et staging).

# JNA : le pont vers le cœur Rust (libfluxerhooks.so) passe par réflexion et par des méthodes natives.
-dontwarn java.awt.**
-keep class com.sun.jna.** { *; }
-keepclassmembers class * extends com.sun.jna.** { public *; }

# Bindings UniFFI générés : structures JNA, rappels (SecretStorage, écouteurs) et convertisseurs
# trouvés par réflexion.
-keep class uniffi.** { *; }
-keep interface uniffi.** { *; }

# Implémentations Kotlin des interfaces appelées depuis Rust (stockage sécurisé, écouteurs).
-keep class app.fluxerhooks.android.KeystoreSecrets { *; }
-keep class app.fluxerhooks.core.** { *; }

# Ancres de pile lisibles dans les rapports de plantage.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
