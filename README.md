# Darkroom (Android)

This repo is `DARKROOM_ANDROID`; the tool itself is called Darkroom.

Visual review for Android screens. Pick a branch, tag or commit as the golden; Darkroom screenshots every screen of
the branch you're on (Compose `@Preview`s, XML layouts and Fragments, mixed in one app) and of the golden, then shows
what changed in a page, or says clearly that everything matches.

It runs inside the project's own Gradle build on Robolectric and never changes the project: no build-file edits, no
checkout, and in its runs the app keeps exactly its own library versions. The golden commit is checked out in a
clone in `~/.darkroom` that shares the project's git data (the project's repository is only read) and built there.

Works with Android Gradle Plugin 8.4+ and 9 (Gradle 8.6+, Kotlin 2.0+), and Compose 1.6+ (BOM 2024.01+) for Compose
screens. The plugin needs Android Studio Panda (2025.3) or newer.

## Install

**From the Marketplace (easiest):** in Android Studio, open Settings ▸ Plugins ▸ Marketplace, search for
**Darkroom** and press Install.

**From source:** to try the latest code or your own changes, build the plugin zip and install it by hand:

1. `./gradlew :studio:buildPlugin` → `studio/build/distributions/DARKROOM_ANDROID-<version>.zip` (needs Java 21;
   `gradlew` fetches Gradle by itself).
2. Android Studio ▸ Settings ▸ Plugins ▸ ⚙ ▸ Install Plugin from Disk… ▸ that zip.

## Use in Android Studio

Open the **Darkroom** panel on the right side (next to Gradle and Device Manager), or Tools ▸ Darkroom: Compare
Screens…, and set:

1. **Golden**: the reference to compare against, usually your main branch. Pick it from the list, grouped into
   local branches, remote branches (e.g. `origin/main`, as of your last fetch: Darkroom never fetches) and tags, or
   type any branch, tag or commit. "✓ Golden screenshots saved" means Darkroom already has that commit's
   screenshots, so the compare only screenshots your branch.
2. **Compared**: your checked-out branch with its uncommitted changes (shown, nothing to pick).
3. **Build variant**: read from your Gradle build (↻ reads it again and says what it found); keep the default
   unless you need a specific flavor.

Press **Compare screens**. It runs in the background (progress in the panel and the status bar, cancellable); the
page opens in your browser when done, and the panel keeps the result and an Open report link.

The panel's title bar has a pop-out button that floats it in its own window; Studio's Dock button puts it back.

Nothing to set up: Gradle runs with the project's Gradle JDK from Studio's settings.

## Use from a terminal

```bash
./gradlew :cli:installDist
cli/build/install/darkroom/bin/darkroom compare develop ~/AndroidStudioProjects/my-app
```

- `--variant <name>`: build variant (default: each module's `debug`, else its first `*Debug` variant).
  `darkroom variants [project-dir]` lists them.
- The page: `~/.darkroom/projects/<project folder>/report/index.html`.
- Golden screenshots are kept per commit (and Darkroom version and variant) and reused until the golden branch gets
  new commits.
- Everything Darkroom makes lives in `~/.darkroom` (screenshots, reports, a copy of the golden with its build
  outputs). The panel's **Storage** section shows how much it takes, reveals the folder, and clears it per project
  or entirely; `darkroom clean [project-dir] [--all]` does the same from a terminal. The 5 most recently used golden
  commits are kept per project. Uninstalling Darkroom deletes `~/.darkroom` (on macOS and Linux); disabling or
  updating it keeps it.
- Exit code: 0 all screens match, 1 screens differ, 2 couldn't compare (build failed, unknown branch).

## Modules

| Module | Purpose |
|---|---|
| `studio` | The Android Studio plugin: the Darkroom side panel, the background compare, notifications |
| `cli` | The `darkroom compare` command |
| `engine` | A compare, as both run it: golden checkout in a shared clone, Gradle runs, the page |
| `core` | Image diff, comparison, HTML page |
| `inject` | Gradle init script + the runtime sources, injected into the target build |
| `runtime` | Code compiled into the target's unit tests: finds screens, renders them, takes screenshots |

See `docs/ARCHITECTURE.md` for how it works, how to develop it and its known limits.

## License

Apache License 2.0: see [LICENSE](LICENSE) and [NOTICE](NOTICE). Parts of the runtime are adapted from
[Roborazzi](https://github.com/takahirom/roborazzi) (Apache 2.0), as `runtime/NOTICE.md` lists.
