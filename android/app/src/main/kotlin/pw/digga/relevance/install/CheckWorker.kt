package pw.digga.relevance.install

import android.content.Context
import android.os.Build
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import pw.digga.relevance.BuildConfig
import pw.digga.relevance.data.GitHub
import pw.digga.relevance.data.Kind
import pw.digga.relevance.data.Prefs
import pw.digga.relevance.data.Problem

/** Looks into the store a few times a day: updates what it may, tells about the rest once. */
class CheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val c = applicationContext
        val prefs = Prefs(c)
        if (!BuildConfig.FDROID) self(prefs)
        val repo = prefs.repo ?: return Result.success()
        val snap = try {
            GitHub(prefs.token).store(repo)
        } catch (e: Problem) {
            // a sign-in that ended would otherwise stop updates without a word
            if (e.code == 401 && "signin" !in prefs.told) {
                Notes.attention(c, "signin", "Sign in again", e.message!!)
                prefs.told += "signin"
            }
            return if (e.code == 0 || e.code >= 500) Result.retry() else Result.success()
        }
        if (prefs.repo != repo) return Result.success()
        prefs.snapshot = snap
        val items = c.items(snap)
        val updates = items.filter { it.kind == Kind.UPDATE }
        // Android installs without a question only what this app installed before
        val (silent, ask) = updates.partition { prefs.autoUpdate && Build.VERSION.SDK_INT >= 31 && it.installed!!.byUs }
        silent.forEach { if (Installs.state.value[it.app.id] == null) Installs.start(c, it.app.id, it.state.current!!.tag, byUser = false) }

        val told = prefs.told - "signin"
        val now = mutableSetOf<String>()
        for (i in ask) now += "update:${i.app.id}:${i.state.current!!.tag}"
        val attention = items.filter { it.state.attention != null && it.app.enabled }
        for (i in attention) now += "attention:${i.app.id}:${i.state.attention!!.at}"
        if (prefs.notify) {
            if (now.any { it.startsWith("update:") && it !in told }) Notes.updates(c, ask.map { it.app.title })
            for (i in attention) if ("attention:${i.app.id}:${i.state.attention!!.at}" !in told) Notes.attention(c, i.app.id, "${i.app.title} needs attention", i.state.attention.message)
        }
        prefs.told = now
        return Result.success()
    }

    /** This app updates itself too, but not while it is being used, because Android closes it for that. */
    private suspend fun self(prefs: Prefs) {
        val tag = try {
            GitHub(null).newerSelf() ?: return
        } catch (e: Problem) {
            return // the next check is a few hours away
        }
        if (Installs.ask != null || Installs.state.value[Installs.SELF] != null) return
        if (prefs.autoUpdate && Build.VERSION.SDK_INT >= 31) Installs.start(applicationContext, Installs.SELF, tag, byUser = false)
        else if (prefs.notify && prefs.toldSelf != tag) {
            Notes.updates(applicationContext, listOf("Relevance"))
            prefs.toldSelf = tag
        }
    }

    companion object {
        fun schedule(c: Context) = WorkManager.getInstance(c).enqueueUniquePeriodicWork(
            "check", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<CheckWorker>(4, TimeUnit.HOURS).setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED)).build(),
        )
    }
}
