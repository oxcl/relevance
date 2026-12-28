package pw.digga.relevance.install

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import pw.digga.relevance.BuildConfig
import pw.digga.relevance.data.GitHub
import pw.digga.relevance.data.Prefs
import pw.digga.relevance.data.Problem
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
            one.withLock { if (!BuildConfig.FDROID && id == Installs.SELF) self() else fromStore() }
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Problem) {
            fail(e.message!!)
        } catch (e: IOException) {
            when {
                e.message?.contains("ENOSPC") == true -> fail("There isn't enough free space on the phone.")
                // the connection went away: Android starts the download again when it is back
                isStopped || !byUser && runAttemptCount < 3 -> {
                    Installs.set(id, Progress.Waiting)
                    Result.retry()
                }
                else -> fail("The download broke off. Try again, it goes on where it stopped.")
            }
        } catch (e: RuntimeException) {
            // such as a phone that forbids installs: say so instead of waiting forever
            android.util.Log.w("relevance", e)
            fail("This phone didn't start the install. ${e.message.orEmpty()}".trim())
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
        val file = Downloads(File(applicationContext.cacheDir, "apk")).get(url, token, size, sha256, { Installs.set(id, Progress.Loading(it)) }, { Installs.set(id, Progress.Checking) })
        val wrong = applicationContext.archive(file.path).let { info ->
            when {
                info == null -> "The downloaded file is not a working app."
                info.packageName != pkg -> "The file contains another app (${info.packageName}), so it was not installed."
                signer != null && info.signer() != signer -> "The file is signed with another key than the store's, so it was not installed."
                else -> null
            }
        }
        if (wrong != null) {
            file.delete()
            throw Problem(wrong)
        }
        ensureActive()
        // the file stays: whoever says no to Android's question, or removes the app, doesn't have to download it again
        commit(file, pkg)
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
                // no new task: the question stays on top of this app until it is answered, and can't be left behind
                question.flags = question.flags and Intent.FLAG_ACTIVITY_NEW_TASK.inv()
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
