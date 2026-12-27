package pw.digga.relevance

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.request.crossfade
import pw.digga.relevance.install.CheckWorker
import pw.digga.relevance.install.Notes

class RelevanceApp : Application(), SingletonImageLoader.Factory {
    override fun onCreate() {
        super.onCreate()
        Notes.channels(this)
        CheckWorker.schedule(this)
    }

    override fun newImageLoader(context: PlatformContext) = ImageLoader.Builder(context).crossfade(300).build()
}
