package pw.digga.relevance

import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.digga.relevance.data.ENDED
import pw.digga.relevance.data.GitHub
import pw.digga.relevance.data.Hosts
import pw.digga.relevance.data.Problem

/** GitHub refusing a sign-in once is not the same as a sign-in that ended. */
class SignInTest {
    private val asked = mutableListOf<String>()
    /** Whether the request with this number for this path is refused */
    @Volatile private var refuse: (Int, String) -> Boolean = { _, _ -> false }
    private val server = ServerSocket(0).also { s ->
        thread(isDaemon = true) {
            while (true) {
                val c = runCatching { s.accept() }.getOrNull() ?: break
                c.use {
                    val path = generateSequence(c.getInputStream().bufferedReader()::readLine).takeWhile { it.isNotEmpty() }.toList().first().split(' ')[1]
                    asked += path
                    val body = if (path == "/user") """{"login":"me"}""" else "hello"
                    val head = if (refuse(asked.size, path)) "401 Unauthorized" else "200 OK"
                    c.getOutputStream().run { write("HTTP/1.1 $head\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body".toByteArray()); flush() }
                }
            }
        }
    }
    private val before = Hosts.api
    init { Hosts.api = "http://127.0.0.1:${server.localPort}" }
    @After fun stop() { server.close(); Hosts.api = before }

    private fun read(token: String? = "t") = runBlocking { GitHub(token).file("a/b", "x") }
    private fun problem() = try { read(); throw AssertionError("no problem") } catch (e: Problem) { e }

    @Test fun oneRefusalIsTriedAgain() {
        refuse = { n, _ -> n == 1 }
        assertEquals("hello", read())
        assertEquals(2, asked.size)
    }

    @Test fun aSignInThatEndedSaysSo() {
        refuse = { _, _ -> true }
        val e = problem()
        assertEquals(401, e.code)
        assertEquals(ENDED, e.message)
        assertTrue("/user" == asked.last())
    }

    @Test fun aSignInThatStillWorksIsNotCalledEnded() {
        refuse = { _, p -> p != "/user" }
        assertEquals(0, problem().code)
    }
}
