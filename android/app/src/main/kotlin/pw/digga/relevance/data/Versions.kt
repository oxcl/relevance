package pw.digga.relevance.data

import java.time.LocalDate

// Trying other versions of an app after a failed build. The same rules as at the end of shared/logic.ts.

/** What became of a version. `fit` of `of` patches fitted, when that was the trouble. */
data class Tried(val version: String, val ok: Boolean, val fit: Int? = null, val of: Int? = null)

private val NOT_APPLIED = Regex("^(\\d+) of (\\d+) patches were not applied")

/** By the newest build of each version */
fun triedVersions(history: List<Build>): List<Tried> = history.sortedByDescending { it.at }.filter { !it.version.isNullOrBlank() && it.status in setOf("success", "ok", "failure") }.distinctBy { it.version }.map { b ->
    val ok = b.status != "failure"
    val m = if (ok) null else NOT_APPLIED.find(b.error.orEmpty())
    val of = m?.groupValues?.get(2)?.toIntOrNull()
    Tried(b.version!!, ok, m?.groupValues?.get(1)?.toIntOrNull()?.let { n -> of?.minus(n) }, of)
}

/** Does a failed build look like the patches and the version don't go together? The engine says so since 1.6.4. */
val Attention.versionSuspected get() = kind == "build-failed" && if (suspect != null) suspect == "version" else details.any { "patches were not applied" in it }

fun day(iso: String?): LocalDate? = iso?.take(10)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

/**
 * The version to try next. Patches are made with an app that is out at that time, so the search starts at the newest
 * version from before the patches and goes back about a week with every failure. One that worked beats every guess.
 */
fun guessVersion(versions: List<String>, dates: Map<String, String>, releasedAt: String?, tried: List<Tried>): String? {
    val sorted = newestFirst(versions)
    val worked = tried.filter { it.ok }.map { it.version }.toSet()
    sorted.find { it in worked }?.let { return it }
    val failed = tried.map { it.version }.toSet()
    val at = sorted.associateWith { day(dates[it]) }
    val from = day(releasedAt)
    if (from != null && at.values.any { it != null && it <= from }) {
        val limit = sorted.filter { it in failed }.mapNotNull { at[it] }.filter { it <= from }.minOrNull()?.minusDays(7) ?: from
        return sorted.find { v -> v !in failed && at[v]?.let { it <= limit } == true }
    }
    val lowest = sorted.lastOrNull { it in failed }
    return sorted.find { it !in failed && (lowest == null || compareVersions(it, lowest) < 0) }
}

/** The versions an app can be built from, newest first, and when the patches came out */
data class Choices(val versions: List<String>, val dates: Map<String, String>, val patches: String?, val guess: String?)

fun choices(app: App, info: SourceInfo, index: PatchIndex?, tried: List<Tried>): Choices {
    val all = info.versions.orEmpty()
    // patches that name their versions leave only those
    val fits = index?.let { target(it, app.packageName, app.patches.map { p -> p.name }, null, null).supported }?.filter { it in all }
    val versions = newestFirst(if (fits.isNullOrEmpty()) all else fits)
    return Choices(versions, info.dates, index?.releasedAt, guessVersion(versions, info.dates, index?.releasedAt, tried))
}
