# Darkroom – how it works

The product is **Darkroom**; this repo is **DARKROOM_ANDROID** (package `com.netbug94.darkroom.android`), leaving room
for an iOS version later.

## Goal
Visual UI review of Android screens, so developers can trust the tool more than their eyes:
1. Pick the golden: any branch, tag or commit (never assumes `main`).
2. Screenshot **all** screens of the current branch (with uncommitted changes) and of the golden.
3. A page shows what changed side by side; if nothing changed it says clearly that everything passed.

Deliberately small: a selective "affected screens only" mode was tried and dropped, since a full run is what makes the
result trustworthy.

## The Android Studio plugin
Runs inside **Android Studio with zero environment setup**: no PATH/.zshrc edits, no changes to the project's build
files. The `studio` module is the plugin (`./gradlew :studio:buildPlugin`, ~140 KB zip: engine + core + inject,
Kotlin runtime from Studio). A **Darkroom tool window** on the right (Tools menu opens it too):
1. **Golden**: a list from `git for-each-ref` (`GoldenSource.refs`), grouped under Local branches / Remote branches
   (full name, `origin/main`, as of the last fetch: Darkroom never fetches) / Tags with Studio's grouped-list
   renderer. It shows everything on open with the last golden selected (remembered per project) and narrows only once
   the user types. Under it, only when it matters (`Engine.goldenStatus`, git only, 250 ms after typing stops):
   "✓ Golden screenshots saved (sha)" when that commit's screenshots exist for this Darkroom version and variant, or a
   warning for a name git doesn't know. No hint for a golden not taken yet.
2. **Compared**: the checked-out branch, shown.
3. **Build variant**: combo filled by the init script's `darkroomVariants` task (seconds on a big project, under 1 s on a
   warm small one), cached; ↻ shows a spinner, then "no changes (N variants)" or "Updated…".

