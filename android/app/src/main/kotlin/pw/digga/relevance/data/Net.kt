package pw.digga.relevance.data

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import pw.digga.relevance.BuildConfig

/** A failure whose message can be shown as it is. */
class Problem(message: String, val code: Int = 0) : Exception(message)

object Hosts {
    // a debug build can be pointed at a test server
    var api = "https://api.github.com"
    var raw = "https://raw.githubusercontent.com"
    var site = "https://relevance.digga.pw"
    const val OWN_REPO = "oxcl/relevance"
}

/** Opens an address and follows redirects itself, so that the token never reaches another host. */
fun open(address: String, token: String? = null, accept: String? = null, method: String = "GET", body: String? = null, type: String = "application/json"): HttpURLConnection {
    var url = URL(address)
    val first = url.host
    repeat(6) {
        if (!BuildConfig.DEBUG && url.protocol != "https") throw Problem("An address without encryption was refused.")
        val c = url.openConnection() as HttpURLConnection
        c.instanceFollowRedirects = false
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        c.requestMethod = method
        c.setRequestProperty("User-Agent", "Relevance-Android/${BuildConfig.VERSION_NAME}")
        accept?.let { a -> c.setRequestProperty("Accept", a) }
        if (token != null && url.host == first) c.setRequestProperty("Authorization", "Bearer $token")
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", type)
            c.outputStream.use { o -> o.write(body.toByteArray()) }
        }
        val code = c.responseCode
        if (code !in 301..308 || code == 304) return c
        val to = c.getHeaderField("Location") ?: return c
        c.disconnect()
        url = URL(url, to)
    }
    throw Problem("Too many redirects.")
}

@Serializable data class User(val login: String, val avatar_url: String = "")
@Serializable data class Repo(val full_name: String, val topics: List<String> = emptyList(), val default_branch: String = "main")
@Serializable data class Runs(val workflow_runs: List<Run> = emptyList())
@Serializable
data class Run(val id: Long, val display_title: String = "", val status: String = "", val conclusion: String? = null, val created_at: String = "") {
    val appId get() = Regex("^Build (\\S+)").find(display_title)?.groupValues?.get(1)
    val running get() = status != "completed"
}
@Serializable data class Jobs(val jobs: List<Job> = emptyList())
@Serializable data class Job(val steps: List<Step> = emptyList())
@Serializable
data class Step(val name: String = "", val status: String = "") {
    /** Steps that matter carry their id in the name: "Patch [patch]" */
    val real get() = Regex("\\[\\w+]\\s*$").containsMatchIn(name)
    val title get() = name.replace(Regex("\\s*\\[\\w+]\\s*$"), "")
}
@Serializable data class GhRelease(val tag_name: String = "", val assets: List<Asset> = emptyList(), val draft: Boolean = false)
@Serializable data class Asset(val name: String = "", val url: String = "", val browser_download_url: String = "", val size: Long = 0, val digest: String? = null)

class GitHub(private val token: String?) {
    val signedIn get() = token != null

    private suspend fun text(url: String, auth: Boolean = true, accept: String = "application/vnd.github+json", method: String = "GET", body: String? = null): String? =
        withContext(Dispatchers.IO) {
            val c = try {
                open(url, if (auth) token else null, accept, method, body)
            } catch (e: IOException) {
                throw Problem("No connection to GitHub.")
            }
            try {
                when (val code = c.responseCode) {
                    in 200..299 -> c.inputStream.bufferedReader().readText()
                    404 -> null
                    401 -> throw Problem("GitHub no longer accepts your sign-in. Sign in again in the settings.", 401)
                    403, 429 -> throw Problem(
                        if (c.getHeaderField("x-ratelimit-remaining") == "0") "GitHub's request limit is used up. It resets within the hour." else "GitHub refused the request ($code).", code,
                    )
                    else -> throw Problem("GitHub answered with an error ($code).", code)
                }
            } catch (e: IOException) {
                throw Problem("The connection to GitHub broke off.")
            } finally {
                c.disconnect()
            }
        }

    private fun path(p: String) = p.split('/').joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

    /** A file of the repository. Without a sign-in only public repositories can be read. */
    suspend fun file(repo: String, path: String): String? =
        if (signedIn) text("${Hosts.api}/repos/$repo/contents/${path(path)}", accept = "application/vnd.github.raw+json")
        else text("${Hosts.raw}/$repo/HEAD/${path(path)}", auth = false, accept = "*/*")

