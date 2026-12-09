package com.netbug94.darkroom.android.runtime

import java.lang.reflect.Constructor
import java.lang.reflect.Modifier

/**
 * Builds a placeholder object for a required Fragment argument (usually a Kotlin data class): its constructor is
 * called with "empty" values: "" for text, 0, false, empty lists and maps, the first enum value, and the same
 * recursively for nested classes. The screen then shows its empty state instead of crashing on a missing argument.
 * For an interface or abstract class (a sealed interface, say) one of the module's own implementations is built.
 * Returns null when the type can't be built (no implementation found, nesting too deep).
 */
internal object Placeholders {
    private const val MAX_DEPTH = 5
    private const val FIXED_MILLIS = 1_736_937_000_000L // 2025-01-15 10:30 UTC

    fun create(type: Class<*>, depth: Int = 0): Any? {
        simple(type)?.let { return it }
        if (depth > MAX_DEPTH || type.isPrimitive) return null
        if (type.isEnum) return type.enumConstants?.firstOrNull()
        if (type.isArray) return java.lang.reflect.Array.newInstance(type.componentType, 0)
        if (type.isInterface || Modifier.isAbstract(type.modifiers)) {
            return ModuleClasses.implementationsOf(type).firstNotNullOfOrNull { create(it, depth + 1) }
        }
        // Kotlin objects
        runCatching { type.getField("INSTANCE").get(null) }.getOrNull()?.let { return it }

        val constructors = type.declaredConstructors
            .filter { c -> c.parameterTypes.none { it.name == "kotlin.jvm.internal.DefaultConstructorMarker" } }
            .sortedBy { it.parameterCount }
        for (constructor in constructors) {
            val args = constructor.parameterTypes.map { create(it, depth + 1) }
            runCatching { build(constructor, args) }.getOrNull()?.let { return it }
        }
        return null
    }

    private fun build(constructor: Constructor<*>, args: List<Any?>): Any? {
        constructor.isAccessible = true
        return constructor.newInstance(*args.toTypedArray())
    }

    private fun simple(type: Class<*>): Any? = when (type) {
        String::class.java, CharSequence::class.java -> ""
        Int::class.javaPrimitiveType, Int::class.javaObjectType -> 0
        Long::class.javaPrimitiveType, Long::class.javaObjectType -> 0L
        Float::class.javaPrimitiveType, Float::class.javaObjectType -> 0f
        Double::class.javaPrimitiveType, Double::class.javaObjectType -> 0.0
        Boolean::class.javaPrimitiveType, Boolean::class.javaObjectType -> false
        Short::class.javaPrimitiveType, Short::class.javaObjectType -> 0.toShort()
        Byte::class.javaPrimitiveType, Byte::class.javaObjectType -> 0.toByte()
        Char::class.javaPrimitiveType, Char::class.javaObjectType -> ' '
        // Dates: a fixed moment, never "now" (a screen showing the current time would differ on every run)
        java.util.Date::class.java -> java.util.Date(FIXED_MILLIS)
        java.util.Calendar::class.java -> java.util.Calendar.getInstance().apply { timeInMillis = FIXED_MILLIS }
        java.time.Instant::class.java -> java.time.Instant.ofEpochMilli(FIXED_MILLIS)
        java.time.LocalDate::class.java -> java.time.LocalDate.of(2025, 1, 15)
        java.time.LocalDateTime::class.java -> java.time.LocalDateTime.of(2025, 1, 15, 10, 30)
        java.time.LocalTime::class.java -> java.time.LocalTime.of(10, 30)
        java.time.ZonedDateTime::class.java -> java.time.ZonedDateTime.of(2025, 1, 15, 10, 30, 0, 0, java.time.ZoneOffset.UTC)
        java.time.OffsetDateTime::class.java -> java.time.OffsetDateTime.of(2025, 1, 15, 10, 30, 0, 0, java.time.ZoneOffset.UTC)
        java.time.Duration::class.java -> java.time.Duration.ZERO
        List::class.java, Collection::class.java, Iterable::class.java, java.util.ArrayList::class.java -> ArrayList<Any>()
        Set::class.java, java.util.HashSet::class.java -> HashSet<Any>()
        Map::class.java, java.util.HashMap::class.java -> HashMap<Any, Any>()
        else -> null
    }
}