→ Compare → background task with progress in the panel and status bar, cancellable → page opened in the default browser
(Android Studio 2026.2 ships no JCEF, so no in-IDE browser) + result kept in the panel + a notification. Refresh icons
are DSL `actionButton`s (keyboard and screen-reader accessible; the old `InplaceButton` only took real mouse clicks).
A title-bar pop-out button floats the panel; it's shown only while docked, since a floating panel gets Studio's own
Dock button. A **Storage**
section shows this project's and all of `~/.darkroom`'s size (`DarkroomHome.sizeOf`), reveals the folder and clears
it (this project / all, confirmed in a dialog, disabled while a compare runs); `darkroom clean` in the CLI.
Uninstalling deletes `~/.darkroom` (`UninstallCleanup.kt`; disabling or updating keeps it). Studio uninstalls either
right away, unloading the plugin (`DynamicPluginListener`, which can't tell an uninstall from a disable, so a shell
started outside Studio waits up to two minutes for the plugin's folder to go, which only an uninstall does), or at the
next restart (`PluginStateManager`'s uninstall callback, while the plugin still runs: deleted at once). Not on Windows
yet. Studio 2026.2 can't unload Darkroom without a restart, so the second path is the one users get there.
Gradle runs with the project's Gradle JDK (`GradleInstallationManager.getGradleJvmPath`), falling back to Studio's JBR.
`./gradlew :studio:runIde -PopenProject=<dir>` starts a sandboxed Studio with the plugin. The `darkroom` CLI
(`./gradlew :cli:installDist`) runs the same `engine`.

## How a compare works (`engine/Engine.kt`)
1. Resolve the golden name to a commit (`git rev-parse`, also tries `origin/<name>`). Read-only git only.
2. Capture this branch: `./gradlew --init-script ~/.darkroom/init/darkroom.init.gradle --build-cache darkroomCapture`
   in the project → `~/.darkroom/projects/<p>/run/`.
3. Golden, unless already taken: checked out in `~/.darkroom/projects/<p>/golden-source/`, a `git clone --shared`
   of the project (no objects copied; the project's repository is only read), on a branch named like the golden (a
   tag or commit: detached), so builds that ask git (branch name, commit count, `git describe`) work as in the
   project (previous build/ and .gradle/ folders kept so Gradle only rebuilds what differs; small git-ignored files like local.properties
   copied over), captured into `goldens/<sha>-<runtime fingerprint>[-variant]/`. Reused while the commit and Darkroom's
   runtime are the same; the 5 most recently used are kept (reusing one touches it). `--build-cache` lets the golden
   reuse this branch's compiled classes.
4. `core/Comparison`: per screen key (`<module>/<package dirs>/<Class>.<fn>[__label]`): UNCHANGED, CHANGED (any pixel
   off by more than 8/255 per channel), NEW, REMOVED, BROKE (rendered on golden, crashes now), FAILED (crashes on
   both: app-side setup Darkroom can't give, listed but not compared).
5. `core/HtmlReport` → `~/.darkroom/projects/<p>/report/index.html` + images. Light/dark; header with the Golden and
   Changes sides (branch, commit date); verdict with links per kind; Before / Changes / Now per changed screen, with a
   Flicker button on Now (one inline script line). Adapts down to 680px wide, scrolls sideways below that.

## Runtime (`runtime/src`)
Kotlin sources compiled into the target's unit tests (bundled by `inject`, written to `~/.darkroom/init/runtime`),
so they build against the app's own Compose/Kotlin versions. Robolectric 4.18.1, PAUSED looper, `GraphicsMode.NATIVE`,
Pixel 4a, sdk 33. Code adapted from Roborazzi says so (Apache 2.0, `runtime/NOTICE.md`).
- **Compose previews**: ComposablePreviewScanner 0.11.0, `LocalInspectionMode = true`, frozen Compose clock moved
  1.5 s in 100 ms steps, waiting for background work at each step (`Settle`).
- **XML layouts**: inflated with `tools:` attributes applied (`Layouts`, `ToolsAttributes`), in the Hilt host in Hilt
  app modules (layouts can embed Hilt Fragments).
- **Fragments**: the module's own concrete Fragments (base classes other Fragments extend are skipped); Hilt host
  (`HiltTestApplication`) in Hilt *app* modules, plain elsewhere; launched through a one-destination NavGraph;
  required nav args get placeholder values (`Placeholders`: empty values, fixed dates, never "now"; for an
  interface/sealed type, one of the module's own implementations).
- **Hilt**: only in the app module (a feature module's part of the graph doesn't compile alone, e.g. Now in
  Android). If Hilt's test code still fails to compile, the CLI reruns with `-Pdarkroom.hilt=false`.
- **Java-only modules** (`enableKotlin false`, e.g. AntennaPod): built-in Kotlin is turned on in Darkroom's runs so
  the runtime compiles.
- **Repeatable**: network off (`Offline`), Coil waits (`ImageLoads`), Firebase and ML Kit initialized, manifest
  permissions granted, the Crashlytics crash handler undone (`AppServices`); Kotlin `Random` and `Math.random()`
  reset to a fixed seed before each screen (`FixedRandom`: random preview sample data, e.g. Thunderbird). `ViewSettle` moves the UI clock 1.5 s in 50 ms steps and at each
  step waits (real time, ≤ 5 s) until background threads are quiet (`Background`), so async work lands at the same
  point every run. Limits: 1,000 UI tasks per screen, 20 s wall clock, then "couldn't render".
- **Never stalls**: no unbounded `idle()`, scenarios aren't closed, qualifiers aren't restored (Robolectric resets
  them); a screen that calls `exit` is recorded via a shutdown hook (`Output.ExitWatch`). Test JVM: 4 GB,
  `forkEvery = 1`.
- **Capture** (`Screenshot`): PixelCopy; with a dialog/sheet/popup open, the whole screen with every window placed by
  its gravity and dimmed like Android.

## Developing and testing
- `./gradlew :studio:buildPlugin` builds the plugin zip; `./gradlew test` runs the unit tests.
- `./gradlew :studio:runIde -PopenProject=<dir>` opens a sandboxed Android Studio (the one in `/Applications`, or
  `-PandroidStudio=<path>`) with the plugin.
- `./gradlew :studio:verifyPlugin` runs JetBrains' Plugin Verifier against Panda 1 (2025.3.1.7), Quail 4 (2026.1.4.7)
  and the local Studio; `:studio:runPanda` / `:studio:runQuail -PopenProject=<dir>` open those versions sandboxed.
  They're downloaded into Gradle's cache on first use (~1.4 GB each). If a sandbox hangs at startup on Studio's
  Gemini plugin (Lucene index), delete its `.intellijPlatform/sandbox/.../system_run<Name>` folder.

## Tested on
- Open-source apps: Now in Android, Thunderbird, AntennaPod, NewPipe (AGP 9) and Sunflower (AGP 8.4, Gradle 8.6,
  Kotlin 2.0, Compose 1.6).
- A small AGP 8.12 / Gradle 8.13 app with a Compose preview, an XML layout, a Fragment and a Java-only library module.
- Android Studio Panda 1, Quail 4 and Rabbit (2026.2): Plugin Verifier compatible with no warnings, and clicked through
  in each (panel, variants, compare, report). `since-build` is 253 (Panda 2025.3), the oldest of those.

## The app's library versions
Darkroom adds test-only libraries in its runs, and they must not change what the app runs on: each variant's
unit-test classpaths resolve consistently with the variant's runtime classpath (Gradle's
`shouldResolveConsistentlyWith`), so every library the app uses keeps exactly its version; Darkroom's libraries are
added with preferred versions only, so they take the app's where it has them and never clash. Without it, Darkroom's
libraries raised versions (coroutines, Compose) and screens rendered on libraries the app doesn't ship.
- ComposablePreviewScanner is compiled against a newer Compose (1.7+) than some apps; its wrapper around each preview
  calls 1.7-only methods, so Darkroom invokes the preview the wrapper holds, from its own code compiled with the app's
  Compose.

## AGP 8
AGP 9 compiles Kotlin itself; on AGP 8 the Kotlin Gradle plugin does, and the init script adapts:
- Darkroom's runtime goes into the unit-test source set (the Kotlin plugin doesn't read sources added per variant).
- A Java-only module with layouts gets the Kotlin plugin applied for Darkroom's runs (AGP 9: `enableKotlin`), when
  the build has the plugin; otherwise its layouts are skipped and the compare says so.
- The PNG writer calls ImageIO by name: the Kotlin plugin compiles tests against Android's classes, without java.awt.
- Gradle below 8.8 has no `gradle.lifecycle`, so modules are hooked with `gradle.beforeProject`.

## Known limits
- AGP 8.0–8.3, Gradle below 8.6 and Kotlin 1.9 aren't tested. Compose below 1.6 isn't supported (Darkroom's preview
  test uses Compose 1.6 test APIs, and the app's own Compose version is never raised).
- Java-only modules in a build without the Kotlin Gradle plugin (AGP 8) are skipped.
- Fragments in Hilt *library* modules are skipped (they'd need the app module to capture them).
- Not yet tested: Windows (`gradlew.bat`), Kotlin Multiplatform modules.
