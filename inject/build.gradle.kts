// Holds what gets injected into the target Android project: the Gradle init script and the runtime
// sources (../runtime/src), which are compiled inside the target's unit tests.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(21)
}

val runtimeSources = rootProject.layout.projectDirectory.dir("runtime/src")

// A list of the runtime source files, so the CLI knows what to write out (a jar can't list its folders).
val runtimeIndex by tasks.registering {
    val sources = runtimeSources.asFileTree.matching { include("**/*.kt") }
    val root = runtimeSources.asFile
    val out = layout.buildDirectory.dir("generated/runtime-index")
    inputs.files(sources)
    outputs.dir(out)
    doLast {
        val paths = sources.files.map { it.relativeTo(root).invariantSeparatorsPath }.sorted()
        out.get().file("darkroom/runtime.index").asFile.apply { parentFile.mkdirs() }.writeText(paths.joinToString("\n"))
    }
}

sourceSets.main {
    resources.srcDir(runtimeIndex)
}

tasks.processResources {
    from(runtimeSources) { into("darkroom/runtime") }
}
