package pw.digga.relevance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.digga.relevance.data.App
import pw.digga.relevance.data.AppState
import pw.digga.relevance.data.Config
import pw.digga.relevance.data.Customize
import pw.digga.relevance.data.Installed
import pw.digga.relevance.data.Kind
import pw.digga.relevance.data.Release
import pw.digga.relevance.data.Run
import pw.digga.relevance.data.Step
import pw.digga.relevance.data.finalPackage
import pw.digga.relevance.data.isReleaseUrl
import pw.digga.relevance.data.json
import pw.digga.relevance.data.kindOf
import pw.digga.relevance.data.repoFrom
import pw.digga.relevance.data.selfCode

class RulesTest {
    private val key = "A7:64:26"
    private val patched = App("yt", tool = "morphe", packageName = "com.yt")
    private fun state(code: Long?, version: String = "2.0") = AppState("yt", current = Release(version, code, apk = "app.yt_${code ?: "x"}_abc.apk"))
    private fun on(code: Long, signer: String? = "A76426", version: String = "1.0") = Installed(code, version, signer, true)

    @Test fun decidesByVersionCode() {
        assertEquals(Kind.UPDATE, kindOf(patched, state(5), on(4), key))
        assertEquals(Kind.CURRENT, kindOf(patched, state(5), on(5), key))
        assertEquals(Kind.CURRENT, kindOf(patched, state(5), on(6), key))
        assertEquals(Kind.MISSING, kindOf(patched, state(5), null, key))
        assertEquals(Kind.UNBUILT, kindOf(patched, AppState("yt"), on(5), key))
        assertEquals(Kind.UPDATE, kindOf(patched, state(null), on(5), key))
    }

    @Test fun neverUpdatesOverAnotherKey() {
        assertEquals(Kind.FOREIGN, kindOf(patched, state(5), on(4, "BB"), key))
        // an app the store passes on unchanged keeps its developer's key
        assertEquals(Kind.UPDATE, kindOf(patched.copy(tool = "none"), state(5), on(4, "BB"), key))
    }

    @Test fun findsThePackage() {
        assertEquals("app.yt", finalPackage(patched, state(5)))
        // the name that was built counts, not the one that was asked for: Morphe puts "app.morphe." in front
        val clone = patched.copy(customize = Customize(packageName = "my.yt"))
        assertEquals("app.yt", finalPackage(clone, state(5)))
        assertEquals("my.yt", finalPackage(clone, AppState("yt")))
        assertEquals("com.yt", finalPackage(patched, AppState("yt")))
    }

    @Test fun onlyDownloadsFromTheStore() {
        assertTrue(isReleaseUrl("https://github.com/Me/apps/releases/download/v1/a.apk", "me/apps"))
        assertFalse(isReleaseUrl("https://github.com/me/apps2/releases/download/v1/a.apk", "me/apps"))
        assertFalse(isReleaseUrl("https://github.com/me/apps/releases/download/../../../../x/y/a.apk", "me/apps"))
        assertFalse(isReleaseUrl("https://evil.example/https://github.com/me/apps/releases/download/v1/a.apk", "me/apps"))
        assertFalse(isReleaseUrl("http://github.com/me/apps/releases/download/v1/a.apk", "me/apps"))
    }

    @Test fun readsStoreAddresses() {
        for (s in listOf("me/apps", " https://github.com/me/apps ", "https://relevance.digga.pw/store/me/apps", "relevance.digga.pw/store/me/apps/youtube", "relevance://store/me/apps"))
            assertEquals(s, "me/apps", repoFrom(s))
        for (s in listOf("", "me", "https://relevance.digga.pw", "https://github.com/me", "../x", "a b/c")) assertNull(s, repoFrom(s))
    }

    @Test fun comparesItsOwnVersion() {
        assertEquals(10203, selfCode("android-v1.2.3"))
        assertEquals(BuildConfig.VERSION_CODE, selfCode("android-v" + BuildConfig.VERSION_NAME))
        assertNull(selfCode("v9.9.9"))
    }

    @Test fun readsNewerFiles() {
        val c = json.decodeFromString<Config>("""{"version":9,"new":{"x":1},"settings":{"signing":{"fingerprint":null}},"apps":[{"id":"a","name":"A","patches":[{"name":"P","options":{"k":[1]}}],"customize":{"icon":null}}]}""")
        assertEquals("A", c.apps[0].title)
        assertFalse(c.apps[0].rebuilt)
    }

    @Test fun readsBuilds() {
        assertEquals("youtube", Run(1, "Build youtube").appId)
        assertTrue(Step("Patch the app [patch]").real)
        assertEquals("Patch the app", Step("Patch the app [patch]").title)
        assertFalse(Step("Set up job").real)
    }
}
