package com.netbug94.darkroom.android.engine

import com.netbug94.darkroom.android.core.Captures
import com.netbug94.darkroom.android.core.Comparison
import com.netbug94.darkroom.android.core.DarkroomHome
import com.netbug94.darkroom.android.core.HtmlReport
import com.netbug94.darkroom.android.inject.InitScript
import java.io.File

/**
 * A compare, as the CLI and the Android Studio plugin run it: screenshots this branch (with uncommitted changes)
 * and the golden branch, compares them and writes the page. The project is never changed: the golden is checked
 * out in a clone in ~/.darkroom that shares the project's git data, and built there.
 */
class Engine(
    private val projectDir: File,
    /** The JDK Gradle runs on; null: the environment's (JAVA_HOME / PATH). */
    private val javaHome: File? = null,
    private val variant: String? = null,
) {
    /** What the compare is doing, for a status line or progress bar. */
    interface Listener {
        /** A new phase, e.g. "Screenshots of this branch". */
        fun phase(text: String) {}

        /** The Gradle task being run in the current phase. */
        fun task(text: String) {}

        /** A phase finished, e.g. "This branch: 937 screens · 240s". */
        fun done(text: String) {}

        /** Something worth knowing that didn't stop the compare. */
        fun note(text: String) {}

        val cancelled: Boolean get() = false
    }

    sealed interface Outcome {
        /** [comparison] of [current] with [golden]; [page] is the report. */
        class Compared(val comparison: Comparison, val page: File, val golden: GoldenSource.Ref, val current: String) : Outcome

        /** Couldn't compare: [message] says why in a sentence, [details] has Gradle's error, [log] the full log. */
        class Failed(val message: String, val details: String? = null, val log: File? = null) : Outcome

        object Cancelled : Outcome
    }

    private val git = GoldenSource(projectDir)

    /** What a compare screenshots as "now": the checked-out branch, e.g. `feature/x + uncommitted changes`. */
    fun currentLabel(): String? = if (git.isGitRepo) git.currentLabel() else null

    /**
     * The build variants Darkroom can screenshot, debug ones first: the app modules' (where flavors live), else
     * every module's. Without one picked, each module uses its own debug variant. Asks Gradle (it only configures
     * the build: seconds, up to a minute on big projects). Null when Gradle failed or [cancelled].
     */
    fun buildVariants(cancelled: () -> Boolean = { false }): List<String>? {
        val log = File(DarkroomHome.project(projectDir), "variants.log")
        val initScript = InitScript.writeTo(File(DarkroomHome.root, "init"))
        val code = GradleRun(projectDir, log, javaHome, {}, cancelled)
            .run(listOf("--init-script", initScript.path, "-q", "darkroomVariants")) ?: return null
        if (code != 0) return null
        val modules = log.readLines().filter { it.startsWith("DARKROOM_VARIANTS ") }.map { it.split(' ') }
        return modules.filter { it.getOrNull(1) == "app" }.ifEmpty { modules }
            .flatMap { it.getOrNull(3)?.split(',').orEmpty() }.filter { it.isNotBlank() }.distinct()
            .sortedWith(compareBy<String> { !it.endsWith("ebug") }.thenBy { it })
    }

    /** Branches and tags to pick the golden from; empty when the project isn't a git repository. */
    fun goldenChoices(): List<GoldenSource.Choice> = if (git.isGitRepo) git.refs() else emptyList()

    /** What a compare against a golden would do with it: reuse its saved screenshots, or take them first. */
    sealed interface GoldenStatus {
        /** Screenshots of [ref] (this commit, Darkroom version and variant) are saved: a compare only screenshots this branch. */
        data class Saved(val ref: GoldenSource.Ref) : GoldenStatus

        /** Nothing saved for [ref] yet: a compare screenshots it first. */
        data class New(val ref: GoldenSource.Ref) : GoldenStatus

        /** No branch, tag or commit by that name (or the project isn't a git repository). */
        object NotFound : GoldenStatus
    }

    /** Whether a compare against [goldenName] can reuse saved golden screenshots. Asks git only: fast. */
    fun goldenStatus(goldenName: String): GoldenStatus {
        if (!git.isGitRepo) return GoldenStatus.NotFound
        val ref = git.resolve(goldenName) ?: return GoldenStatus.NotFound
        return if (File(goldenDir(ref), COMPLETE).isFile) GoldenStatus.Saved(ref) else GoldenStatus.New(ref)
    }

    /** Where [ref]'s screenshots are kept: one folder per golden commit, Darkroom version and variant. */
    private fun goldenDir(ref: GoldenSource.Ref) =
        File(DarkroomHome.goldens(projectDir), listOfNotNull(ref.sha.take(12), InitScript.fingerprint, variant).joinToString("-"))

    fun compare(goldenName: String, listener: Listener): Outcome {
        if (!File(projectDir, "gradlew").exists() && !File(projectDir, "gradlew.bat").exists()) {
            return Outcome.Failed("No Gradle project (gradlew) in ${projectDir.path}.")
        }
        if (!git.isGitRepo) return Outcome.Failed("${projectDir.name} isn't a git repository, so there's no branch to compare with.")
        val ref = git.resolve(goldenName) ?: return Outcome.Failed("No branch, tag or commit named \"$goldenName\".")

        val home = DarkroomHome.project(projectDir)
        val current = git.currentLabel()
        val capture = Capture(listener)

        // This branch first: its compiled classes then come from Gradle's build cache when the golden is built.
        val runDir = DarkroomHome.run(projectDir)
        listener.phase("Screenshots of $current")
        when (val run = capture.run(projectDir, runDir, File(home, "last-run.log"), "this branch")) {
            is CaptureResult.Done -> listener.done("This branch: ${run.count} screens · ${run.seconds}s")
            is CaptureResult.Stopped -> return run.outcome
        }

        val goldens = DarkroomHome.goldens(projectDir)
        val goldenDir = goldenDir(ref)
        val complete = File(goldenDir, COMPLETE)
        if (complete.isFile) {
            // Marks it as recently used, so pruning (oldest first) keeps the golden that's still being compared against.
            goldenDir.setLastModified(System.currentTimeMillis())
            listener.done("Golden: $ref, taken earlier (same commit)")
        } else {
            listener.phase("Screenshots of $ref")
            goldenDir.deleteRecursively()
            val source = git.extract(ref, DarkroomHome.goldenSource(projectDir))
            when (val run = capture.run(source, goldenDir, File(home, "golden-run.log"), ref.name)) {
                is CaptureResult.Done -> listener.done("Golden: $ref, ${run.count} screens · ${run.seconds}s")
                is CaptureResult.Stopped -> return run.outcome
            }
            complete.writeText(ref.toString())
            goldens.listFiles().orEmpty().filter { it.isDirectory }.sortedByDescending { it.lastModified() }
                .drop(KEPT_GOLDENS).forEach { it.deleteRecursively() }
        }

        listener.phase("Comparing")
        val comparison = Comparison.of(Captures.read(goldenDir), Captures.read(runDir), File(home, "diffs"))
        val page = HtmlReport.write(comparison, HtmlReport.Sides(
            projectDir.name, golden = ref.toString(), current = current,
            goldenTime = git.commitTime(ref.sha), currentTime = git.commitTime(),
        ), DarkroomHome.report(projectDir))
        return Outcome.Compared(comparison, page, ref, current)
    }

    /** Runs the screenshots of one copy of the project into an output folder. */
    private inner class Capture(private val listener: Listener) {
        private val initScript = InitScript.writeTo(File(DarkroomHome.root, "init"))
        private val runtimeDir = InitScript.writeRuntimeTo(File(DarkroomHome.root, "init/runtime"))

        /** Warnings the init script printed ("Darkroom: ..."), each passed on once even when both sides print it. */
        private val warned = mutableSetOf<String>()

        private fun passOnWarnings(log: File) {
            if (!log.isFile) return
            log.useLines { lines ->
                lines.filter { it.startsWith(WARNING_PREFIX) }.map { it.removePrefix(WARNING_PREFIX).trim() }
                    .filter(warned::add).toList()
            }.forEach(listener::note)
        }

        fun run(dir: File, outputDir: File, log: File, label: String): CaptureResult {
            outputDir.deleteRecursively()
            val start = System.currentTimeMillis()
            val gradle = GradleRun(dir, log, javaHome, listener::task) { listener.cancelled }
            fun capture(hilt: Boolean) = gradle.run(
                buildList {
                    add("--init-script"); add(initScript.path)
                    add("-P${InitScript.RUNTIME_DIR_PROPERTY}=${runtimeDir.path}")
                    add("-Pdarkroom.outputDir=${outputDir.path}")
                    variant?.let { add("-Pdarkroom.variant=$it") }
                    if (!hilt) add("-Pdarkroom.hilt=false")
                    add("--build-cache")
                    add("darkroomCapture")
                },
            )
            var code = capture(hilt = true) ?: return CaptureResult.Stopped(Outcome.Cancelled)
            // Hilt's test code didn't compile (the app's graph needs something only a real build provides): run again
            // without it. Hilt screens are then listed as "couldn't render", every other screen is still captured.
            if (code != 0 && gradle.whatWentWrong().let { "UnitTest" in it && "hilt" in it.lowercase() }) {
                val hiltLog = log.copyTo(File(log.path.removeSuffix(".log") + "-hilt.log"), overwrite = true)
                listener.note("Hilt couldn't be set up for $label's tests, so Hilt screens are skipped (why: ${hiltLog.path})")
                outputDir.deleteRecursively()
                code = capture(hilt = false) ?: return CaptureResult.Stopped(Outcome.Cancelled)
            }
            val seconds = (System.currentTimeMillis() - start) / 1000
            passOnWarnings(log)
            if (code != 0) {
                return CaptureResult.Stopped(Outcome.Failed("Building $label failed after ${seconds}s.", gradle.whatWentWrong(), log))
            }
            val count = Captures.read(outputDir).size
            if (count == 0) {
                return CaptureResult.Stopped(
                    Outcome.Failed(
                        "No screens found on $label: no Compose @Preview functions, XML layouts or Fragments in the " +
                            "Android modules. Kotlin Multiplatform modules aren't supported yet.",
                        log = log,
                    ),
                )
            }
            return CaptureResult.Done(count, seconds)
        }
    }

    private companion object {
        /** Golden screenshot folders kept per project (the least recently used are deleted). */
        const val KEPT_GOLDENS = 5

        /** Written in a golden's folder once all its screenshots are taken: only then is it reused. */
        const val COMPLETE = ".complete"

        /** How the init script starts a warning line (logger.warn) meant for the user. */
        const val WARNING_PREFIX = "Darkroom: "
    }
}

/** One capture: [Done] with its screen count, or [Stopped] with why the compare ends here. */
private sealed interface CaptureResult {
    class Done(val count: Int, val seconds: Long) : CaptureResult
    class Stopped(val outcome: Engine.Outcome) : CaptureResult
}
