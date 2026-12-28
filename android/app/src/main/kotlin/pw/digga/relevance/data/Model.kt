package pw.digga.relevance.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.bouncycastle.asn1.x509.Time

/** The parts of shared/types.ts this app reads. Everything unknown is ignored, so newer stores keep working. */
val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; explicitNulls = false }

@Serializable data class Config(val settings: StoreSettings = StoreSettings(), val apps: List<App> = emptyList(), val patchSources: List<PatchSource> = emptyList())
@Serializable
data class StoreSettings(
    val store: StoreInfo = StoreInfo(), val signing: Signing = Signing(), val notifications: Tell = Tell(), val emailToken: String? = null, val emailHint: String? = null,
)
@Serializable data class StoreInfo(val title: String = "", val description: String = "", val domain: String? = null)
@Serializable data class Signing(val fingerprint: String? = null, val mode: String = "generated", val alias: String = "")

/** Ways the store tells its owner about problems */
@Serializable data class Tell(val email: Boolean = false, val issue: Boolean = false, val inApp: Boolean = true, val fdroid: Boolean = false)

@Serializable
data class App(
    val id: String,
    val name: String = id,
    val packageName: String = "",
    val iconUrl: String? = null,
    val source: AppSource? = null,
    val patchSourceId: String? = null,
    val pin: String? = null,
    val tool: String = "none",
    val patches: List<PatchRef> = emptyList(),
    val customPatches: List<CustomPatch> = emptyList(),
    val customize: Customize = Customize(),
    val listing: Listing = Listing(),
    val enabled: Boolean = true,
    val updatedAt: String = "",
) {
    val title get() = customize.name?.ifBlank { null } ?: name

    /** Rebuilt apps carry the store's key, the others keep their developer's. Same rule as needsRebuild in shared/logic.ts. */
    val rebuilt get() = tool != "none" || !customize.name.isNullOrBlank() || !customize.packageName.isNullOrBlank() || customize.icon != null
}

@Serializable data class AppSource(val type: String = "", val url: String = "", val assetPattern: String? = null, val prerelease: Boolean = false, val uploadedVersion: String? = null)
@Serializable data class PatchRef(val name: String, val options: JsonObject? = null)

/** A patch from a file or a repository of the user's own. For LSPatch the address of a module. */
@Serializable data class CustomPatch(val id: String = "", val name: String = "", val description: String? = null, val url: String = "", val patchNames: List<String>? = null, val enabled: Boolean = true)

@Serializable data class Customize(val name: String? = null, val packageName: String? = null, val icon: IconRef? = null)
@Serializable data class IconRef(val path: String = "", val mode: String = "edit", val basePath: String? = null, val edit: IconEdit? = null)
@Serializable data class Listing(val summary: String = "", val description: String = "", val category: String = "System", val website: String? = null, val screenshots: List<String> = emptyList())

val CATEGORIES = listOf(
    "Connectivity", "Development", "Games", "Graphics", "Internet", "Money", "Multimedia", "Navigation", "Phone & SMS", "Reading", "Science & Education", "Security",
    "Sports & Health", "System", "Theming", "Time", "Writing", "Video & Audio", "Social",
)

/** What was changed about an icon, so that it can be changed again later. Drawn by Art.kt like by iconRender.ts. */
@Serializable data class IconEdit(val hue: Int = 0, val brightness: Int = 0, val saturation: Int = 0, val contrast: Int = 0, val badge: Badge = Badge(), val text: Label = Label())
@Serializable
data class Badge(
    val enabled: Boolean = false, val icon: String = "text:RV", val fg: String = "#ffffff", val bg: String = "#bf6447", val iconBorder: Boolean = false, val iconBorderColor: String = "#36271d",
    val circleBorder: Boolean = true, val circleBorderColor: String = "#ffffff", val corner: String = "tr", val size: Int = 36,
)
@Serializable
data class Label(
    val enabled: Boolean = false, val value: String = "Mod", val fg: String = "#ffffff", val bg: String = "#36271d", val bgEnabled: Boolean = true, val size: Int = 40,
    /** 0 to 8, a grid of three by three */
    val position: Int = 7,
    val textBorder: Boolean = false, val textBorderColor: String = "#36271d", val boxBorder: Boolean = false, val boxBorderColor: String = "#ffffff",
)