    suspend fun store(repo: String): Snapshot = coroutineScope {
        val config = json.decodeFromString<Config>(
            file(repo, "relevance.json") ?: throw Problem(if (signedIn) "$repo is not a Relevance store, or your account can't read it." else "No store found at $repo. If it is private, sign in first.", 404),
        )
        val states = config.apps.map { a -> async { a.id to (file(repo, ".relevance/state/${a.id}.json")?.let { json.decodeFromString<AppState>(it) } ?: AppState(a.id)) } }.awaitAll().toMap()
        Snapshot(repo, config, states, System.currentTimeMillis())
    }

    suspend fun me(): User = json.decodeFromString(text("${Hosts.api}/user") ?: throw Problem("GitHub didn't say who you are."))

    /** The user's own repositories that hold a store. */
    suspend fun stores(): List<Repo> {
        val out = mutableListOf<Repo>()
        for (page in 1..5) {
            val list = json.decodeFromString<List<Repo>>(text("${Hosts.api}/user/repos?per_page=100&sort=pushed&affiliation=owner&page=$page") ?: break)
            out += list
            if (list.size < 100) break
        }
        return out.filter { "relevance-apps" in it.topics }
    }

    suspend fun builds(repo: String): List<Run> =
        text("${Hosts.api}/repos/$repo/actions/workflows/relevance-build.yml/runs?per_page=20")?.let { json.decodeFromString<Runs>(it).workflow_runs } ?: emptyList()

    suspend fun steps(repo: String, run: Long): List<Step> =
        text("${Hosts.api}/repos/$repo/actions/runs/$run/jobs?per_page=50")?.let { json.decodeFromString<Jobs>(it).jobs.flatMap { j -> j.steps }.filter { s -> s.real } } ?: emptyList()

    suspend fun build(repo: String, app: String) {
        val branch = json.decodeFromString<Repo>(text("${Hosts.api}/repos/$repo") ?: throw Problem("$repo can't be reached.")).default_branch
        val inputs = JsonObject(mapOf("app" to JsonPrimitive(app), "force" to JsonPrimitive("true"), "trigger" to JsonPrimitive("manual")))
        val body = JsonObject(mapOf("ref" to JsonPrimitive(branch), "inputs" to inputs)).toString()
        text("${Hosts.api}/repos/$repo/actions/workflows/relevance-build.yml/dispatches", method = "POST", body = body)
            ?: throw Problem("The build could not be started: your account can't start builds in $repo.")
    }

    /** Where to get the file of a release, and whether that needs the sign-in (private repositories). */
    suspend fun download(repo: String, r: Release): Pair<String, String?> {
        if (!isReleaseUrl(r.url, repo)) throw Problem("The download address of this version doesn't belong to the store, so it was refused.")
        if (!signedIn) return r.url to null
        val found = text("${Hosts.api}/repos/$repo/releases/tags/${path(r.tag)}")?.let { json.decodeFromString<GhRelease>(it) }?.assets?.find { it.name == r.apk }
            ?: throw Problem("GitHub no longer has the file of this version.")
        return found.url to token
    }

    /** The newest release of this app itself. */
    /** Its tag, when it is newer than the app that is running. */
    suspend fun newerSelf(): String? = own()?.takeIf { !it.draft && (selfCode(it.tag_name) ?: 0) > BuildConfig.VERSION_CODE }?.tag_name

    suspend fun own(): GhRelease? = text("${Hosts.api}/repos/${Hosts.OWN_REPO}/releases/latest", auth = false)?.let { json.decodeFromString(it) }
}

object SignIn {
    /** Exchanges the code from the browser for a token. Only works with the verifier this app made. */
    suspend fun finish(code: String, seal: String, verifier: String): String = withContext(Dispatchers.IO) {
        val body = JsonObject(mapOf("code" to JsonPrimitive(code), "seal" to JsonPrimitive(seal), "verifier" to JsonPrimitive(verifier))).toString()
        val c = try {
            open("${Hosts.site}/api/auth/app", method = "POST", body = body)
        } catch (e: IOException) {
            throw Problem("No connection to Relevance.")
        }
        try {
            if (c.responseCode != 200) throw Problem("GitHub didn't complete the sign-in. Try it again.")
            json.decodeFromString<JsonObject>(c.inputStream.bufferedReader().readText())["token"]!!.jsonPrimitive.content
        } catch (e: IOException) {
            throw Problem("The connection to Relevance broke off.")
        } finally {
            c.disconnect()
        }
    }
}
