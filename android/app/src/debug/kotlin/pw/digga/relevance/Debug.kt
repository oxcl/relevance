package pw.digga.relevance

import android.content.Intent
import androidx.lifecycle.viewModelScope
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.launch
import pw.digga.relevance.data.Hosts
import pw.digga.relevance.install.CheckWorker

/** Points a debug build at a test server: am start … --es api http://10.0.2.2:8099 --es raw … --es site … --es uploads … --es signin test */
object Debug {
    fun prepare(intent: Intent, model: AppModel) {
        intent.getStringExtra("api")?.let { Hosts.api = it }
        intent.getStringExtra("site")?.let { Hosts.site = it }
        intent.getStringExtra("raw")?.let { Hosts.raw = it }
        intent.getStringExtra("uploads")?.let { Hosts.uploads = it }
        // the periodic check, a few seconds from now, so that the app can be left first
        if (intent.hasExtra("check")) WorkManager.getInstance(model.getApplication()).enqueue(OneTimeWorkRequestBuilder<CheckWorker>().setInitialDelay(8, TimeUnit.SECONDS).build())
        intent.getStringExtra("signin")?.let { t -> model.viewModelScope.launch { model.signedIn(t) } }
    }
}
