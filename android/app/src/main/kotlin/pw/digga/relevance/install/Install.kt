package pw.digga.relevance.install

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import pw.digga.relevance.data.GitHub
import pw.digga.relevance.data.Prefs
import pw.digga.relevance.data.Problem
import pw.digga.relevance.data.Release
import pw.digga.relevance.data.cleanFingerprint
import pw.digga.relevance.data.finalPackage
import pw.digga.relevance.data.open

sealed interface Progress {
    data object Waiting : Progress
    data class Loading(val part: Float) : Progress
    data object Checking : Progress
    data object Installing : Progress
    /** Android wants the user to confirm. */
    data class Confirm(val intent: Intent) : Progress
    data class Failed(val why: String) : Progress
}

/** What is being installed right now, by app id. */
object Installs {
    const val SELF = "relevance:self"
    val state = MutableStateFlow<Map<String, Progress>>(emptyMap())

    /** Rises whenever an app was installed or removed. */
    val changes = MutableStateFlow(0)

    /** Set while the app is on the screen: it can then show Android's question directly. */
    @Volatile var ask: ((Intent) -> Unit)? = null

    /** Android only reports the end of an install. This shows when it goes on after the user's yes. */
    fun follow(installer: PackageInstaller, session: Int, id: String) {
        installer.registerSessionCallback(object : PackageInstaller.SessionCallback() {
            override fun onCreated(sessionId: Int) {}
            override fun onBadgingChanged(sessionId: Int) {}
            override fun onActiveChanged(sessionId: Int, active: Boolean) {}
            override fun onProgressChanged(sessionId: Int, progress: Float) {
                if (sessionId == session && progress > 0) state.update { if (it[id] is Progress.Confirm) it + (id to Progress.Installing) else it }
            }
            override fun onFinished(sessionId: Int, success: Boolean) {
                if (sessionId != session) return
                installer.unregisterSessionCallback(this)
            }
        }, Handler(Looper.getMainLooper()))
    }

    fun set(id: String, p: Progress?) = state.update { if (p == null) it - id else it + (id to p) }

    fun start(context: Context, id: String, tag: String, byUser: Boolean = true) {
        set(id, Progress.Waiting)
        val work = OneTimeWorkRequestBuilder<InstallWorker>()
            .setInputData(workDataOf("id" to id, "tag" to tag, "byUser" to byUser))
            .setConstraints(Constraints(requiredNetworkType = if (byUser) NetworkType.CONNECTED else NetworkType.UNMETERED))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("install:$id", ExistingWorkPolicy.REPLACE, work)
    }

    fun cancel(context: Context, id: String) {
        WorkManager.getInstance(context).cancelUniqueWork("install:$id")
        set(id, null)
    }
}

private val one = Mutex()

class InstallWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val id = inputData.getString("id")!!
    private val byUser = inputData.getBoolean("byUser", true)

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val n = Notes.progress(applicationContext)
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(Notes.PROGRESS_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else ForegroundInfo(Notes.PROGRESS_ID, n)
    }

    override suspend fun doWork(): Result {
        Installs.set(id, Progress.Waiting)
        // Android only allows this while the app is on the screen; without it the download still runs, just less protected
        if (byUser) runCatching { setForeground(getForegroundInfo()) }
        return try {
            one.withLock { if (id == Installs.SELF) self() else fromStore() }
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Problem) {
            fail(e.message!!)
        } catch (e: IOException) {
            fail(if (e.message?.contains("ENOSPC") == true) "There isn't enough free space on the phone." else "The download broke off. Try it again.")
        }
    }

    private fun fail(why: String): Result {
        Installs.set(id, Progress.Failed(why))
        if (!byUser) Notes.problem(applicationContext, id, why)
        return Result.failure()
    }

    private suspend fun fromStore() {
        val prefs = Prefs(applicationContext)
        val snap = prefs.snapshot ?: throw Problem("The store has to be loaded first.")
        val app = snap.config.apps.find { it.id == id } ?: throw Problem("This app is no longer in the store.")
        val state = snap.states[id]
        val tag = inputData.getString("tag")
        val r = (listOfNotNull(state?.current) + state?.releases.orEmpty()).find { it.tag == tag } ?: throw Problem("This version is no longer in the store.")
        val (url, token) = GitHub(prefs.token).download(snap.repo, r)
        val signer = if (app.rebuilt) cleanFingerprint(snap.config.settings.signing.fingerprint) else null
        load(url, token, r.size, r.sha256, finalPackage(app, state!!), signer)
    }

    private suspend fun self() {
        val r = GitHub(null).own() ?: throw Problem("The new version of Relevance was not found.")
        val a = r.assets.find { it.name == "relevance.apk" } ?: throw Problem("The new version of Relevance has no file yet.")
        load(a.browser_download_url, null, a.size, a.digest?.removePrefix("sha256:"), applicationContext.packageName, applicationContext.installed(applicationContext.packageName)?.signer)
    }

    private suspend fun load(url: String, token: String?, size: Long, sha256: String?, pkg: String, signer: String?) = withContext(Dispatchers.IO) {
        if (sha256 == null && signer == null) throw Problem("This version has neither a checksum nor a known key, so it can't be checked. Build it again.")
        val dir = File(applicationContext.cacheDir, "apk").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, "app.apk")
        try {
            val sum = MessageDigest.getInstance("SHA-256")
            val c = open(url, token, "application/octet-stream")
            if (c.responseCode != 200) throw Problem("GitHub didn't give out the file (${c.responseCode}).")
            val total = c.contentLengthLong.takeIf { it > 0 } ?: size
            var done = 0L
            var shown = -1
            c.inputStream.use { from ->
                file.outputStream().use { to ->
                    val b = ByteArray(1 shl 16)
                    while (true) {
                        ensureActive()
                        val n = from.read(b)
                        if (n < 0) break
                        to.write(b, 0, n)
                        sum.update(b, 0, n)
                        done += n
                        val now = if (total > 0) (done * 200 / total).toInt() else 0
                        if (now != shown) {
                            shown = now
                            Installs.set(id, Progress.Loading((now / 200f).coerceIn(0f, 1f)))
                        }
                    }
                }
            }
            Installs.set(id, Progress.Checking)
            val got = sum.digest().joinToString("") { "%02x".format(it) }
            if (sha256 != null && !got.equals(sha256, ignoreCase = true)) throw Problem("The downloaded file isn't the one the store published, so it was not installed.")
            val info = applicationContext.archive(file.path) ?: throw Problem("The downloaded file is not a working app.")
            if (info.packageName != pkg) throw Problem("The file contains another app (${info.packageName}), so it was not installed.")
            if (signer != null && info.signer() != signer) throw Problem("The file is signed with another key than the store's, so it was not installed.")
            commit(file, pkg)
        } finally {
            file.delete()
        }
    }

    private fun commit(file: File, pkg: String) {
        val installer = applicationContext.packageManager.packageInstaller
        // leftovers of installs that were never confirmed
        installer.mySessions.filter { it.appPackageName == pkg }.forEach { runCatching { installer.abandonSession(it.sessionId) } }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(pkg)
            setSize(file.length())
            setInstallReason(PackageManager.INSTALL_REASON_USER)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            if (Build.VERSION.SDK_INT >= 33) setPackageSource(PackageInstaller.PACKAGE_SOURCE_STORE)
        }
        val session = installer.createSession(params)
        Installs.follow(installer, session, id)
        installer.openSession(session).use { s ->
            s.openWrite("app", 0, file.length()).use { to ->
                file.inputStream().use { it.copyTo(to, 1 shl 16) }
                s.fsync(to)
            }
            Installs.set(id, Progress.Installing)
            val back = Intent(applicationContext, InstallReceiver::class.java).setAction("installed").putExtra("id", id)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            s.commit(PendingIntent.getBroadcast(applicationContext, session, back, flags).intentSender)
        }
    }
}

/** Android's answer to an install. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("id") ?: return
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val question = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                question.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                Installs.set(id, Progress.Confirm(question))
                Installs.ask?.invoke(question) ?: Notes.confirm(context, id, question)
            }
            PackageInstaller.STATUS_SUCCESS -> {
                Installs.set(id, null)
                Installs.changes.update { it + 1 }
                Notes.done(context, id)
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> Installs.set(id, null) // the user said no
            else -> {
                val detail = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
                Installs.set(
                    id,
                    Progress.Failed(
                        when {
                            status == PackageInstaller.STATUS_FAILURE_STORAGE -> "There isn't enough free space on the phone."
                            "VERSION_DOWNGRADE" in detail -> "A newer version is installed. Android only goes back to an older one after you remove the app."
                            status == PackageInstaller.STATUS_FAILURE_CONFLICT || "UPDATE_INCOMPATIBLE" in detail -> "The installed app is signed with another key. Remove it first, then install this one."
                            status == PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "This version doesn't run on this phone."
                            status == PackageInstaller.STATUS_FAILURE_BLOCKED -> "This phone blocked the install."
                            else -> "Android refused the install. $detail".trim()
                        },
                    ),
                )
            }
        }
    }
}
