package pw.digga.relevance.data

import java.time.Instant
import kotlinx.serialization.Serializable
import pw.digga.relevance.Plan
import pw.digga.relevance.ui.Look

data class LogLine(val at: Long, val text: String)

/** What a running build reports to the website, which passes it on */
@Serializable data class RelayMessage(val type: String = "", val events: List<RelayEvent> = emptyList())
@Serializable data class RelayEvent(val step: String = "", val t: Long = 0, val line: String? = null, val status: String? = null)

private val STAMP = Regex("^(\\d{4}-\\d\\d-\\d\\dT[\\d:.]+Z)\\s?(.*)$")
private val STEP = Regex("^##\\[group]Run node \\.relevance/engine\\.mjs (\\w+)")
private val NOISE = Regex("^##\\[(endgroup|group)]|^\\s+(APP|GITHUB_TOKEN|RELEVANCE_\\w+|JAVA_HOME\\w*):|^shell: ")

/** GitHub's log of a job, split into the steps of the build. Same rules as in BuildDetail.svelte. */
fun parseLog(text: String): Map<String, List<LogLine>> {
    val out = LinkedHashMap<String, MutableList<LogLine>>()
    var step: String? = null
    for (raw in text.lineSequence()) {
        val m = STAMP.find(raw.removePrefix("\uFEFF"))
        val line = (m?.groupValues?.get(2) ?: raw).removeSuffix("\r")
        val run = STEP.find(line)
        if (run != null) {
            step = run.groupValues[1].takeIf { it != "skipped" && it != "fail" }
            continue
        }
        if (line.startsWith("##[group]Run ")) { step = null; continue }
        val s = step ?: continue
        if (NOISE.containsMatchIn(line)) continue
        val at = m?.let { runCatching { Instant.parse(it.groupValues[1]).toEpochMilli() }.getOrNull() } ?: 0
        out.getOrPut(s) { mutableListOf() } += LogLine(at, line.replace(Regex("^##\\[(error|warning)]"), "! ").replace(Regex("^::warning::"), "! "))
    }
    return out
}

/** The steps a build of an app goes through, for as long as GitHub hasn't listed them. Same as buildSteps in shared/logic.ts. */
fun stepsOf(app: App?, kind: String): List<Pair<String, String>> = when {
    kind == "publish" -> listOf("site" to "Publish to the F-Droid list")
    kind == "updates" -> listOf("check" to "Look for updates")
    app != null && !app.rebuilt -> listOf("plan" to "Plan", "fetch" to "Get the app", "publish" to "Publish", "site" to "Publish to the F-Droid list")
    else -> listOfNotNull(
        "plan" to "Plan", "fetch" to "Get the app",
        if (app == null || app.tool != "none") "patch" to (app?.let { "Patch with ${toolName(it.tool)}" } ?: "Patch") else null,
        if (app == null || !app.customize.name.isNullOrBlank() || !app.customize.packageName.isNullOrBlank() || app.customize.icon != null) "customize" to "Change name and icon" else null,
        "sign" to "Sign", "publish" to "Publish", "site" to "Publish to the F-Droid list",
    )
}

fun toolName(tool: String) = when (tool) { "morphe" -> "Morphe"; "revanced" -> "ReVanced"; "lspatch" -> "LSPatch"; else -> "No patches" }

fun lasted(ms: Long?): String {
    val s = (ms ?: return "") / 1000
    return if (s < 60) "$s s" else if (s < 3600) "${s / 60} min ${s % 60} s" else "${s / 3600} h ${s / 60 % 60} min"
}
fun millis(iso: String?): Long? = iso?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