@Serializable
data class AppState(
    val appId: String = "",
    val status: String = "never",
    val current: Release? = null,
    val releases: List<Release> = emptyList(),
    val history: List<Build> = emptyList(),
    val attention: Attention? = null,
    val targetVersion: String? = null,
    val latestAvailable: String? = null,
    val sourceCert: Cert? = null,
    val checkedAt: String? = null,
)

@Serializable
data class Release(
    val version: String,
    val versionCode: Long? = null,
    val tag: String = "",
    val date: String = "",
    val size: Long = 0,
    val sha256: String? = null,
    val apk: String = "",
    val url: String = "",
    val patches: List<String> = emptyList(),
    val tool: String = "none",
    val patchVersion: String? = null,
) {
    /** File names are package_code_hash.apk */
    val code get() = versionCode ?: apk.split('_').getOrNull(1)?.toLongOrNull()
}

@Serializable
data class Build(
    val runId: Long = 0,
    val version: String? = null,
    val status: String = "",
    val at: String = "",
    val durationMs: Long? = null,
    val error: String? = null,
)

/** The key the app's own developer signs with, remembered from the first build */
@Serializable data class Cert(val sha256: List<String> = emptyList(), val firstSeen: String = "")

@Serializable data class Attention(val kind: String, val message: String = "", val at: String = "", val details: List<String> = emptyList(), val version: String? = null, val suspect: String? = null)

/** A store as it was last read. Kept on the phone, so that the app opens at once and without a connection. */
@Serializable data class Snapshot(val repo: String, val config: Config, val states: Map<String, AppState>, val at: Long)

data class Installed(val code: Long, val version: String, val signer: String?, val byUs: Boolean)

enum class Kind { UPDATE, CURRENT, MISSING, FOREIGN, UNBUILT }

data class Item(val app: App, val state: AppState, val pkg: String, val installed: Installed?, val kind: Kind)

/** Same rule as finalPackage in shared/store.ts */
fun finalPackage(app: App, state: AppState): String =
    state.current?.apk?.let { Regex("^(.+?)(?:_\\d+_[0-9a-f]+)?\\.apk$").find(it)?.groupValues?.get(1) } ?: app.customize.packageName?.ifBlank { null } ?: app.packageName

fun cleanFingerprint(s: String?) = s?.filter { it.isLetterOrDigit() }?.uppercase()?.ifBlank { null }

fun kindOf(app: App, state: AppState, installed: Installed?, fingerprint: String?): Kind {
    val current = state.current ?: return Kind.UNBUILT
    if (installed == null) return Kind.MISSING
    val expected = cleanFingerprint(fingerprint)
    if (app.rebuilt && expected != null && installed.signer != null && installed.signer != expected) return Kind.FOREIGN
    val code = current.code
    val newer = if (code != null) code > installed.code else current.version != installed.version
    return if (newer) Kind.UPDATE else Kind.CURRENT
}

/** android-v1.2.3 is version code 10203, the same rule as in app/build.gradle.kts */
fun selfCode(tag: String): Int? =
    Regex("^android-v(\\d+)\\.(\\d+)\\.(\\d+)$").find(tag)?.groupValues?.drop(1)?.fold(0) { n, part -> n * 100 + part.toInt() }

private val REPO = Regex("^[\\w.-]+/[\\w.-]+$")
fun isRepo(s: String) = REPO.matches(s) && s.split('/').none { it == "." || it == ".." }

/** Accepts owner/repo, a store page of Relevance, and a GitHub address. */
fun repoFrom(input: String): String? {
    val path = input.trim().removePrefix("https://").removePrefix("http://").removePrefix("relevance://").substringBefore('?').substringBefore('#').trim('/')
    val parts = path.split('/')
    val at = parts.indexOf("store")
    val repo = when {
        at >= 0 -> parts.drop(at + 1).take(2)
        parts[0] == "github.com" -> parts.drop(1).take(2)
        parts.size == 2 -> parts
        else -> emptyList()
    }.joinToString("/")
    return repo.takeIf(::isRepo)
}

/** Downloads may only point at releases of the very repository the store belongs to. */
fun isReleaseUrl(url: String, repo: String): Boolean =
    url.lowercase().startsWith("https://github.com/${repo.lowercase()}/releases/download/") && !url.contains("..") && !url.contains('\\')

/** Tags are "app-version-hash", and "source-app-version" for uploads. "maps" must not take those of "maps-2" along. */
fun isReleaseOf(tag: String, app: String, others: Collection<String>): Boolean {
    val t = tag.removePrefix("source-")
    return t.startsWith("$app-") && others.none { it.startsWith("$app-") && t.startsWith("$it-") }
}
