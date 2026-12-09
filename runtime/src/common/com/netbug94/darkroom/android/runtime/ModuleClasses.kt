package com.netbug94.darkroom.android.runtime

import java.io.File

/** The classes this module compiled itself (`-Ddarkroom.classDirs`), not its libraries'. */
internal object ModuleClasses {
    val names: List<String> by lazy {
        System.getProperty("darkroom.classDirs").orEmpty().split(File.pathSeparator)
            .filter { it.isNotBlank() }.map(::File).filter { it.isDirectory }
            .flatMap { dir ->
                dir.walkTopDown().filter { it.isFile && it.name.endsWith(".class") && '$' !in it.name }
                    .map { it.relativeTo(dir).invariantSeparatorsPath.removeSuffix(".class").replace('/', '.') }
                    .toList()
            }.distinct().sorted()
    }

    private val loaded: List<Class<*>> by lazy { names.mapNotNull(::load) }

    /** Loaded without running static initializers; null when the class can't be loaded. */
    fun load(name: String): Class<*>? = runCatching { Class.forName(name, false, ModuleClasses::class.java.classLoader) }.getOrNull()

    /**
     * The module's concrete classes that implement or extend [type], for when a value of an interface or abstract
     * type is needed (a sealed interface used as a Fragment argument). Includes nested classes (sealed subclasses
     * usually are), simplest name first.
     */
    fun implementationsOf(type: Class<*>): List<Class<*>> {
        val sealed = runCatching { type.permittedSubclasses?.toList() }.getOrNull().orEmpty()
        val nested = type.declaredClasses.toList()
        val found = (sealed + nested + loaded).distinct().filter {
            it != type && type.isAssignableFrom(it) && !it.isInterface && !java.lang.reflect.Modifier.isAbstract(it.modifiers)
        }
        return found.sortedBy { it.name.length }
    }
}
