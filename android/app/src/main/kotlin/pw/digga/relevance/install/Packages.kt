package pw.digga.relevance.install

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toBitmap
import java.security.MessageDigest
import pw.digga.relevance.data.App
import pw.digga.relevance.data.AppState
import pw.digga.relevance.data.Installed
import pw.digga.relevance.data.Item
import pw.digga.relevance.data.Snapshot
import pw.digga.relevance.data.finalPackage
import pw.digga.relevance.data.kindOf

@Suppress("DEPRECATION")
private val SIGNERS = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

/** SHA-256 of the certificate an app is signed with */
@Suppress("DEPRECATION")
fun PackageInfo.signer(): String? {
    val s = if (Build.VERSION.SDK_INT >= 28) signingInfo?.apkContentsSigners else signatures
    return s?.singleOrNull()?.let { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).joinToString("") { b -> "%02X".format(b) } }
}

@Suppress("DEPRECATION")
val PackageInfo.code: Long get() = if (Build.VERSION.SDK_INT >= 28) longVersionCode else versionCode.toLong()

fun Context.installed(pkg: String): Installed? = try {
    val i = packageManager.getPackageInfo(pkg, SIGNERS)
    val by = runCatching {
        if (Build.VERSION.SDK_INT >= 30) packageManager.getInstallSourceInfo(pkg).installingPackageName
        else @Suppress("DEPRECATION") packageManager.getInstallerPackageName(pkg)
    }.getOrNull()
    Installed(i.code, i.versionName ?: "", i.signer(), by == packageName)
} catch (e: PackageManager.NameNotFoundException) {
    null
}

fun Context.archive(path: String): PackageInfo? = packageManager.getPackageArchiveInfo(path, SIGNERS)

fun Context.item(app: App, state: AppState, fingerprint: String?): Item {
    val pkg = finalPackage(app, state)
    val installed = installed(pkg)
    return Item(app, state, pkg, installed, kindOf(app, state, installed, fingerprint))
}

fun Context.items(s: Snapshot): List<Item> =
    s.config.apps.map { item(it, s.states[it.id] ?: AppState(it.id), s.config.settings.signing.fingerprint) }

/** An app's own icon without the phone's mask, because it gets this app's shape. */
fun Drawable.whole(size: Int = 192): Bitmap {
    if (this !is AdaptiveIconDrawable) return toBitmap(size, size)
    val edge = size / 4 // the layers are 108 wide, of which 72 are shown
    return createBitmap(size, size).also { b ->
        val canvas = Canvas(b)
        for (layer in listOfNotNull(background, foreground)) {
            layer.setBounds(-edge, -edge, size + edge, size + edge)
            layer.draw(canvas)
        }
    }
}
