package com.netbug94.darkroom.android.core

import com.netbug94.darkroom.android.core.ScreenResult.Status
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** The page that shows a comparison: what changed, side by side, or a clear "everything matches". */
object HtmlReport {

    /**
     * Labels for the two sides, e.g. golden "develop (3f2a1c9)" and current "feature/login + uncommitted changes",
     * with when each was committed (for the current side, its latest commit).
     */
    data class Sides(
        val project: String,
        val golden: String,
        val current: String,
        val goldenTime: Instant? = null,
        val currentTime: Instant? = null,
    )

    /** Writes `index.html` and its images to [dir] (replacing an older report) and returns the page. */
    fun write(comparison: Comparison, sides: Sides, dir: File): File {
        dir.deleteRecursively()
        val images = File(dir, "images").apply { mkdirs() }
        var count = 0
        fun copy(file: File?, suffix: String): String? = file?.let {
            val name = "${++count}-$suffix.png"
            it.copyTo(File(images, name), overwrite = true)
            "images/$name"
        }

        val html = StringBuilder()
        html.append(head(sides))
        html.append(verdict(comparison, sides))

        val changed = comparison.with(Status.CHANGED).sortedByDescending { it.diffFraction }
        val broke = comparison.with(Status.BROKE)
        val added = comparison.with(Status.NEW)
        val removed = comparison.with(Status.REMOVED)
        val failed = comparison.with(Status.FAILED)
        val unchanged = comparison.with(Status.UNCHANGED)

        if (changed.isNotEmpty()) {
            html.section("changed", "Changed", changed.size, null)
            for (s in changed) {
                val percent = "%.2f%% of pixels changed".format(s.diffFraction!! * 100)
                html.append("""<div class="card wide">${title(s, percent)}<div class="trio">""")
                val before = copy(s.golden, "before")
                val now = copy(s.current, "after")
                html.append(figure(before, "Before"))
                html.append(figure(copy(s.diff, "changes"), "Changes"))
                html.append(nowWithFlicker(before, now))
                html.append("</div></div>")
            }
            html.append("</div></section>")
        }
        if (broke.isNotEmpty()) {
            html.section("broke", "Crashes now", broke.size, "These rendered on ${sides.golden} and crash on this branch.")
            for (s in broke) html.append("""<div class="card">${title(s, s.reason)}${figure(copy(s.golden, "before"), "Before")}</div>""")
            html.append("</div></section>")
        }
        if (added.isNotEmpty()) {
            html.section("new", "New", added.size, "Screens that only exist (or only render) on this branch.")
            for (s in added) html.append("""<div class="card">${title(s, s.reason)}${figure(copy(s.current, "new"), "Now")}</div>""")
            html.append("</div></section>")
        }
        if (removed.isNotEmpty()) {
            html.section("removed", "Removed", removed.size, "Screens on ${sides.golden} that this branch no longer has.")
            for (s in removed) html.append("""<div class="card">${title(s, null)}${figure(copy(s.golden, "removed"), "Before")}</div>""")
            html.append("</div></section>")
        }
        if (failed.isNotEmpty()) {
            html.append("""<section id="failed"><details><summary><h2>Couldn't render <span class="count">${failed.size}</span></h2>""")
            html.append("""<p class="note">These crash on both branches: they need app setup Darkroom can't provide (required data, SDKs). They aren't compared.</p></summary>""")
            // Many screens usually fail for the same reason: each reason once, with its screens under it.
            failed.groupBy { it.reason.orEmpty() }.entries.sortedByDescending { it.value.size }.forEach { (reason, list) ->
                html.append("""<div class="reason"><code>${esc(reason)}</code> <span class="count">${list.size}</span>""")
                html.append("<p>${list.joinToString(", ") { """<span title="${esc(it.key)}">${esc(it.name)}</span>""" }}</p></div>")
            }
            html.append("</details></section>")
        }
        if (unchanged.isNotEmpty()) {
            html.append("""<section id="unchanged"><details><summary><h2>Unchanged <span class="count">${unchanged.size}</span></h2></summary>""")
            html.append("<p>${unchanged.joinToString(", ") { """<span title="${esc(it.key)}">${esc(it.name)}</span>""" }}</p>")
            html.append("</details></section>")
        }
        html.append("</main></body></html>\n")

        return File(dir, "index.html").apply { writeText(html.toString()) }
    }

    private fun verdict(c: Comparison, sides: Sides): String {
        val total = c.screens.size
        val failed = c.with(Status.FAILED).size
        val compared = total - failed
        if (c.differences.isEmpty()) {
            val note = if (failed > 0) "<p>$failed more couldn't render on either branch (listed below), so they weren't compared.</p>" else ""
            val all = if (compared == 1) "The only screen matches" else "All $compared screens match"
            return """<div class="verdict pass"><div class="big">✔ $all ${esc(sides.golden)}</div>$note</div>"""
        }
        val parts = listOf(
            Status.CHANGED to "changed", Status.BROKE to "crash now", Status.NEW to "new", Status.REMOVED to "removed",
        ).mapNotNull { (status, label) ->
            c.with(status).size.takeIf { it > 0 }?.let { """<a href="#${status.name.lowercase()}">$it $label</a>""" }
        }
        val unchanged = c.with(Status.UNCHANGED).size
        val notRendered = if (failed > 0) """<a href="#failed" onclick="document.querySelector('#failed details').open=true" class="muted">$failed couldn't render</a>""" else ""
        val screens = if (compared == 1) "screen differs" else "screens differ"
        return """<div class="verdict diff"><div class="big">${c.differences.size} of $compared $screens from ${esc(sides.golden)}</div>""" +
            """<p class="chips">${parts.joinToString("")}<span>$unchanged unchanged</span>$notRendered</p></div>"""
    }

    private fun StringBuilder.section(id: String, title: String, count: Int, note: String?) {
        val p = note?.let { """<p class="note">${esc(it)}</p>""" } ?: ""
        append("""<section id="$id"><h2>$title <span class="count">$count</span></h2>$p<div class="cards">""")
    }

    private fun title(s: ScreenResult, detail: String?) =
        """<div class="title"><b>${esc(s.name)}</b><small>${esc(s.key.substringBeforeLast('/'))}</small>""" +
            (detail?.let { """<div class="detail">${esc(it)}</div>""" } ?: "") + "</div>"

    private fun figure(src: String?, caption: String) =
        if (src == null) "" else """<figure><figcaption>$caption</figcaption><a href="$src" target="_blank"><img src="$src" loading="lazy"></a></figure>"""

    /**
     * The "Now" image with a Flicker button: playing swaps before and now in the same spot, so anything that moved
     * or changed jumps; stopped, it always shows now.
     */
    private fun nowWithFlicker(before: String?, now: String?): String {
        if (before == null || now == null) return figure(now, "Now")
        val toggle = "const f=this.closest('figure');f.classList.toggle('playing');" +
            "this.textContent=f.classList.contains('playing')?'❚❚ Stop flicker':'▶ Flicker before / now'"
        return """<figure class="flicker"><figcaption><span class="stack"><span class="before">Before</span><span class="now">Now</span></span>""" +
            """<button type="button" onclick="$toggle">▶ Flicker before / now</button></figcaption>""" +
            """<a href="$now" target="_blank"><div class="stack">""" +
            """<img class="before" src="$before" loading="lazy"><img class="now" src="$now" loading="lazy"></div></a></figure>"""
    }

    /** "Dec 7, 18:40", or "Mar 2, 2025" when it's from another year. */
    private fun formatTime(at: Instant): String {
        val time = at.atZone(ZoneId.systemDefault())
        val pattern = if (time.year == LocalDateTime.now().year) "MMM d, HH:mm" else "MMM d, yyyy"
        return time.format(DateTimeFormatter.ofPattern(pattern))
    }

    private fun esc(text: String) =
        text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun head(sides: Sides): String {
        val time = LocalDateTime.now().format(DateTimeFormatter.ofPattern("MMM d, HH:mm"))
        fun side(kind: String, label: String, timeLabel: String, at: Instant?) =
            """<div class="side"><small>$kind</small><b>${esc(label)}</b>""" +
                (at?.let { "<span>$timeLabel ${formatTime(it)}</span>" } ?: "") + "</div>"
        return """<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>Darkroom · ${esc(sides.project)}</title>
<style>
:root { color-scheme: light dark; --bg: #f6f6f4; --card: #fff; --line: #e2e2de; --muted: #6b6b66; --text: #1d1d1b;
  --pass: #1f7a3a; --pass-bg: #e6f4ea; --diff: #9a5b00; --diff-bg: #fff4e0; --red: #c62828; }
@media (prefers-color-scheme: dark) { :root { --bg: #1b1b1a; --card: #252524; --line: #3a3a38; --muted: #a0a09a; --text: #ececea;
  --pass: #6fd28d; --pass-bg: #18301f; --diff: #f0b75a; --diff-bg: #352813; --red: #ff7b72; } }
* { box-sizing: border-box; }
/* Made for laptop, desktop, tablet and unfolded-phone screens: narrower than that, the page scrolls sideways. */
body { min-width: 680px; margin: 0; font: 14px/1.5 -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; background: var(--bg); color: var(--text); }
main { max-width: 1280px; margin: 0 auto; padding: 24px; }
header .top { display: flex; justify-content: space-between; align-items: baseline; gap: 16px; flex-wrap: wrap; }
header h1 { font-size: 18px; margin: 0; } header .when { color: var(--muted); }
header .sides { display: flex; align-items: stretch; gap: 12px; margin: 14px 0 16px; flex-wrap: wrap; }
header .side { flex: 1; min-width: 220px; background: var(--card); border: 1px solid var(--line); border-radius: 10px; padding: 10px 14px; }
header .side small { display: block; color: var(--muted); font-size: 11px; font-weight: 600; letter-spacing: .06em; text-transform: uppercase; }
header .side b { display: block; font-size: 15px; word-break: break-word; } header .side span { color: var(--muted); font-size: 12px; }
header .arrow { align-self: center; color: var(--muted); font-size: 18px; }
@media (max-width: 600px) { header .arrow { display: none; } }
.verdict { border-radius: 10px; padding: 20px 24px; margin-bottom: 28px; }
.verdict .big { font-size: 22px; font-weight: 600; } .verdict p { margin: 6px 0 0; }
.pass { background: var(--pass-bg); color: var(--pass); } .diff { background: var(--diff-bg); color: var(--diff); }
.chips a, .chips span { display: inline-block; margin: 4px 14px 0 0; color: inherit; font-weight: 600; }
.chips span, .chips a.muted { font-weight: 400; }
section { margin-bottom: 36px; }
h2 { font-size: 16px; margin: 0 0 2px; display: inline-block; }
.count { font-size: 12px; font-weight: 600; background: var(--line); border-radius: 10px; padding: 1px 8px; margin-left: 4px; vertical-align: 2px; }
.note { color: var(--muted); margin: 0 0 12px; }
summary { cursor: pointer; } summary h2 { margin-bottom: 4px; }
.cards { display: flex; flex-wrap: wrap; gap: 16px; }
.card { background: var(--card); border: 1px solid var(--line); border-radius: 10px; padding: 14px; width: 240px; }
.card.wide { width: 100%; }
.title b { display: block; word-break: break-word; } .title small { color: var(--muted); word-break: break-all; }
.title .detail { color: var(--red); margin-top: 4px; word-break: break-word; }
.card.wide .title .detail { color: var(--diff); }
/* Before, Changes, Now: a grid, so the labels share a row and the images always start on the same line. */
.trio { display: grid; grid-template-columns: repeat(3, minmax(0, 300px)); grid-template-rows: auto auto; grid-auto-flow: column; column-gap: 16px; margin-top: 12px; }
.trio figure { display: contents; } .trio figcaption { align-self: end; }
figure { margin: 10px 0 0; } figure img { width: 100%; border: 1px solid var(--line); border-radius: 4px; display: block; background: repeating-conic-gradient(#8881 0 25%, transparent 0 50%) 0 0/16px 16px; }
figcaption { color: var(--muted); font-size: 13px; font-weight: 600; margin-bottom: 6px; min-height: 34px; display: flex; flex-wrap: wrap; align-items: center; gap: 6px 10px; }
.flicker .stack { display: inline-grid; width: 100%; vertical-align: top; } .flicker .stack > * { grid-area: 1 / 1; }
.flicker figcaption .stack { width: auto; } .flicker .before { opacity: 0; }
.flicker.playing .now { animation: show 1.2s infinite; } .flicker.playing .before { animation: hide 1.2s infinite; }
.flicker.playing figcaption .stack span { color: var(--text); }
.flicker button { flex: 1; white-space: nowrap; font: inherit; font-size: 13px; font-weight: 600; line-height: 20px; height: 32px; padding: 0 12px; border-radius: 8px; cursor: pointer;
  border: 1px solid var(--diff); background: var(--diff-bg); color: var(--diff); }
.flicker button:hover { filter: brightness(0.97); }
.flicker.playing button { background: var(--diff); color: var(--card); }
@keyframes show { 0%, 49.9% { opacity: 0; } 50%, 100% { opacity: 1; } }
@keyframes hide { 0%, 49.9% { opacity: 1; } 50%, 100% { opacity: 0; } }
.reason { margin: 12px 0; } .reason code { color: var(--red); word-break: break-word; } .reason p { margin: 4px 0 0; color: var(--muted); }
#unchanged p { color: var(--muted); }
</style></head><body><main>
<header><div class="top"><h1>Darkroom · ${esc(sides.project)}</h1><span class="when">Report from $time</span></div>
<div class="sides">${side("Golden", sides.golden, "Committed", sides.goldenTime)}<div class="arrow">→</div>${side("Changes", sides.current, "Last commit", sides.currentTime)}</div></header>
"""
    }
}
