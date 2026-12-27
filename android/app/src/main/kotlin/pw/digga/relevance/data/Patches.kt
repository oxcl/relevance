package pw.digga.relevance.data

import java.text.Normalizer
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

// What can be patched, and how a choice becomes a change of relevance.json. The rules are those of shared/logic.ts,
// shared/sources.ts and shared/companions.ts.

@Serializable data class PatchIndex(val name: String = "", val version: String = "", val patches: List<Patch> = emptyList())

@Serializable
data class Patch(
    val name: String,
    val description: String? = null,
    val default: Boolean = true,
    /** null or empty: works with any app */
    val packages: List<Compat>? = null,
    val options: List<Option> = emptyList(),
) {
    val universal get() = packages.isNullOrEmpty()
    fun fits(pkg: String) = packages.orEmpty().any { it.packageName == pkg }

    /** App versions the patch supports, null when it takes any */
    fun versions(pkg: String): List<String>? = if (universal) null else packages!!.find { it.packageName == pkg }.let { c -> if (c == null) emptyList() else c.versions?.ifEmpty { null } }
}

@Serializable data class Compat(val packageName: String, val name: String? = null, val versions: List<String>? = null)

@Serializable
data class Option(
    val key: String,
    val title: String? = null,
    val description: String? = null,
    val required: Boolean = false,
    val type: String? = null,
    val default: JsonElement? = null,
    val values: Map<String, JsonElement>? = null,
) {
    enum class Kind { CHOICE, SWITCH, NUMBER, LIST, TEXT }

    val kind: Kind get() {
        val t = type.orEmpty().lowercase()
        return when {
            !values.isNullOrEmpty() -> Kind.CHOICE
            "bool" in t -> Kind.SWITCH
            "list" in t || "array" in t -> Kind.LIST
            listOf("int", "long", "float", "double").any { it in t } -> Kind.NUMBER
            else -> Kind.TEXT
        }
    }
}

/** Where patches come from: one of the built-in lists, or one the user added on the website. */
@Serializable data class PatchSource(val id: String, val tool: String, val name: String = id, val builtin: Boolean = false)

val BUILTIN = listOf(
    PatchSource("morphe", "morphe", "Morphe", true),
    PatchSource("revanced", "revanced", "ReVanced", true),
    PatchSource("lsposed", "lspatch", "LSPatch", true),
)

/** An app that at least one patch was made for. */
data class Patchable(val pkg: String, val name: String, val counts: Map<String, Int>, val installed: Boolean = false) {
    val total get() = counts.values.sum()
}

private val PLAIN = setOf("android", "app", "apps", "mobile", "client", "main", "free", "lite", "frontpage", "katana", "phone")

/** A readable name for apps the lists only know by their package: com.instagram.android becomes Instagram. */
fun nameFrom(pkg: String): String {
    val parts = pkg.split('.').drop(1).ifEmpty { listOf(pkg) }
    return (parts.lastOrNull { it.lowercase() !in PLAIN } ?: parts.last()).replace('_', ' ').replaceFirstChar { it.uppercase() }
}

/** Parts of Android itself can't be downloaded and replaced. */
private fun system(pkg: String) = '.' !in pkg || pkg.startsWith("com.android.") && pkg != "com.android.chrome" && pkg != "com.android.vending"

fun patchable(lists: List<Pair<PatchSource, PatchIndex>>, installed: Map<String, String>): List<Patchable> {
    val names = HashMap<String, String>()
    val counts = HashMap<String, MutableMap<String, Int>>()
    for ((source, index) in lists) for (p in index.patches) for (c in p.packages.orEmpty()) {
        if (system(c.packageName)) continue
        c.name?.let { names.putIfAbsent(c.packageName, it) }
        counts.getOrPut(c.packageName) { sortedMapOf() }.merge(source.id, 1, Int::plus)
    }
    // Xposed modules count last: there are many of them, for apps that few people use
    fun weight(c: Map<String, Int>) = c.entries.sumOf { (id, n) -> if (id == "lsposed") n else n * 100 }
    return counts.map { (pkg, c) -> Patchable(pkg, installed[pkg] ?: names[pkg] ?: nameFrom(pkg), c, pkg in installed) }
        .sortedWith(compareByDescending<Patchable> { weight(it.counts) }.thenBy { it.name.lowercase() })
}

fun compareVersions(a: String, b: String): Int {
    fun parts(s: String) = s.removePrefix("v").removePrefix("V").split(Regex("[^0-9A-Za-z]+")).filter { it.isNotEmpty() }
    val x = parts(a)
    val y = parts(b)
    for (i in 0 until maxOf(x.size, y.size)) {
        val p = x.getOrNull(i) ?: return -1
        val q = y.getOrNull(i) ?: return 1
        val m = p.toBigIntegerOrNull()
        val n = q.toBigIntegerOrNull()
        val d = if (m != null && n != null) m.compareTo(n) else if ((m != null) != (n != null)) (if (m != null) 1 else -1) else p.compareTo(q)
        if (d != 0) return d
    }
    return 0
}

