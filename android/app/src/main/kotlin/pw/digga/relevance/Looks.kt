package pw.digga.relevance

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import androidx.compose.foundation.layout.size
import androidx.core.graphics.createBitmap
import androidx.lifecycle.viewModelScope
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import java.io.ByteArrayOutputStream
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pw.digga.relevance.data.Config
import pw.digga.relevance.data.Draft
import pw.digga.relevance.data.IconChange
import pw.digga.relevance.data.IconEdit
import pw.digga.relevance.data.Shot
import pw.digga.relevance.install.whole
import pw.digga.relevance.ui.copy
import pw.digga.relevance.ui.drawIcon
import pw.digga.relevance.ui.iconFiles
import pw.digga.relevance.ui.png

data class LookUi(
    val open: Boolean = false,
    val edit: IconEdit = IconEdit(),
    /** What is drawn on: the original icon, or a picture of the user's own */
    val base: Bitmap? = null,
    val own: ByteArray? = null,
    val upload: Boolean = false,
    val drawn: Bitmap? = null,
    val loading: Boolean = true,
) {
    val changed get() = upload || edit != IconEdit()
}

/** The icon while it is being changed. Every change is drawn at once; the draft gets the result on leaving. */
class Looks(private val context: Application, private val model: AppModel) {
    val ui = MutableStateFlow(LookUi())
    private var drawing: Job? = null

    /** The icon on its way into the draft */
    var handing: Job? = null
        private set

    fun close() {
        drawing?.cancel()
        ui.value = LookUi()
    }

    fun open(d: Draft) {
        if (ui.value.open) return
        val was = d.was?.customize?.icon
        val change = d.icon
        val edit = if (change != null) change.edit else was?.edit ?: IconEdit()
        val upload = if (change != null) change.upload else was?.mode == "upload"
        ui.value = LookUi(true, edit, own = change?.base, upload = upload)
        model.viewModelScope.launch {
            val own = change?.base?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
            val base = own ?: if (upload) was?.basePath?.let { load(it) } else original(d)
            ui.update { it.copy(base = base, loading = false) }
            draw(d.title)
            if (base == null) model.say("The original icon couldn't be loaded. Use a picture of your own instead.")
        }
    }

    /** The icon the app has by itself */
    suspend fun original(d: Draft): Bitmap? = d.iconFile?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        ?: (d.iconUrl ?: d.info?.iconUrl)?.let { load(it) }
        ?: withContext(Dispatchers.IO) { runCatching { context.packageManager.getApplicationIcon(d.pkg).whole(512) }.getOrNull() }

    /** An address, or a file of the store */
    private suspend fun load(from: String): Bitmap? {
        val data: Any = if (from.startsWith("http")) from else runCatching { model.hub.bytes(model.ui.value.repo ?: return null, from) }.getOrNull() ?: return null
        val r = SingletonImageLoader.get(context).execute(ImageRequest.Builder(context).data(data).allowHardware(false).size(512).build())
        return (r as? SuccessResult)?.image?.toBitmap()?.copy(Bitmap.Config.ARGB_8888, false)
    }

    fun change(title: String, edit: IconEdit) {
        ui.update { it.copy(edit = edit) }
        draw(title)
    }

    private fun draw(title: String) {
        // while a finger moves a slider only the newest state is worth drawing
        if (drawing?.isActive == true) return
        drawing = model.viewModelScope.launch {
            while (true) {
                val u = ui.value
                val b = withContext(Dispatchers.Default) { drawIcon(context, u.base, u.edit, title) }
                ui.update { it.copy(drawn = b) }
                if (ui.value.edit == u.edit && ui.value.base === u.base) return@launch
            }
        }
    }

    fun picture(from: Uri, title: String) = model.viewModelScope.launch {
        val b = withContext(Dispatchers.IO) { read(from) } ?: return@launch model.say("That picture can't be read.")
        // the middle square of it
        val n = min(b.width, b.height)
        val square = createBitmap(min(n, 1024), min(n, 1024))
        Canvas(square).drawBitmap(b, Rect((b.width - n) / 2, (b.height - n) / 2, (b.width + n) / 2, (b.height + n) / 2), RectF(0f, 0f, square.width.toFloat(), square.height.toFloat()), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        ui.update { it.copy(base = square, own = square.png(), upload = true) }
        draw(title)
    }

    private fun read(from: Uri): Bitmap? = runCatching {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(from)!!.use { BitmapFactory.decodeStream(it, null, size) }
        val o = BitmapFactory.Options().apply { inSampleSize = (maxOf(size.outWidth, size.outHeight) / 2400).coerceAtLeast(1) }
        context.contentResolver.openInputStream(from)!!.use { BitmapFactory.decodeStream(it, null, o) }
    }.getOrNull()

    fun reset(d: Draft) = model.viewModelScope.launch {
        ui.update { it.copy(edit = IconEdit(), own = null, upload = false) }
        val base = original(d)
        ui.update { it.copy(base = base) }
        draw(d.title)
    }

    /** Hands the icon over to the draft. */
    fun done(title: String) {
        val u = ui.value
        val d = model.plan.ui.value.draft ?: return
        val was = d.was?.customize?.icon
        val before = d.icon?.let { it.edit to it.upload } ?: ((was?.edit ?: IconEdit()) to (was?.mode == "upload"))
        if (u.loading || before == (u.edit to u.upload) && u.own === d.icon?.base) return
        if (!u.changed) return model.plan.icon(null)
        handing = model.viewModelScope.launch {
            val files = withContext(Dispatchers.Default) { iconFiles(drawIcon(context, u.base, u.edit, title)) }
            model.plan.icon(IconChange(u.edit, files, u.upload, u.own))
        }
    }

    // ---- screenshots ----

    fun shots(from: List<Uri>) = model.viewModelScope.launch {
        val got = withContext(Dispatchers.IO) {
            from.mapNotNull { uri ->
                val type = when (context.contentResolver.getType(uri)) { "image/png" -> "png"; "image/jpeg" -> "jpg"; "image/webp" -> "webp"; else -> null }
                val bytes = if (type != null) runCatching { context.contentResolver.openInputStream(uri)!!.use { it.readBytes() } }.getOrNull()?.takeIf { it.size < 4 shl 20 } else null
                // other kinds and very large ones become a JPEG
                if (bytes != null) Shot(bytes, type!!) else read(uri)?.let { b -> Shot(ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray(), "jpg") }
            }
        }
        if (got.size < from.size) model.say("Some pictures can't be read.")
        model.plan.shots(got)
    }
}
