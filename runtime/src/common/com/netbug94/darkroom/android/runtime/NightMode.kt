package com.netbug94.darkroom.android.runtime

import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement
import org.robolectric.RuntimeEnvironment

/**
 * Day or night for one test, as a Robolectric qualifier set before the activity starts. Not switched back after
 * the test: Robolectric sets up each test's configuration from scratch, and switching here would wait for the UI
 * thread to be idle, which never happens on a screen with an endless animation.
 */
internal class NightMode(private val night: Boolean) : TestRule {
    override fun apply(base: Statement, description: Description): Statement = object : Statement() {
        override fun evaluate() {
            RuntimeEnvironment.setQualifiers(if (night) "+night" else "+notnight")
            base.evaluate()
        }
    }
}
