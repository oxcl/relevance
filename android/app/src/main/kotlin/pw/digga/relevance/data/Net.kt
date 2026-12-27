package pw.digga.relevance.data

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import pw.digga.relevance.BuildConfig

/** A failure whose message can be shown as it is. */
class Problem(message: String, val code: Int = 0, cause: Throwable? = null) : Exception(message, cause)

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
@Serializable data class Repo(val full_name: String, val topics: List<String> = emptyList(), val default_branch: String = "main", val permissions: Rights = Rights())
@Serializable data class Rights(val push: Boolean = false)
@Serializable data class Ref(val `object`: Sha)
@Serializable data class Sha(val sha: String = "")
@Serializable data class Commit(val sha: String = "", val tree: Sha = Sha())
@Serializable data class Tree(val tree: List<Node> = emptyList())
@Serializable data class Node(val path: String = "", val type: String = "")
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
                throw Problem("No connection to GitHub.", cause = e)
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

    private suspend fun repository(repo: String) = json.decodeFromString<Repo>(text("${Hosts.api}/repos/$repo") ?: throw Problem("$repo can't be reached."))

    /** May this account change the store? */
    suspend fun canEdit(repo: String) = signedIn && repository(repo).permissions.push

    /**
     * Changes relevance.json in one commit, together with the files that belong to it. The change is worked out again
     * from the newest file when something else (a build, the website) was saved in between, so that nothing gets lost.
     */
    suspend fun change(repo: String, message: String, edit: (config: JsonObject, files: List<String>) -> Change): Change {
        val git = "${Hosts.api}/repos/$repo/git"
        val branch = path(repository(repo).default_branch)
        fun gone(): Nothing = throw Problem("Your account can't change $repo.")
        val blobs = HashMap<String, String>()
        repeat(5) { attempt ->
            val parent = json.decodeFromString<Ref>(text("$git/ref/heads/$branch") ?: gone()).`object`.sha
            val tree = json.decodeFromString<Commit>(text("$git/commits/$parent") ?: gone()).tree.sha
            val config = text("${Hosts.api}/repos/$repo/contents/relevance.json?ref=$parent", accept = "application/vnd.github.raw+json") ?: throw Problem("$repo has no relevance.json.")
            val present = json.decodeFromString<Tree>(text("$git/trees/$tree?recursive=1") ?: gone()).tree.filter { it.type == "blob" }.map { it.path }
            val change = edit(json.decodeFromString<JsonObject>(config), present)
            val entries = buildJsonArray {
                fun entry(path: String, key: String, value: JsonPrimitive) = add(buildJsonObject { put("path", path); put("mode", "100644"); put("type", "blob"); put(key, value) })
                entry("relevance.json", "content", JsonPrimitive(print(change.config)))
                for ((name, bytes) in change.files) {
                    if (bytes == null) {
                        if (name in present) entry(name, "sha", JsonNull)
                        continue
                    }
                    val blob = blobs[name] ?: json.decodeFromString<Sha>(post("$git/blobs", buildJsonObject { put("content", Base64.getEncoder().encodeToString(bytes)); put("encoding", "base64") }) ?: gone()).sha.also { blobs[name] = it }
                    entry(name, "sha", JsonPrimitive(blob))
                }
            }
            val next = json.decodeFromString<Sha>(post("$git/trees", buildJsonObject { put("base_tree", tree); put("tree", entries) }) ?: gone()).sha
            val commit = json.decodeFromString<Sha>(post("$git/commits", buildJsonObject { put("message", message); put("tree", next); put("parents", JsonArray(listOf(JsonPrimitive(parent)))) }) ?: gone()).sha
            try {
                post("$git/refs/heads/$branch", buildJsonObject { put("sha", commit); put("force", false) }, "PATCH") ?: gone()
                return change
            } catch (e: Problem) {
                if (e.code != 409 && e.code != 422) throw e
            }
            delay(400L * (attempt + 1))
        }
        throw Problem("The store kept changing while this was saved. Try it again.")
    }

    private suspend fun post(url: String, body: JsonObject, method: String = "POST") = text(url, method = method, body = body.toString())

    /** A list of patches: the built-in ones are the same for everyone, the others are kept in the store. */
    suspend fun index(repo: String, source: PatchSource): PatchIndex? {
        val t = if (source.builtin) text("${Hosts.raw}/${Hosts.OWN_REPO}/index/${source.id}.json", auth = false, accept = "*/*") else file(repo, ".relevance/index/${source.id}.json")
        return t?.let { withContext(Dispatchers.Default) { json.decodeFromString<PatchIndex>(it) } }
    }

    /** What an app's source says about it, read by the website. */
    suspend fun source(o: Origin): SourceInfo = withContext(Dispatchers.IO) {
        fun q(s: String) = java.net.URLEncoder.encode(s, "UTF-8")
        val c = try {
            // the sign-in is only needed to look at GitHub releases
            open("${Hosts.site}/api/source?type=${o.type}&url=${q(o.url)}", token.takeIf { o.type == "github" })
        } catch (e: IOException) {
            throw Problem("No connection to Relevance.")
        }
        try {
            val ok = c.responseCode == 200
            val body = (if (ok) c.inputStream else c.errorStream)?.bufferedReader()?.readText().orEmpty()
            if (!ok) throw Problem(runCatching { json.decodeFromString<JsonObject>(body)["error"]?.jsonPrimitive?.content }.getOrNull() ?: "The app couldn't be looked up (${c.responseCode}).", c.responseCode)
            json.decodeFromString<SourceInfo>(body)
        } catch (e: IOException) {
            throw Problem("The connection to Relevance broke off.")
        } finally {
            c.disconnect()
        }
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
        val branch = repository(repo).default_branch
        val inputs = JsonObject(mapOf("app" to JsonPrimitive(app), "force" to JsonPrimitive("true"), "trigger" to JsonPrimitive("manual")))
        val body = JsonObject(mapOf("ref" to JsonPrimitive(branch), "inputs" to inputs)).toString()
        text("${Hosts.api}/repos/$repo/actions/workflows/relevance-build.yml/dispatches", method = "POST", body = body)
            ?: throw Problem("The build could not be started: your account can't start builds in $repo.")
    }

    /** Renews the store page and the F-Droid list. */
    suspend fun publish(repo: String) {
        text("${Hosts.api}/repos/$repo/actions/workflows/relevance-publish.yml/dispatches", method = "POST", body = buildJsonObject { put("ref", repository(repo).default_branch) }.toString())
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
