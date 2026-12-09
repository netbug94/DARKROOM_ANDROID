
import org.jetbrains.intellij.platform.gradle.IntelliJPlatformType

// The Android Studio plugin: a "Compare with branch…" action that runs the engine and shows the page in Studio.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.intellij.platform)
}

kotlin {
    jvmToolchain(21)
    // No bridge methods for Studio interfaces' default methods: they'd count as uses of deprecated and experimental
    // APIs (e.g. ToolWindowFactory.isApplicable) in the Plugin Verifier, though Darkroom never calls them.
    compilerOptions { jvmDefault.set(org.jetbrains.kotlin.gradle.dsl.JvmDefaultMode.NO_COMPATIBILITY) }
}

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

// Path of the Android Studio to build against (and run with runIde): -PandroidStudio=..., default the macOS one.
val androidStudio = providers.gradleProperty("androidStudio").orElse("/Applications/Android Studio.app")

// Older Android Studios the plugin is checked against: downloaded into Gradle's cache, never installed.
// ./gradlew :studio:runPanda -PopenProject=<dir> (and runQuail) opens one sandboxed; :studio:verifyPlugin checks all.
val olderStudios = mapOf("Panda" to "2025.3.1.7", "Quail" to "2026.1.4.7")

dependencies {
    implementation(project(":engine"))
    intellijPlatform {
        local(androidStudio)
        bundledPlugin("com.intellij.gradle")
        pluginVerifier()
    }
}

// Studio ships its own Kotlin runtime; plugins must use it, not bundle another.
configurations.named("runtimeClasspath") {
    exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib")
    exclude(group = "org.jetbrains", module = "annotations")
}

intellijPlatform {
    projectName = "DARKROOM_ANDROID"
    pluginConfiguration {
        id = "com.netbug94.darkroom.android"
        name = "Darkroom"
        version = project.version.toString()
        changeNotes = """
            <p><b>0.1.1</b></p>
            <ul>
              <li>Opens the report the way newer Android Studio versions expect (ready for Android Studio 2026.3).</li>
            </ul>
            <p><b>0.1.0</b>: first release.</p>
            <ul>
              <li>Darkroom side panel: pick the golden from local branches, remote branches and tags; your branch and
                  build variant; compare, cancel and open the report.</li>
              <li>Report with before, changes and now for every changed screen, a flicker toggle, and new, removed and
                  crashing screens listed on their own.</li>
              <li>Saved golden screenshots reused per commit; the Storage section shows and clears what Darkroom keeps, and uninstalling deletes it.</li>
              <li>Works with Android Gradle Plugin 8.4+ and 9.</li>
            </ul>
        """.trimIndent()
        ideaVersion {
            sinceBuild = "253" // Panda 2025.3: the oldest Studio Darkroom is verified and tried on
            untilBuild = provider { null }
        }
    }
    buildSearchableOptions = false
    instrumentCode = false
    pluginVerification {
        ides {
            local(file(androidStudio))
            olderStudios.values.forEach { create(IntelliJPlatformType.AndroidStudio, it) }
        }
    }
}

intellijPlatformTesting {
    runIde {
        olderStudios.forEach { (name, studioVersion) ->
            register("run$name") {
                type = IntelliJPlatformType.AndroidStudio
                version = studioVersion
                task { providers.gradleProperty("openProject").orNull?.let { args(it) } }
            }
        }
    }
}

// ./gradlew :studio:runIde -PopenProject=<dir>: a sandboxed Android Studio with the plugin, opening that project.
tasks.runIde {
    providers.gradleProperty("openProject").orNull?.let { args(it) }
}

// Apache 2.0: the plugin ships its license and notice (and the license of the Roborazzi code it adapts).
tasks.processResources {
    from(files("../LICENSE", "../NOTICE", "../runtime/LICENSE-roborazzi.txt")) {
        into("META-INF")
    }
}
