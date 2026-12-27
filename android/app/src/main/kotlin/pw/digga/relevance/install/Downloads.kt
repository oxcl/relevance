package pw.digga.relevance.install

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import pw.digga.relevance.data.Problem
import pw.digga.relevance.data.open

/**
 * Keeps downloaded apps, so the same version is never downloaded twice, and goes on with a download that broke off.
 * It lies in the cache folder: Android empties it when space gets tight.
 */
class Downloads(private val dir: File, private val limit: Long = 1L shl 30) {
    private fun name(key: String) = sha(key.byteInputStream()).take(40)

    /** The file for [url]; [onPart] hears how much is there. With a [sha256] the file is checked every time, also a kept one. */
    suspend fun get(url: String, token: String?, size: Long, sha256: String?, onPart: (Float) -> Unit, onCheck: () -> Unit): File {
        dir.mkdirs()
        val name = name(sha256?.lowercase() ?: "$url $size")
        val file = File(dir, "$name.apk")
        val part = File(dir, "$name.part")
        if (file.exists()) {
            onCheck()
            if (if (sha256 != null) sha(file.inputStream()).equals(sha256, true) else size <= 0 || file.length() == size) {
                file.setLastModified(System.currentTimeMillis())
                return file
            }
            file.delete()
        }
        // without a checksum nothing would notice two halves that don't belong together
        if (sha256 == null) part.delete()
        makeRoom(size - part.length(), part)
        val resumed = part.length() > 0
        load(url, token, size, part, onPart)
        onCheck()
        if (sha256 != null && !sha(part.inputStream()).equals(sha256, true)) {
            part.delete()
            if (resumed) {
                load(url, token, size, part, onPart)
                onCheck()
            }
            if (!resumed || !sha(part.inputStream()).equals(sha256, true)) {
                part.delete()
                throw Problem("The downloaded file isn't the one the store published, so it was not installed.")
            }
        }
        if (!part.renameTo(file)) throw IOException("rename")
        return file
    }

    private suspend fun load(url: String, token: String?, size: Long, part: File, onPart: (Float) -> Unit) {
        val have = part.length()
        // all of it is there, only the check is missing
        if (have > 0 && have == size) return
        val c = open(url, token, "application/octet-stream", from = have)
        try {
            if (c.responseCode == 416 && have > 0) {
                part.delete()
                return load(url, token, size, part, onPart)
            }
            if (c.responseCode != 200 && c.responseCode != 206) throw Problem("GitHub didn't give out the file (${c.responseCode}).")
            val goesOn = c.responseCode == 206 && have > 0
            var done = if (goesOn) have else 0L
            val total = c.contentLengthLong.takeIf { it > 0 }?.plus(done) ?: size
            var shown = -1
            c.inputStream.use { from ->
                FileOutputStream(part, goesOn).use { to ->
                    val b = ByteArray(1 shl 16)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = from.read(b)
                        if (n < 0) break
                        to.write(b, 0, n)
                        done += n
                        val now = if (total > 0) (done * 200 / total).toInt() else 0
                        if (now != shown) {
                            shown = now
                            onPart((now / 200f).coerceIn(0f, 1f))
                        }
                    }
                }
            }
            // some connections end early without an error
            if (total > 0 && done < total) throw IOException("The download ended early")
        } finally {
            c.disconnect()
        }
    }

    /** Lets go of the files that weren't used for the longest time. */
    private fun makeRoom(need: Long, keep: File) {
        val files = dir.listFiles().orEmpty().filter { it != keep }.sortedBy { it.lastModified() }.toMutableList()
        while (files.isNotEmpty() && (files.sumOf { it.length() } + keep.length() + need > limit || dir.usableSpace < need * 2 + (50L shl 20))) files.removeAt(0).delete()
    }

    private fun sha(from: java.io.InputStream): String {
        val sum = MessageDigest.getInstance("SHA-256")
        from.use { val b = ByteArray(1 shl 16); while (true) { val n = it.read(b); if (n < 0) break; sum.update(b, 0, n) } }
        return sum.digest().joinToString("") { "%02x".format(it) }
    }
}
