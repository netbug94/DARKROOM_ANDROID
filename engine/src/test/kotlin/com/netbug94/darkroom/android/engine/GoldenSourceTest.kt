package com.netbug94.darkroom.android.engine

import com.netbug94.darkroom.android.engine.GoldenSource.Choice
import com.netbug94.darkroom.android.engine.GoldenSource.Kind
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class GoldenSourceTest {
    @Test
    fun `lists local branches, remote branches and tags as separate groups`() {
        val root = createTempDirectory("darkroom-refs").toFile()
        try {
            val upstream = File(root, "upstream").apply { mkdirs() }
            git(upstream, "init", "-q", "-b", "main")
            File(upstream, "a.txt").writeText("a")
            git(upstream, "add", ".")
            git(upstream, "commit", "-q", "-m", "first")
            git(upstream, "branch", "release")

            git(root, "clone", "-q", upstream.path, "clone")
            val clone = File(root, "clone")
            git(clone, "checkout", "-q", "-b", "feature")
            git(clone, "tag", "v1.0")

            val choices = GoldenSource(clone).refs()

            assertEquals(
                listOf(Choice("feature", Kind.LOCAL), Choice("main", Kind.LOCAL)),
                choices.filter { it.kind == Kind.LOCAL }.sortedBy { it.name },
            )
            assertEquals(
                listOf(Choice("origin/main", Kind.REMOTE), Choice("origin/release", Kind.REMOTE)),
                choices.filter { it.kind == Kind.REMOTE }.sortedBy { it.name },
            )
            assertEquals(listOf(Choice("v1.0", Kind.TAG)), choices.filter { it.kind == Kind.TAG })
            assertEquals(choices.sortedBy { it.kind.ordinal }, choices, "grouped: local, then remote, then tags")
            assertEquals("origin/release", GoldenSource(clone).resolve("origin/release")?.name)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `golden status says whether the golden exists before any compare`() {
        val repo = createTempDirectory("darkroom-status").toFile()
        try {
            git(repo, "init", "-q", "-b", "main")
            File(repo, "a.txt").writeText("a")
            git(repo, "add", ".")
            git(repo, "commit", "-q", "-m", "first")

            val engine = Engine(repo)
            assertEquals("main", assertIs<Engine.GoldenStatus.New>(engine.goldenStatus("main")).ref.name)
            assertIs<Engine.GoldenStatus.NotFound>(engine.goldenStatus("nope"))
            assertIs<Engine.GoldenStatus.NotFound>(Engine(File(repo, "missing")).goldenStatus("main"))
        } finally {
            repo.deleteRecursively()
        }
    }

    @Test
    fun `the golden is a checkout with the project's history, on a branch of the golden's name`() {
        val root = createTempDirectory("darkroom-extract").toFile()
        try {
            val repo = File(root, "repo").apply { mkdirs() }
            git(repo, "init", "-q", "-b", "main")
            File(repo, "a.txt").writeText("old")
            git(repo, "add", ".")
            git(repo, "commit", "-q", "-m", "first")
            git(repo, "tag", "v1")
            File(repo, "a.txt").writeText("new")
            git(repo, "commit", "-q", "-am", "second")
            git(repo, "checkout", "-q", "-b", "feature")
            File(repo, "a.txt").writeText("uncommitted")
            File(repo, "local.properties").writeText("sdk.dir=/sdk")
            File(repo, ".gitignore").writeText("local.properties\n")
            val before = gitOut(repo, "status", "--porcelain") + gitOut(repo, "for-each-ref")

            val source = GoldenSource(repo)
            val workspace = File(root, "golden")
            val main = source.extract(source.resolve("main")!!, workspace)
            assertEquals("new", File(main, "a.txt").readText())
            assertEquals("main", gitOut(main, "rev-parse", "--abbrev-ref", "HEAD"))
            assertEquals("2", gitOut(main, "rev-list", "--count", "HEAD"))
            assertEquals("sdk.dir=/sdk", File(main, "local.properties").readText())

            File(workspace, "build").mkdirs()
            File(workspace, "build.gradle").writeText("// module")
            File(workspace, "build/kept.txt").writeText("output")
            val tag = source.extract(source.resolve("v1")!!, workspace)
            assertEquals("old", File(tag, "a.txt").readText())
            assertEquals("HEAD", gitOut(tag, "rev-parse", "--abbrev-ref", "HEAD"))
            assertEquals("v1", gitOut(tag, "describe", "--tags"))
            assertEquals("output", File(workspace, "build/kept.txt").readText(), "build outputs are kept")

            assertEquals(before, gitOut(repo, "status", "--porcelain") + gitOut(repo, "for-each-ref"), "project untouched")
            assertEquals("uncommitted", File(repo, "a.txt").readText())
        } finally {
            root.deleteRecursively()
        }
    }

    private fun gitOut(dir: File, vararg args: String): String {
        val process = ProcessBuilder(listOf("git", "-C", dir.path) + args).redirectErrorStream(true).start()
        return process.inputStream.bufferedReader().readText().trim().also { process.waitFor() }
    }

    private fun git(dir: File, vararg args: String) {
        val process = ProcessBuilder(
            listOf("git", "-C", dir.path, "-c", "user.name=t", "-c", "user.email=t@t", "-c", "commit.gpgsign=false") + args,
        ).redirectErrorStream(true).start()
        val out = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "git ${args.joinToString(" ")} failed: $out" }
    }
}
