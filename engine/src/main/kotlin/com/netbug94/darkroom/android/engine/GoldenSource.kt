package com.netbug94.darkroom.android.engine

import java.io.File
import java.time.Instant

/**
 * Reads the project's git history without changing anything in it: no checkout, no stash, no worktree. The golden
 * commit is checked out in a clone in Darkroom's own folder and built there.
 */
class GoldenSource(private val projectDir: File) {

    /** A branch, tag or commit the user named, and the commit it points to. */
    data class Ref(val name: String, val sha: String) {
        val short get() = sha.take(7)
        override fun toString() = if (name.startsWith(short)) short else "$name ($short)"
    }

    val isGitRepo: Boolean get() = git("rev-parse", "--is-inside-work-tree").output == "true"

    /** [name] as given, else as a branch only on the remote (`origin/<name>`); null if neither exists. */
    fun resolve(name: String): Ref? =
        listOf(name, "origin/$name").firstNotNullOfOrNull { candidate ->
            git("rev-parse", "--verify", "--quiet", "$candidate^{commit}").takeIf { it.ok }?.let { Ref(name, it.output) }
        }

    /** What a golden choice is, in the order the picker groups them. */
    enum class Kind(val title: String) { LOCAL("Local branches"), REMOTE("Remote branches"), TAG("Tags") }

    /** A branch or tag the golden can be picked from. */
    data class Choice(val name: String, val kind: Kind) {
        override fun toString() = name
    }

    /**
     * Branches and tags to pick the golden from, grouped: local branches, then remote branches (as of the last fetch,
     * with their remote's name, e.g. `origin/main`), then tags; each group most recently changed first.
     */
    fun refs(): List<Choice> {
        fun list(pattern: String, kind: Kind) =
            git("for-each-ref", "--sort=-committerdate", "--format=%(refname:short)", pattern).output.lines()
                .filter { it.isNotBlank() }.map { Choice(it, kind) }
        val remote = list("refs/remotes", Kind.REMOTE).filter { !it.name.endsWith("/HEAD") && it.name.contains('/') }
        return list("refs/heads", Kind.LOCAL) + remote + list("refs/tags", Kind.TAG)
    }

    /** When [rev] was committed; null if git can't tell. */
    fun commitTime(rev: String = "HEAD"): Instant? =
        git("log", "-1", "--format=%ct", rev).takeIf { it.ok }?.output?.toLongOrNull()?.let(Instant::ofEpochSecond)

    /** What's being compared: the branch name (or commit), noting uncommitted changes, e.g. `feature/x + uncommitted changes`. */
    fun currentLabel(): String {
        val branch = git("rev-parse", "--abbrev-ref", "HEAD").output
        val name = if (branch == "HEAD" || branch.isEmpty()) git("rev-parse", "--short", "HEAD").output else branch
        val dirty = git("status", "--porcelain", "--untracked-files=no").output.isNotEmpty()
        return if (dirty) "$name + uncommitted changes" else name
    }

    /**
     * Checks out commit [ref] in [workspace] and returns the project folder in it. The workspace is a git clone that
     * shares the project's objects (`git clone --shared`: nothing is copied, and the project's repository is only
     * read), so builds that ask git (the branch name, a commit count for the version code, `git describe`) get the
     * same answers as in the project. A golden picked by branch is checked out on a branch of that name; a tag or
     * commit, detached. Build outputs of an earlier golden (build/, .gradle/) are kept so Gradle only rebuilds what
     * differs. Files git ignores but the build needs to start (local.properties with the SDK path, and similar small
     * config files) are copied from the project.
     */
    fun extract(ref: Ref, workspace: File): File {
        val top = File(git("rev-parse", "--show-toplevel").output)
        val prefix = git("rev-parse", "--show-prefix").output
        workspace.mkdirs()
        clean(workspace)

        val clone = File(workspace.parentFile, "golden-clone").apply { deleteRecursively() }
        try {
            check(git("clone", "--shared", "--no-checkout", "--quiet", top.path, clone.path, dir = workspace.parentFile).ok) {
                "Couldn't clone the project's repository for $ref"
            }
            check(File(clone, ".git").renameTo(File(workspace, ".git"))) { "Couldn't set up the golden's repository" }
        } finally {
            clone.deleteRecursively()
        }
        val checkout = branchName(ref, top)?.let { listOf("-B", it) } ?: listOf("--detach")
        check(git("checkout", "--quiet", "--force", *checkout.toTypedArray(), ref.sha, dir = workspace).ok) {
            "Couldn't check out $ref"
        }

        git("ls-files", "--others", "--ignored", "--exclude-standard", "--directory", dir = top).output.lines()
            .filter { it.isNotBlank() && !it.endsWith("/") }
            .map { File(top, it) }
            .filter { it.isFile && it.length() < MAX_CONFIG_BYTES }
            .forEach { it.copyTo(File(workspace, it.relativeTo(top).path), overwrite = true) }

        return File(workspace, prefix)
    }

    /** The branch [ref] names (`main`, or `origin/main` as `main`); null for a tag or a commit. */
    private fun branchName(ref: Ref, top: File): String? {
        val name = ref.name
        val isBranch = listOf("refs/heads/$name", "refs/remotes/$name", "refs/remotes/origin/$name")
            .any { git("show-ref", "--verify", "--quiet", it, dir = top).ok }
        val isTag = git("show-ref", "--verify", "--quiet", "refs/tags/$name", dir = top).ok
        if (!isBranch || isTag) return null
        val remote = git("remote", dir = top).output.lines().firstOrNull { name.startsWith("$it/") }
        return remote?.let { name.removePrefix("$it/") } ?: name
    }

    /** Deletes the previous golden's files, keeping Gradle's outputs (module build/ folders, .gradle, .kotlin). */
    private fun clean(dir: File) {
        val isModule = listOf("build.gradle", "build.gradle.kts", "settings.gradle", "settings.gradle.kts").any { File(dir, it).isFile }
        for (child in dir.listFiles().orEmpty()) {
            val keep = child.isDirectory && (child.name in setOf(".gradle", ".kotlin") || (child.name == "build" && isModule))
            when {
                keep -> Unit
                child.isDirectory && !java.nio.file.Files.isSymbolicLink(child.toPath()) -> {
                    clean(child)
                    if (child.list().isNullOrEmpty()) child.delete()
                }
                else -> child.delete()
            }
        }
    }

    private class Result(val ok: Boolean, val output: String)

    private fun git(vararg args: String, dir: File = projectDir): Result {
        val process = ProcessBuilder(listOf("git", "-C", dir.path) + args)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
        val output = process.inputStream.bufferedReader().readText().trim()
        return Result(process.waitFor() == 0, output)
    }

    private companion object {
        const val MAX_CONFIG_BYTES = 1_000_000L
    }
}