fun newestFirst(v: Collection<String>): List<String> = v.distinct().sortedWith { a, b -> compareVersions(b, a) }

/** These paint over the icon, so they aren't chosen for the user. */
private const val BRANDING = "Custom branding"
val Patch.recommended get() = default && name != BRANDING

/** Names are only unique per app, and sometimes only their capitals change. */
fun PatchIndex.find(name: String, pkg: String): Patch? {
    val same = patches.filter { it.name == name }.ifEmpty { patches.filter { it.name.equals(name, true) } }
    return same.find { it.fits(pkg) } ?: same.find { it.universal }
}

/** What a patch that is gone is called now, where that is known. */
fun PatchIndex.renamed(name: String, pkg: String): String? = if (name == "GmsCore support" && find(name, pkg) == null) find("MicroG support", pkg)?.name else null

/** The version a build will take. `clash`: the patches have none in common. */
data class Target(val version: String?, val supported: List<String>?, val clash: Boolean = false)

fun target(index: PatchIndex?, pkg: String, chosen: Collection<String>, available: List<String>?, pin: String?): Target {
    if (pin != null) return Target(pin, null)
    var common: List<String>? = null
    for (name in chosen) {
        val v = index?.find(name, pkg)?.versions(pkg) ?: continue
        common = common?.filter { it in v } ?: v
    }
    if (common == null) return Target(available?.let(::newestFirst)?.firstOrNull(), null)
    if (common.isEmpty()) return Target(null, emptyList(), true)
    val sorted = newestFirst(common)
    return Target(sorted.find { available == null || it in available } ?: sorted[0], sorted)
}

// ------------------------------------------------------------------ sources

/** What /api/source says about an app */
@Serializable
data class SourceInfo(
    val packageName: String? = null,
    val name: String? = null,
    val summary: String? = null,
    val description: String? = null,
    val iconUrl: String? = null,
    val website: String? = null,
    val latest: String? = null,
    val versions: List<String>? = null,
    val screenshots: List<String> = emptyList(),
    val assets: List<SourceFile> = emptyList(),
)
@Serializable data class SourceFile(val name: String, val url: String, val size: Long = 0)

data class Origin(val type: String, val url: String, val pattern: String? = null)

private val PACKAGE = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")
fun isPackage(s: String) = PACKAGE.matches(s)
fun apkpure(pkg: String) = Origin("apkpure", "https://apkpure.com/app/$pkg")

/** A pasted link, or the package name of an app. Null when it is neither. */
fun originFrom(input: String): Origin? {
    val s = input.trim()
    if (isPackage(s)) return apkpure(s)
    val m = Regex("^(?:https?://)?(?:www\\.)?([\\w-]+(?:\\.[\\w-]+)+)(/\\S*)$", RegexOption.IGNORE_CASE).find(s) ?: return null
    val (host, path) = m.destructured
    val url = "https://$host$path"
    val h = host.lowercase()
    return when {
        // Google Play gives nobody the file, but the link names the app
        h == "play.google.com" -> Regex("[?&]id=([\\w.]+)").find(path)?.groupValues?.get(1)?.takeIf(::isPackage)?.let(::apkpure)
        h == "apkpure.com" || h == "apkpure.net" || h.endsWith(".apkpure.com") || h.endsWith(".apkpure.net") -> Origin("apkpure", url).takeIf { path.split('/', '?').any(::isPackage) }
        h == "f-droid.org" -> Origin("fdroid", url).takeIf { "/packages/" in path }
        h == "github.com" && !path.substringBefore('?').endsWith(".apk", true) -> path.trim('/').split('/').takeIf { it.size >= 2 }?.let { Origin("github", "https://github.com/${it[0]}/${it[1].removeSuffix(".git")}") }
        else -> Origin("url", url).takeIf { path.substringBefore('?').endsWith(".apk", true) }
    }
}

/** The file of a release that suits most phones */
fun bestAsset(names: List<String>, repo: String): String? {
    val words = repo.replace(Regex("([a-z])([A-Z])"), "$1 $2").lowercase().split(Regex("[^a-z0-9]+")).filter { it.length >= 3 }.toSet()
    fun score(n: String): Double {
        val l = n.lowercase()
        var s = words.count { it in l } * 2.0
        if ("universal" in l) s += 1
        if ("arm64" in l) s += .5
        if (Regex("x86|armeabi|debug|unsigned").containsMatchIn(l)) s -= 2
        if (Regex("-hw\\b|huawei").containsMatchIn(l)) s -= 1
        return s
    }
    return names.filter { it.endsWith(".apk", true) }.maxByOrNull(::score)
}

