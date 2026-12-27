package pw.digga.relevance
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import java.io.File
class FakePicker : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val create = intent.action == Intent.ACTION_CREATE_DOCUMENT
        val f = if (create) File(filesDir, "saved-" + intent.getStringExtra(Intent.EXTRA_TITLE)) else {
            val image = "IMAGES" in intent.action!! || intent.type?.startsWith("image") == true
            val zip = File(filesDir, "saved-relevance-signing-key.zip")
            if (!image && intent.type == "*/*" && !(intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.any { "android" in it } ?: false)) zip
            else if (image) File(filesDir, "pic.png").also { o -> val bmp = android.graphics.Bitmap.createBitmap(300, 200, android.graphics.Bitmap.Config.ARGB_8888); bmp.eraseColor(0xff3377cc.toInt()); o.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 90, it) } }
            else File(applicationInfo.sourceDir)
        }
        android.util.Log.i("FakePicker", "${intent.action} ${intent.type} -> $f")
        setResult(RESULT_OK, Intent().setData(Uri.fromFile(f)))
        finish()
    }
}
