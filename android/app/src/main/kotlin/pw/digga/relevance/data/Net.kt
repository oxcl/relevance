package pw.digga.relevance.data

import androidx.compose.foundation.layout.size
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import pw.digga.relevance.BuildConfig

/** A failure whose message can be shown as it is. */
class Problem(message: String, val code: Int = 0, cause: Throwable? = null) : Exception(message, cause)

object Hosts {
    // a debug build can be pointed at a test server
    var api = "https://api.github.com"
    var raw = "https://raw.githubusercontent.com"
    var uploads = "https://uploads.github.com"
    var site = "https://relevance.digga.pw"
    /** Where the sign-in, app sources and live logs come from, unless the user runs a server of their own */
    const val SITE = "https://relevance.digga.pw"
    const val OWN_REPO = "oxcl/relevance"
}

/** Opens an address and follows redirects itself, so that the token never reaches another host. */
fun open(address: String, token: String? = null, accept: String? = null, method: String = "GET", body: String? = null, type: String = "application/json", file: File? = null, from: Long = 0, onSent: (Long) -> Unit = {}): HttpURLConnection {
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
        if (from > 0) c.setRequestProperty("Range", "bytes=$from-")
        accept?.let { a -> c.setRequestProperty("Accept", a) }
        if (token != null && url.host == first) c.setRequestProperty("Authorization", "Bearer $token")
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", type)
            c.outputStream.use { o -> o.write(body.toByteArray()) }
        } else if (file != null) {
            c.doOutput = true
            c.readTimeout = 120_000
            c.setRequestProperty("Content-Type", type)
            c.setFixedLengthStreamingMode(file.length())
            c.outputStream.use { o ->
                val part = ByteArray(1 shl 16)
                var n = 0L
                file.inputStream().use { i -> while (true) { val r = i.read(part); if (r < 0) break; o.write(part, 0, r); n += r; onSent(n) } }
            }
        }
        val code = c.responseCode
        if (code !in 301..308 || code == 304) return c
        val to = c.getHeaderField("Location") ?: return c
        c.disconnect()
        url = URL(url, to)
    }
    throw Problem("Too many redirects.")
}

@Serializable data class User(val login: String, val avatar_url: String = "", val name: String? = null)
@Serializable data class Repo(val full_name: String, val topics: List<String> = emptyList(), val default_branch: String = "main", val permissions: Rights = Rights(), val private: Boolean = false, val html_url: String = "") {
    val name get() = full_name.substringAfter('/')
}
@Serializable data class Rights(val push: Boolean = false, val admin: Boolean = false)
@Serializable data class Ref(val `object`: Sha)
@Serializable data class Sha(val sha: String = "")
@Serializable data class Commit(val sha: String = "", val tree: Sha = Sha())
@Serializable data class Tree(val tree: List<Node> = emptyList())
@Serializable data class Node(val path: String = "", val type: String = "", val sha: String = "")
@Serializable data class Runs(val workflow_runs: List<Run> = emptyList())
@Serializable
data class Run(
    val id: Long, val display_title: String = "", val status: String = "", val conclusion: String? = null, val created_at: String = "",
    val path: String = "", val event: String = "", val html_url: String = "", val updated_at: String = "", val run_started_at: String? = null,
) {
    val appId get() = Regex("^Build (\\S+)").find(display_title)?.groupValues?.get(1)
    val running get() = status != "completed"
    val kind get() = when { "relevance-build" in path -> "build"; "relevance-publish" in path -> "publish"; "relevance-update" in path -> "updates"; else -> "other" }
}
@Serializable data class Jobs(val jobs: List<Job> = emptyList())
@Serializable data class Job(val id: Long = 0, val status: String = "", val steps: List<Step> = emptyList())
@Serializable
data class Step(val name: String = "", val status: String = "", val conclusion: String? = null, val started_at: String? = null, val completed_at: String? = null) {
    /** Steps that matter carry their id in the name: "Patch [patch]" */
    val id get() = Regex("\\[(\\w+)]\\s*$").find(name)?.groupValues?.get(1)
    val real get() = id != null
    val title get() = name.replace(Regex("\\s*\\[\\w+]\\s*$"), "")
}
@Serializable data class GhRelease(val id: Long = 0, val tag_name: String = "", val assets: List<Asset> = emptyList(), val draft: Boolean = false)
@Serializable data class Topics(val names: List<String> = emptyList())
@Serializable data class Page(val html_url: String? = null)
@Serializable data class PublicKey(val key: String, val key_id: String)
@Serializable data class Secrets(val secrets: List<Named> = emptyList())
@Serializable data class Named(val name: String = "")
@Serializable data class Artifacts(val artifacts: List<Artifact> = emptyList())
@Serializable data class Artifact(val id: Long = 0, val expired: Boolean = false)

