import java.util.Properties

// Compile-only stubs for @SystemApi classes that exist on-device but are
// stripped from the public android.jar. Never packaged into the APK — the
// real framework implementations are used at runtime.
plugins { id("java-library") }

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

/** Resolve the SDK the way Gradle does, so this builds on any machine. */
val androidJar: File = run {
    val sdkDir = System.getenv("ANDROID_HOME")
        ?: System.getenv("ANDROID_SDK_ROOT")
        ?: rootProject.file("local.properties")
            .takeIf { it.exists() }
            ?.let { f ->
                val props = Properties()
                f.inputStream().use { stream -> props.load(stream) }
                props.getProperty("sdk.dir")
            }
        ?: error("Set ANDROID_HOME, or sdk.dir in local.properties")

    val platforms = File(sdkDir, "platforms")
    // Any recent platform works; these stubs only touch long-stable APIs.
    val platform = platforms.listFiles()
        ?.filter { File(it, "android.jar").exists() }
        ?.maxByOrNull { it.name }
        ?: error("No SDK platform containing android.jar found in $platforms")
    File(platform, "android.jar")
}

dependencies {
    compileOnly(files(androidJar))
}
