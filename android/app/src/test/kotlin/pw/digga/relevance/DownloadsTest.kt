package pw.digga.relevance

import java.io.File
import java.io.IOException
import java.net.ServerSocket
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.concurrent.thread
import kotlin.random.Random
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.digga.relevance.data.Problem
import pw.digga.relevance.install.Downloads

class DownloadsTest {
    private val app = Random(1).nextBytes(400_000)
    private val dir = Files.createTempDirectory("downloads").toFile()
    private val asked = mutableListOf<String?>()
    /** What the server gives out, and after how many bytes it hangs up */
    @Volatile private var body = app
    @Volatile private var hangUp = Int.MAX_VALUE
    private val server = ServerSocket(0).also { s ->
        thread(isDaemon = true) {
            while (true) {
                val c = runCatching { s.accept() }.getOrNull() ?: break
                c.use {
                    val lines = generateSequence(c.getInputStream().bufferedReader()::readLine).takeWhile { it.isNotEmpty() }.toList()
                    val range = lines.find { it.startsWith("Range:") }?.substringAfter("bytes=")
                    asked += range
                    val from = range?.removeSuffix("-")?.toInt() ?: 0
                    val o = c.getOutputStream()
                    val head = if (from > 0) "206 Partial Content\r\nContent-Range: bytes $from-${body.size - 1}/${body.size}" else "200 OK"
                    o.write("HTTP/1.1 $head\r\nContent-Length: ${body.size - from}\r\nConnection: close\r\n\r\n".toByteArray())
                    o.write(body, from, minOf(body.size - from, hangUp))
                    o.flush()
                }
            }
        }
    }

    @After fun close() { server.close(); dir.deleteRecursively() }

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun get(d: Downloads = Downloads(dir), of: ByteArray = app, sum: String? = sha(of), name: String = "a"): File =
        runBlocking { d.get("http://127.0.0.1:${server.localPort}/$name", null, of.size.toLong(), sum, {}, {}) }

    @Test fun `the same version is downloaded once`() {
        assertArrayEquals(app, get().readBytes())
        assertArrayEquals(app, get().readBytes())
        assertEquals(1, asked.size)
        // without a checksum too
        get(sum = null); get(sum = null)
        assertEquals(2, asked.size)
    }

    @Test fun `a download that broke off goes on`() {
        hangUp = 150_000
        assertTrue(runCatching { get() }.exceptionOrNull() is IOException)
        hangUp = Int.MAX_VALUE
        assertArrayEquals(app, get().readBytes())
        assertEquals(listOf(null, "150000-"), asked)
    }

    @Test fun `a damaged file is not used`() {
        get().writeBytes(ByteArray(app.size))
        assertArrayEquals(app, get().readBytes())
        assertEquals(2, asked.size)
        // a damaged beginning: loaded again as a whole
        dir.listFiles()!!.single().let { it.delete(); File(dir, it.nameWithoutExtension + ".part").writeBytes(ByteArray(1000)) }
        assertArrayEquals(app, get().readBytes())
        assertEquals(listOf(null, null, "1000-", null), asked)
        // the server gives out something else
        dir.listFiles()!!.forEach { it.delete() }
        body = ByteArray(app.size)
        assertTrue(runCatching { get() }.exceptionOrNull() is Problem)
        assertTrue(dir.listFiles()!!.isEmpty())
    }

    @Test fun `the files unused for longest make room`() {
        val d = Downloads(dir, 900_000)
        val kept = listOf("a", "b").map { n -> get(d, sum = null, name = n).also { it.setLastModified(if (n == "a") 2000 else 1000) } }
        get(d, sum = null, name = "c")
        assertTrue(kept[0].exists())
        assertFalse(kept[1].exists())
    }
}