/** What a repository needs so that GitHub can build in it */
@Serializable data class Engine(val version: String = "", val files: Map<String, String> = emptyMap(), val readme: String = "")
@Serializable data class Config0(val email: Boolean = false, val engineVersion: String = "")
@Serializable data class EmailToken(val token: String, val hint: String = "")

@Serializable data class Asset(val name: String = "", val url: String = "", val browser_download_url: String = "", val size: Long = 0, val digest: String? = null)

const val STORE_TOPIC = "relevance-apps"
const val BUILD = "relevance-build.yml"
const val PUBLISH = "relevance-publish.yml"
const val UPDATE = "relevance-update.yml"

private val SOCKETS by lazy { OkHttpClient.Builder().pingInterval(25, TimeUnit.SECONDS).build() }

/** What the user reads when GitHub took the sign-in back */
const val ENDED = "GitHub no longer accepts your sign-in. Sign in again to go on."
private val RETRIES = listOf(1_000L, 3_000L)

class GitHub(private val token: String?) {
    val signedIn get() = token != null

    /**
     * GitHub now and then refuses a sign-in that is fine, so one refusal says nothing. A refused request did nothing, so it can be sent again.
     * The sign-in has ended only when GitHub keeps refusing, also to say whose it is.
     */
    private suspend fun text(url: String, auth: Boolean = true, accept: String = "application/vnd.github+json", method: String = "GET", body: String? = null): String? {
        for (wait in RETRIES) try {
            return once(url, auth, accept, method, body)
        } catch (e: Problem) {
            if (e.code != 401 || !auth || token == null) throw e
            delay(wait)
        }
        try {
            return once(url, auth, accept, method, body)
        } catch (e: Problem) {
            if (e.code != 401 || !auth || token == null) throw e
            val ended = try { once("${Hosts.api}/user"); false } catch (u: Problem) { u.code == 401 }
            throw if (ended) Problem(ENDED, 401) else Problem("GitHub refused the request for a moment. Try again.")
        }
    }

