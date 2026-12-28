package pw.digga.relevance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.digga.relevance.data.Attention
import pw.digga.relevance.data.Build
import pw.digga.relevance.data.Tried
import pw.digga.relevance.data.guessVersion
import pw.digga.relevance.data.triedVersions
import pw.digga.relevance.data.versionSuspected

/** The same cases as in tests/engine.test.ts */
class VersionsTest {
    private fun bad(v: String, at: String, n: Int) = Build(1, v, "failure", at, error = "$n of 10 patches were not applied: Hide ads")

    @Test fun readsWhatWasTried() = assertEquals(
        listOf(Tried("460", false, 3, 10), Tried("459", false)),
        triedVersions(listOf(bad("460", "2026-12-28", 7), bad("460", "2026-12-27", 9), bad("459", "2026-12-26", 1).copy(error = "APKPure responded 500"), bad("458", "2026-12-25", 1).copy(status = "running"))),
    )

    @Test fun suspectsTheVersion() {
        val a = Attention("build-failed", details = listOf("7 of 10 patches were not applied: x"))
        assertTrue(a.versionSuspected)
        assertFalse(a.copy(suspect = "other").versionSuspected)
        assertFalse(Attention("signature-changed").versionSuspected)
    }

    @Test fun guessesTheNextOne() {
        val dates = mapOf(
            "460" to "2026-12-22T12:00:53+00:00", "433" to "2026-06-07", "432" to "2026-05-29", "431" to "2026-05-24", "430" to "2026-05-18", "429" to "2026-05-10",
            "428" to "2026-05-04", "427" to "2026-04-27", "426" to "2026-04-19", "425" to "2026-04-10", "424" to "2026-04-03",
        )
        val seen = mutableListOf("460")
        while (seen.last() != "425" && seen.size < 12) seen += guessVersion(dates.keys.toList(), dates, "2026-06-02T18:30:00", seen.map { Tried(it, false) })!!
        assertEquals(listOf("460", "432", "430", "429", "427", "426", "425"), seen)
        val v = listOf("3", "2", "1")
        assertEquals("2", guessVersion(v, emptyMap(), null, listOf(Tried("3", false))))
        assertEquals("1", guessVersion(v, emptyMap(), null, listOf(Tried("3", false), Tried("1", true))))
        assertNull(guessVersion(listOf("3"), emptyMap(), null, listOf(Tried("3", false))))
    }
}
