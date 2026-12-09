package com.netbug94.darkroom.android.runtime

import java.lang.reflect.Field

/**
 * Preview sample data is often random (`Random.nextInt(2, 100)` for a badge count), which would change the
 * screenshot on every run. Before each screen the shared random generators are put back to the same seed, so a
 * screen gets the same "random" values every run, whatever ran before it:
 * - Kotlin's `Random` (Random.Default, `List.random()`, `Random.nextInt`): replaced once by Darkroom's own
 *   generator, which is reset afterwards. (Replacing it again each time wouldn't work: once the JVM has optimized
 *   the code reading it, it keeps the generator it first saw.)
 * - Java's `Math.random()`: its generator is reseeded.
 * `java.util.Random()` created by the app (seeded from the clock) and UUIDs stay random.
 *
 * Both live in `static final` fields, which only `sun.misc.Unsafe` can reach. If that ever stops working, the
 * screens just stay as random as the app made them.
 */
internal object FixedRandom {
    private const val SEED = 20250115L

    private class Resettable : kotlin.random.Random() {
        @Volatile var generator: kotlin.random.Random = kotlin.random.Random(SEED)
        override fun nextBits(bitCount: Int) = generator.nextBits(bitCount)
    }

    fun install() {
        runCatching {
            val field = kotlin.random.Random::class.java.getDeclaredField("defaultRandom")
            when (val current = get(field)) {
                is Resettable -> current.generator = kotlin.random.Random(SEED)
                else -> put(field, Resettable())
            }
        }
        runCatching {
            val field = Class.forName("java.lang.Math\$RandomNumberGeneratorHolder").getDeclaredField("randomNumberGenerator")
            (get(field) as java.util.Random).setSeed(SEED)
        }
    }

    private val unsafeClass by lazy { Class.forName("sun.misc.Unsafe") }
    private val unsafe by lazy { unsafeClass.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null) }

    private fun base(field: Field) = unsafeClass.getMethod("staticFieldBase", Field::class.java).invoke(unsafe, field)
    private fun offset(field: Field) = unsafeClass.getMethod("staticFieldOffset", Field::class.java).invoke(unsafe, field) as Long

    private fun get(field: Field): Any? =
        unsafeClass.getMethod("getObject", Any::class.java, Long::class.javaPrimitiveType).invoke(unsafe, base(field), offset(field))

    private fun put(field: Field, value: Any) {
        unsafeClass.getMethod("putObject", Any::class.java, Long::class.javaPrimitiveType, Any::class.java)
            .invoke(unsafe, base(field), offset(field), value)
    }
}