    private suspend fun once(url: String, auth: Boolean = true, accept: String = "application/vnd.github+json", method: String = "GET", body: String? = null): String? =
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
                    401 -> throw Problem(ENDED, 401)
                    403, 429 -> throw Problem(
                        if (c.getHeaderField("x-ratelimit-remaining") == "0") "GitHub's request limit is used up. It resets within the hour." else "GitHub refused the request ($code).", code,
                    )
                    else -> throw Problem(said(c) ?: "GitHub answered with an error ($code).", code)
                }
            } catch (e: IOException) {
                throw Problem("The connection to GitHub broke off.")
            } finally {
                c.disconnect()
            }
        }

    /** GitHub explains what is wrong with a request, for example that a name is taken. */
    private fun said(c: HttpURLConnection) = runCatching {
        val o = json.decodeFromString<JsonObject>(c.errorStream.bufferedReader().readText())
        val more = (o["errors"] as? JsonArray)?.firstNotNullOfOrNull { ((it as? JsonObject)?.get("message") as? JsonPrimitive)?.contentOrNull }
        "GitHub: " + (more ?: o["message"]!!.jsonPrimitive.content)
    }.getOrNull()

    private fun path(p: String) = p.split('/').joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

    /** A file of the repository. Without a sign-in only public repositories can be read. */
    suspend fun file(repo: String, path: String): String? =
        if (signedIn) text("${Hosts.api}/repos/$repo/contents/${path(path)}", accept = "application/vnd.github.raw+json")
        else text("${Hosts.raw}/$repo/HEAD/${path(path)}", auth = false, accept = "*/*")

    /** A picture of the repository */
    suspend fun bytes(repo: String, path: String): ByteArray? = withContext(Dispatchers.IO) {
        val c = if (signedIn) open("${Hosts.api}/repos/$repo/contents/${path(path)}", token, "application/vnd.github.raw+json") else open("${Hosts.raw}/$repo/HEAD/${path(path)}")
        try { if (c.responseCode == 200) c.inputStream.readBytes() else null } finally { c.disconnect() }
    }

    suspend fun store(repo: String): Snapshot = coroutineScope {
        val config = json.decodeFromString<Config>(
            file(repo, "relevance.json") ?: throw Problem(if (signedIn) "$repo is not a Relevance store, or your account can't read it." else "No store found at $repo. If it is private, sign in first.", 404),
        )
        val states = config.apps.map { a -> async { a.id to (file(repo, ".relevance/state/${a.id}.json")?.let { json.decodeFromString<AppState>(it) } ?: AppState(a.id)) } }.awaitAll().toMap()
        Snapshot(repo, config, states, System.currentTimeMillis())
    }

    private suspend fun repository(repo: String) = json.decodeFromString<Repo>(text("${Hosts.api}/repos/$repo") ?: throw Problem("$repo can't be reached."))

    /** What GitHub says about the repository, null without a sign-in: whether it is private, and whether this account may change it */
    suspend fun about(repo: String): Repo? = if (signedIn) repository(repo) else null

    /**
     * Changes relevance.json in one commit, together with the files that belong to it. The change is worked out again
     * from the newest file when something else (a build, the website) was saved in between, so that nothing gets lost.
     */
    suspend fun change(repo: String, message: String, fresh: Boolean = false, edit: (config: JsonObject, files: List<String>) -> Change): Change {
        val git = "${Hosts.api}/repos/$repo/git"
        val branch = path(repository(repo).default_branch)
        fun gone(): Nothing = throw Problem("Your account can't change $repo.")
        val blobs = HashMap<String, String>()
        repeat(5) { attempt ->
            val parent = json.decodeFromString<Ref>(text("$git/ref/heads/$branch") ?: gone()).`object`.sha
            val tree = json.decodeFromString<Commit>(text("$git/commits/$parent") ?: gone()).tree.sha
            val config = text("${Hosts.api}/repos/$repo/contents/relevance.json?ref=$parent", accept = "application/vnd.github.raw+json") ?: if (fresh) "{}" else throw Problem("$repo has no relevance.json.")
            val present = json.decodeFromString<Tree>(text("$git/trees/$tree?recursive=1") ?: gone()).tree.filter { it.type == "blob" }.associate { it.path to it.sha }
            val old = json.decodeFromString<JsonObject>(config)
            val change = edit(old, present.keys.toList())
            val entries = buildJsonArray {
                fun entry(path: String, key: String, value: JsonPrimitive) = add(buildJsonObject { put("path", path); put("mode", "100644"); put("type", "blob"); put(key, value) })
                if (change.config != old) entry("relevance.json", "content", JsonPrimitive(print(change.config)))
                for ((to, from) in change.copies) present[from]?.let { entry(to, "sha", JsonPrimitive(it)) }
                for ((name, bytes) in change.files) {
                    if (bytes == null) {
                        if (name in present) entry(name, "sha", JsonNull)
                        continue
                    }
                    val blob = blobs[name] ?: json.decodeFromString<Sha>(post("$git/blobs", buildJsonObject { put("content", Base64.getEncoder().encodeToString(bytes)); put("encoding", "base64") }) ?: gone()).sha.also { blobs[name] = it }
                    entry(name, "sha", JsonPrimitive(blob))
                }
            }
            if (entries.isEmpty()) return change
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
    suspend fun source(o: Origin, dates: Boolean = false): SourceInfo {
        fun q(s: String) = java.net.URLEncoder.encode(s, "UTF-8")
        // the sign-in is only needed to look at GitHub releases
        return json.decodeFromString(site("/api/source?type=${o.type}&url=${q(o.url)}" + (if (o.prerelease) "&prerelease=1" else "") + if (dates) "&dates=1" else "", o.type == "github"))
    }

    private suspend fun site(path: String, auth: Boolean, body: JsonObject? = null, method: String = if (body != null) "POST" else "GET", at: String = Hosts.site): String = withContext(Dispatchers.IO) {
        try {
            val c = open(at + path, token.takeIf { auth }, method = method, body = body?.toString())
            try {
                val ok = c.responseCode == 200
                val text = (if (ok) c.inputStream else c.errorStream)?.bufferedReader()?.readText().orEmpty()
                if (!ok) throw Problem(runCatching { json.decodeFromString<JsonObject>(text)["error"]?.jsonPrimitive?.content }.getOrNull() ?: "Relevance answered with an error (${c.responseCode}).", c.responseCode)
                text
            } finally {
                c.disconnect()
            }
        } catch (e: IOException) {
            throw Problem("No connection to Relevance.")
        }
    }

    suspend fun server(): Config0 = json.decodeFromString(site("/api/config", false))
    /** Whether a Relevance server answers there. Nothing about the user is sent. */
    suspend fun serves(at: String) = json.decodeFromString<Config0>(site("/api/config", false, at = at)).engineVersion.isNotEmpty()
    suspend fun engine(repo: String): Engine = json.decodeFromString(site("/api/engine?repo=$repo", false))

    /** Lets the server write to the verified address of the GitHub account about this store. */
    suspend fun email(repo: String): EmailToken = json.decodeFromString(site("/api/email/token", true, buildJsonObject { put("repo", repo) }))

    /** Takes the access to GitHub away from Relevance, everywhere. */
    suspend fun revoke() { runCatching { site("/api/auth/revoke", true, method = "POST") } }

    // ---- the repository itself ----

    suspend fun repositories(): List<Repo> {
        val out = mutableListOf<Repo>()
        for (page in 1..5) {
            val list = json.decodeFromString<List<Repo>>(text("${Hosts.api}/user/repos?per_page=100&sort=pushed&affiliation=owner&page=$page") ?: break)
            out += list
            if (list.size < 100) break
        }
        return out
    }

    suspend fun create(name: String, private: Boolean): Repo = json.decodeFromString(
        post("${Hosts.api}/user/repos", buildJsonObject {
            put("name", name); put("private", private); put("auto_init", true); put("description", "My apps — built and published with Relevance"); put("has_wiki", false); put("has_projects", false)
        }) ?: throw Problem("GitHub didn't create the repository."),
    )

    /** The topic is how the website and this app find a user's store. */
    suspend fun mark(repo: String) {
        val names = text("${Hosts.api}/repos/$repo/topics")?.let { json.decodeFromString<Topics>(it).names }.orEmpty()
        post("${Hosts.api}/repos/$repo/topics", buildJsonObject { put("names", JsonArray((names + listOf(STORE_TOPIC, "f-droid", "android")).distinct().map(::JsonPrimitive))) }, "PUT")
    }

    suspend fun visibility(repo: String, private: Boolean) { post("${Hosts.api}/repos/$repo", buildJsonObject { put("private", private) }, "PATCH") ?: throw Problem("Your account can't change $repo.") }

    suspend fun secret(repo: String, name: String, value: String) {
        val key = json.decodeFromString<PublicKey>(text("${Hosts.api}/repos/$repo/actions/secrets/public-key") ?: throw Problem("Your account can't change the secrets of $repo."))
        val sealed = seal(value.toByteArray(), Base64.getDecoder().decode(key.key))
        post("${Hosts.api}/repos/$repo/actions/secrets/$name", buildJsonObject { put("encrypted_value", Base64.getEncoder().encodeToString(sealed)); put("key_id", key.key_id) }, "PUT") ?: throw Problem("The key couldn't be stored in $repo.")
    }

    suspend fun secrets(repo: String): List<String> = text("${Hosts.api}/repos/$repo/actions/secrets?per_page=100")?.let { json.decodeFromString<Secrets>(it).secrets.map { s -> s.name } }.orEmpty()

    /** Turns on GitHub Pages, which serves the F-Droid repository. */
    suspend fun pages(repo: String): String? {
        val how = buildJsonObject { put("build_type", "workflow") }
        try {
            return post("${Hosts.api}/repos/$repo/pages", how)?.let { json.decodeFromString<Page>(it).html_url }
        } catch (e: Problem) {
            if (e.code != 409) throw e
        }
        runCatching { post("${Hosts.api}/repos/$repo/pages", how, "PUT") }
        return pagesUrl(repo)
    }

    suspend fun pagesUrl(repo: String): String? = text("${Hosts.api}/repos/$repo/pages")?.let { json.decodeFromString<Page>(it).html_url }?.trimEnd('/')
    suspend fun domain(repo: String, name: String) { post("${Hosts.api}/repos/$repo/pages", buildJsonObject { put("cname", name) }, "PUT") }

    /** Does the F-Droid repository answer already? */
    suspend fun fdroidAnswers(pages: String): Boolean = withContext(Dispatchers.IO) {
        runCatching { open("$pages/fdroid/repo/index-v1.json?t=${System.currentTimeMillis()}").run { try { responseCode == 200 } finally { disconnect() } } }.getOrDefault(false)
    }

    // ---- releases ----

    /** Puts an APK from the phone into a release of the store, where the build gets it. Returns its address. */
    suspend fun upload(repo: String, tag: String, title: String, name: String, file: File, onPart: (Float) -> Unit): String {
        val found = text("${Hosts.api}/repos/$repo/releases/tags/${path(tag)}") ?: post("${Hosts.api}/repos/$repo/releases", buildJsonObject {
            put("tag_name", tag); put("name", title); put("body", "Uploaded to Relevance as a build source. Not a published build."); put("prerelease", true); put("make_latest", "false")
        }) ?: throw Problem("Your account can't add files to $repo.")
        val release = json.decodeFromString<GhRelease>(found)
        // the same version again replaces the old file
        release.assets.find { it.name == name }?.let { text(it.url, method = "DELETE") }
        return withContext(Dispatchers.IO) {
            try {
                val c = open("${Hosts.uploads}/repos/$repo/releases/${release.id}/assets?name=${path(name)}", token, "application/vnd.github+json", "POST", type = "application/vnd.android.package-archive", file = file) { onPart(it.toFloat() / file.length()) }
                try {
                    if (c.responseCode !in 200..299) throw Problem(said(c) ?: "The upload failed (${c.responseCode}).", c.responseCode)
                    json.decodeFromString<Asset>(c.inputStream.bufferedReader().readText()).browser_download_url
                } finally {
                    c.disconnect()
                }
            } catch (e: IOException) {
                throw Problem("The upload broke off.")
            }
        }
    }

    /** Deletes every release of an app, together with their tags. `others` are the apps that stay. */
    suspend fun deleteReleases(repo: String, app: String, others: List<String>) {
        val own = mutableListOf<GhRelease>()
        for (page in 1..10) {
            val list = json.decodeFromString<List<GhRelease>>(text("${Hosts.api}/repos/$repo/releases?per_page=100&page=$page") ?: break)
            own += list.filter { isReleaseOf(it.tag_name, app, others) }
            if (list.size < 100) break
        }
        for (r in own) {
            text("${Hosts.api}/repos/$repo/releases/${r.id}", method = "DELETE")
            runCatching { text("${Hosts.api}/repos/$repo/git/refs/tags/${path(r.tag_name)}", method = "DELETE") }
        }
    }

    // ---- builds ----

    /** What a build writes, while it writes it. Comes from the website, because GitHub only shows logs afterwards. */
    fun live(repo: String, run: Long): Flow<RelayMessage> = callbackFlow {
        val address = Hosts.site.replaceFirst("http", "ws") + "/api/relay/subscribe?repo=$repo&run=$run"
        val socket = SOCKETS.newWebSocket(Request.Builder().url(address).header("Sec-WebSocket-Protocol", "relevance, $token").build(), object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching { json.decodeFromString<RelayMessage>(text) }.onSuccess { trySend(it) }
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { close(IOException("closed")) }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { close(IOException("failed")) }
        })
        awaitClose { socket.cancel() }
    }.buffer(Channel.UNLIMITED).retryWhen { e, n -> (e is IOException && n < 200).also { if (it) delay(4000) } }.catch { }

    suspend fun runs(repo: String, workflow: String? = null, count: Int = 40): List<Run> =
        text("${Hosts.api}/repos/$repo/actions/${if (workflow != null) "workflows/$workflow/" else ""}runs?per_page=$count")?.let { json.decodeFromString<Runs>(it).workflow_runs }.orEmpty()
    suspend fun run(repo: String, id: Long): Run = json.decodeFromString(text("${Hosts.api}/repos/$repo/actions/runs/$id") ?: throw Problem("GitHub no longer has this build."))
    suspend fun jobs(repo: String, run: Long): List<Job> = text("${Hosts.api}/repos/$repo/actions/runs/$run/jobs?per_page=50")?.let { json.decodeFromString<Jobs>(it).jobs }.orEmpty()
    suspend fun log(repo: String, job: Long): String? = text("${Hosts.api}/repos/$repo/actions/jobs/$job/logs")
    suspend fun cancel(repo: String, run: Long) { post("${Hosts.api}/repos/$repo/actions/runs/$run/cancel", JsonObject(emptyMap())) }

    /** Everything GitHub Pages serves of the store, as a ZIP file. */
    suspend fun export(repo: String, to: java.io.OutputStream) = withContext(Dispatchers.IO) {
        val a = text("${Hosts.api}/repos/$repo/actions/artifacts?per_page=20&name=github-pages")?.let { json.decodeFromString<Artifacts>(it).artifacts }?.find { !it.expired } ?: throw Problem("Nothing has been published yet. Build an app first.")
        try {
            val c = open("${Hosts.api}/repos/$repo/actions/artifacts/${a.id}/zip", token)
            try {
                if (c.responseCode != 200) throw Problem("GitHub didn't give out the file (${c.responseCode}).")
                c.inputStream.use { it.copyTo(to) }
            } finally {
                c.disconnect()
            }
        } catch (e: IOException) {
            throw Problem("The download broke off.")
        }
    }

    suspend fun me(): User = json.decodeFromString(text("${Hosts.api}/user") ?: throw Problem("GitHub didn't say who you are."))

    /** The user's own repositories that hold a store. */
    suspend fun stores(): List<Repo> = repositories().filter { STORE_TOPIC in it.topics }

    suspend fun builds(repo: String): List<Run> = runs(repo, BUILD, 20)

    suspend fun steps(repo: String, run: Long): List<Step> =
        jobs(repo, run).flatMap { it.steps }.filter { it.real }

    private suspend fun start(repo: String, workflow: String, vararg inputs: Pair<String, String>) {
        val body = buildJsonObject {
            put("ref", repository(repo).default_branch)
            if (inputs.isNotEmpty()) put("inputs", JsonObject(inputs.associate { (k, v) -> k to JsonPrimitive(v) }))
        }
        post("${Hosts.api}/repos/$repo/actions/workflows/$workflow/dispatches", body) ?: throw Problem("GitHub didn't start it: your account can't start builds in $repo.")
    }

    suspend fun build(repo: String, app: String) = start(repo, BUILD, "app" to app, "force" to "true", "trigger" to "manual")

    /** Renews the store page and the F-Droid list. */
    suspend fun publish(repo: String) = start(repo, PUBLISH)

    /** Looks for new versions, of one app or of all, and reads the user's own lists of patches again. */
    suspend fun check(repo: String, app: String = "") = start(repo, UPDATE, "app" to app)

    /** Where to get the file of a release, and whether that needs the sign-in (private repositories). */
    suspend fun download(repo: String, r: Release): Pair<String, String?> {
        if (!isReleaseUrl(r.url, repo)) throw Problem("The download address of this version doesn't belong to the store, so it was refused.")
        if (!signedIn) return r.url to null
        val found = text("${Hosts.api}/repos/$repo/releases/tags/${path(r.tag)}")?.let { json.decodeFromString<GhRelease>(it) }?.assets?.find { it.name == r.apk }
            ?: throw Problem("GitHub no longer has the file of this version.")
        return found.url to token
    }

    /** The tag of the newest release of this app, when it is newer than the app that is running. */
    suspend fun newerSelf(): String? = if (BuildConfig.FDROID) null else own()?.takeIf { !it.draft && (selfCode(it.tag_name) ?: 0) > BuildConfig.VERSION_CODE }?.tag_name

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