/** Finds the same file in later releases: the version in its name may change. The build reads this as JavaScript. */
fun assetPattern(name: String): String =
    "^" + name.replace(Regex("[.*+?^\${}()|\\[\\]\\\\]")) { "\\" + it.value }.replace(Regex("v?\\d{3,}|v?\\d+(\\\\\\.\\d+)+")) { "[\\w.]+" } + "$"

// ------------------------------------------------------------------ what the user has chosen

/** An app while it is being added or changed. Nothing of it is saved before the user says so. */
data class Draft(
    /** Set when an app of the store is being changed */
    val id: String? = null,
    val pkg: String,
    val name: String,
    /** The name the app gets on the phone, when it isn't its own */
    val rename: String = "",
    val iconUrl: String? = null,
    /** An icon read from the APK, for sources that show none */
    val iconFile: ByteArray? = null,
    val origin: Origin,
    val info: SourceInfo? = null,
    val source: PatchSource? = null,
    /** Patches by name, each with the options that were set */
    val chosen: Map<String, JsonObject> = emptyMap(),
    /** Patches from files of the user's own, which only the website can change */
    val own: Int = 0,
    val pin: String? = null,
    val companion: Boolean = true,
) {
    val tool get() = source?.tool ?: "none"
    val title get() = rename.ifBlank { name }
}

/** The app that patched Google apps need for their sign-in */
data class Companion(val id: String, val name: String, val pkg: String, val origin: Origin, val icon: String, val summary: String)

private val MICROG = Companion(
    "microg-re", "MicroG-RE", "app.morphe.android.gms", Origin("github", "https://github.com/MorpheApp/MicroG-RE", "^microg-[\\w.]+\\.apk$"),
    "https://relevance.digga.pw/companions/microg-re.png", "Morphe's MicroG build, so patched Google apps can sign in.",
)
private val GMSCORE = Companion(
    "revanced-gmscore", "ReVanced GmsCore", "app.revanced.android.gms", Origin("github", "https://github.com/ReVanced/GmsCore", "^app\\.revanced\\.android\\.gms-[\\w.]+-signed\\.apk$"),
    "https://raw.githubusercontent.com/ReVanced/GmsCore/main/play-services-core/src/main/res/mipmap-xxxhdpi/ic_app.png", "ReVanced's MicroG build, so patched Google apps can sign in.",
)

/** Null when it isn't needed, or when the store already has it. */
fun missingCompanion(tool: String, chosen: Collection<String>, apps: List<App>): Companion? {
    if ("GmsCore support" !in chosen && "MicroG support" !in chosen) return null
    val c = when (tool) { "morphe" -> MICROG; "revanced" -> GMSCORE; else -> return null }
    return c.takeIf { apps.none { a -> (a.customize.packageName?.ifBlank { null } ?: a.packageName) == c.pkg || a.source?.url == c.origin.url } }
}

// ------------------------------------------------------------------ relevance.json

/** Written like the website does, so that a change shows only what changed. */
@OptIn(ExperimentalSerializationApi::class)
private val pretty = Json { prettyPrint = true; prettyPrintIndent = "  " }
fun print(config: JsonObject) = pretty.encodeToString(JsonObject.serializer(), config) + "\n"

fun slug(s: String): String =
    Normalizer.normalize(s.lowercase(), Normalizer.Form.NFKD).replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40).ifEmpty { "app" }

private fun now() = Instant.now().truncatedTo(ChronoUnit.MILLIS).toString()
private fun JsonObject.apps() = (this["apps"] as? JsonArray).orEmpty().map { it.jsonObject }
private val JsonObject.id get() = this["id"]?.jsonPrimitive?.contentOrNull
private fun JsonObject.with(vararg changes: Pair<String, JsonElement?>): JsonObject = JsonObject(LinkedHashMap(this).apply { for ((k, v) in changes) if (v == null) remove(k) else put(k, v) })
private fun freeId(wanted: String, taken: Set<String?>) = generateSequence(1) { it + 1 }.map { if (it == 1) wanted else "$wanted-$it" }.first { it !in taken }

private fun Origin.json() = buildJsonObject {
    put("type", type)
    put("url", url)
    if (pattern != null) put("assetPattern", pattern)
}

private fun Draft.patches() = JsonArray(chosen.map { (name, options) -> buildJsonObject { put("name", name); if (options.isNotEmpty()) put("options", options) } })

