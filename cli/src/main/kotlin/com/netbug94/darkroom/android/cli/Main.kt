package com.netbug94.darkroom.android.cli

import com.netbug94.darkroom.android.core.Comparison
import com.netbug94.darkroom.android.core.DarkroomHome
import com.netbug94.darkroom.android.core.ScreenResult.Status
import com.netbug94.darkroom.android.engine.Engine
import java.io.File
import kotlin.system.exitProcess

private const val HELP = """
Darkroom - visual review for Android screens

Usage: darkroom compare <branch, tag or commit> [project-dir] [--variant <name>]
       darkroom variants [project-dir]
       darkroom clean [project-dir] [--all]

Screenshots every screen (Compose previews, XML layouts, Fragments) of the branch you're on, including uncommitted
changes, and of the branch you name (the golden), then shows what changed in a page.

Options:
  --variant   Build variant to use, e.g. envTest1Debug (default: debug, else the first *Debug variant).
              `darkroom variants` lists them.

Your project is never changed: the golden branch is checked out in a clone in ~/.darkroom and built there.
`darkroom clean` deletes what Darkroom keeps there for a project (--all: for every project).
Golden screenshots are reused until that branch gets new commits.
"""

fun main(args: Array<String>) {
    val options = Options.parse(args.toList())
    when (options.command) {
        "compare" -> exitProcess(compare(options))
        "variants" -> exitProcess(variants(options))
        "clean" -> exitProcess(clean(args.toList()))
        "help", "-h", "--help" -> println(HELP.trimIndent())
        else -> {
            System.err.println("Unknown command: ${options.command}\n")
            println(HELP.trimIndent())
            exitProcess(2)
        }
    }
}

private data class Options(val command: String, val golden: String?, val projectDir: File, val variant: String?) {
    companion object {
        fun parse(args: List<String>): Options {
            val variantAt = args.indexOf("--variant")
            val variant = if (variantAt >= 0) args.getOrNull(variantAt + 1) else null
            val positional = args.filterIndexed { i, _ -> variantAt < 0 || (i != variantAt && i != variantAt + 1) }
            return Options(
                command = positional.firstOrNull() ?: "help",
                golden = positional.getOrNull(1),
                projectDir = File(positional.getOrNull(2) ?: ".").absoluteFile.normalize(),
                variant = variant,
            )
        }
    }
}

/** `clean [dir]` deletes a project's files in ~/.darkroom; `clean --all` deletes all of it. */
private fun clean(args: List<String>): Int {
    val all = "--all" in args
    val dir = File(args.drop(1).firstOrNull { !it.startsWith("--") } ?: ".").absoluteFile.normalize()
    val target = if (all) DarkroomHome.root else DarkroomHome.project(dir)
    val freed = if (all) DarkroomHome.clearAll() else DarkroomHome.clearProject(dir)
    println("Freed ${DarkroomHome.formatSize(freed)} (${target.path}).")
    if (!all) println("Darkroom now uses ${DarkroomHome.formatSize(DarkroomHome.sizeOf(DarkroomHome.root))} in ${DarkroomHome.displayPath} for other projects.")
    return 0
}

/** Prints the build variants. `variants [dir]`: the directory is the first argument. */
private fun variants(options: Options): Int {
    val dir = options.golden?.let { File(it).absoluteFile.normalize() } ?: options.projectDir
    val variants = Engine(dir).buildVariants() ?: return fail("Gradle couldn't list the variants of ${dir.name}.")
    println("Without --variant, each module uses its own debug variant. To pick one:")
    variants.forEach { println("  $it") }
    return 0
}

/** Exit code: 0 everything matches, 1 screens differ, 2 Darkroom couldn't compare. */
private fun compare(options: Options): Int {
    val golden = options.golden ?: return fail("Name the golden branch, tag or commit: darkroom compare <branch>")
    println("Darkroom · ${options.projectDir.name}" + (options.variant?.let { " · $it" } ?: ""))
    val outcome = Engine(options.projectDir, variant = options.variant).compare(golden, Terminal())
    return when (outcome) {
        is Engine.Outcome.Compared -> {
            println()
            summary(outcome.comparison, outcome.golden.name)
            println("\n  Report: ${outcome.page.pretty()}")
            if (outcome.comparison.differences.isEmpty()) 0 else 1
        }
        is Engine.Outcome.Failed -> {
            println("\n  ✖ ${outcome.message}")
            outcome.details?.let { println("\n" + it.prependIndent("    ")) }
            outcome.log?.let { println("\n  Full log: ${it.pretty()}") }
            2
        }
        Engine.Outcome.Cancelled -> 2
    }
}

/** One status line that updates in place (phase, elapsed time, Gradle task), then a line per finished phase. */
private class Terminal : Engine.Listener {
    private var phase = ""
    private var phaseStart = System.currentTimeMillis()

    override fun phase(text: String) {
        phase = text
        phaseStart = System.currentTimeMillis()
        status(text)
    }

    override fun task(text: String) = status("$phase  ${(System.currentTimeMillis() - phaseStart) / 1000}s  $text")

    override fun done(text: String) {
        status("")
        println("  ✔ $text")
    }

    override fun note(text: String) {
        status("")
        println("  ! ${text.replace(System.getProperty("user.home"), "~")}")
    }

    private fun status(text: String) {
        print("\r\u001B[2K" + if (text.isEmpty()) "" else "  ⏳ ${text.take(100)}")
        System.out.flush()
    }
}

private fun summary(c: Comparison, golden: String) {
    val failed = c.with(Status.FAILED).size
    val compared = c.screens.size - failed
    if (c.differences.isEmpty()) {
        println("  ✔ All $compared screens match $golden")
    } else {
        println("  ● ${c.differences.size} of $compared screens differ from $golden:")
        listOf(Status.CHANGED to "changed", Status.BROKE to "crash now", Status.NEW to "new", Status.REMOVED to "removed")
            .forEach { (status, label) -> c.with(status).size.takeIf { it > 0 }?.let { println("      $it $label") } }
    }
    if (failed > 0) println("    ($failed couldn't render on either branch, listed in the report)")
}

private fun fail(message: String): Int {
    System.err.println(message)
    return 2
}

private fun File.pretty(): String = path.replaceFirst(System.getProperty("user.home"), "~")