private fun paragraphs(text: String) = if ('<' in text) text else "<p>" + text.replace(Regex("\n\n+"), "</p><p>").replace("\n", "<br>") + "</p>"

private fun Companion.app(id: String) = buildJsonObject {
    put("id", id)
    put("name", name)
    put("packageName", pkg)
    put("iconUrl", icon)
    put("source", origin.json())
    put("tool", "none")
    put("patches", JsonArray(emptyList()))
    put("customPatches", JsonArray(emptyList()))
    put("pin", JsonNull)
    put("customize", JsonObject(emptyMap()))
    put("listing", listing(summary, "<p>$summary</p>", origin.url, emptyList()))
    put("enabled", true)
    put("createdAt", now())
    put("updatedAt", now())
}

private fun listing(summary: String, description: String, website: String, screenshots: List<String>) = buildJsonObject {
    put("summary", summary)
    put("description", description)
    put("category", "System")
    put("website", website)
    put("screenshots", JsonArray(screenshots.map(::JsonPrimitive)))
}

/** A changed relevance.json, the ids to build, and files that go with it (null deletes one). */
class Change(val config: JsonObject, val build: List<String> = emptyList(), val files: Map<String, ByteArray?> = emptyMap())

/** Puts a draft into the store. Works on the raw file, because this app doesn't know everything that is in it. */
fun save(config: JsonObject, d: Draft, companion: Companion?): Change {
    val apps = config.apps()
    val ids = apps.map { it.id }.toMutableSet()
    val files = mutableMapOf<String, ByteArray?>()
    val chosen = arrayOf<Pair<String, JsonElement?>>(
        "tool" to JsonPrimitive(d.tool),
        "patchSourceId" to d.source?.let { JsonPrimitive(it.id) },
        "patches" to d.patches(),
        "pin" to (d.pin?.let(::JsonPrimitive) ?: JsonNull),
        "updatedAt" to JsonPrimitive(now()),
    )
    val name = d.rename.trim().takeIf { it.isNotEmpty() && it != d.name }?.let(::JsonPrimitive)
    val id: String
    val list: List<JsonObject>
    if (d.id != null) {
        id = d.id
        if (id !in ids) throw Problem("This app is no longer in the store.")
        list = apps.map { a ->
            if (a.id != id) return@map a
            val custom = (a["customize"] as? JsonObject ?: JsonObject(emptyMap())).with("name" to name)
            val other = a["tool"]?.jsonPrimitive?.contentOrNull != d.tool
            a.with(*chosen, "customize" to custom, *(if (other) arrayOf("customPatches" to JsonArray(emptyList())) else emptyArray()))
        }
    } else {
        id = freeId(slug(d.title), ids)
        ids += id
        val icon = d.iconFile?.let { ".relevance/apps/$id/source-icon.png".also { p -> files[p] = d.iconFile } } ?: d.iconUrl
        val app = buildJsonObject {
            put("id", id)
            put("name", d.name)
            put("packageName", d.pkg)
            if (icon != null) put("iconUrl", icon)
            put("source", d.origin.json())
            put("tool", d.tool)
            put("patches", JsonArray(emptyList()))
            put("customPatches", JsonArray(emptyList()))
            put("customize", if (name == null) JsonObject(emptyMap()) else JsonObject(mapOf("name" to name)))
            put("listing", listing(d.info?.summary.orEmpty().take(80), d.info?.description?.let(::paragraphs).orEmpty(), d.info?.website.orEmpty(), d.info?.screenshots.orEmpty().take(8)))
            put("enabled", true)
            put("createdAt", now())
        }
        list = apps + app.with(*chosen)
    }
    val extra = companion?.let { it.app(freeId(it.id, ids)) }
    return Change(config.with("apps" to JsonArray(list + listOfNotNull(extra))), listOfNotNull(extra?.id, id), files)
}

fun remove(config: JsonObject, id: String, files: List<String>): Change =
    Change(config.with("apps" to JsonArray(config.apps().filter { it.id != id })), files = files.associateWith { null })

/** An app of the store as a draft, with the options of its patches. */
fun draftOf(app: App, sources: List<PatchSource>): Draft = Draft(
    id = app.id, pkg = app.packageName, name = app.name, rename = app.customize.name.orEmpty(), iconUrl = app.iconUrl,
    origin = app.source?.let { Origin(it.type, it.url, it.assetPattern) } ?: apkpure(app.packageName),
    source = sources.find { it.id == app.patchSourceId && it.tool == app.tool } ?: BUILTIN.find { it.tool == app.tool },
    chosen = app.patches.associate { it.name to (it.options ?: JsonObject(emptyMap())) },
    own = app.customPatches.count { it.enabled }, pin = app.pin?.ifBlank { null },
)
