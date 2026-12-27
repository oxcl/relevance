package pw.digga.relevance

import java.io.ByteArrayInputStream
import java.io.File
import java.security.KeyStore
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.digga.relevance.data.*
import pw.digga.relevance.ui.IconFiles

/** What the app writes into a store. The website and the build read the same files. */
class StoreTest {
    private val config = json.decodeFromString<JsonObject>(
        """{"version":1,"future":{"a":1},"settings":{"store":{"title":"T"},"signing":{"fingerprint":"AB"}},"patchSources":[],"apps":[
        {"id":"tube","name":"Tube","packageName":"com.tube","tool":"morphe","patchSourceId":"morphe","secret":7,
         "source":{"type":"apkpure","url":"https://apkpure.com/app/com.tube"},"patches":[{"name":"B"},{"name":"A","options":{"x":1}}],"customPatches":[],
         "customize":{"icon":{"mode":"edit","path":".relevance/apps/tube/icon.png","edit":{"hue":5}}},
         "listing":{"summary":"S","description":"<p>D</p>","category":"Internet","website":"","screenshots":[".relevance/apps/tube/screenshots/1.png"]},"enabled":true,"createdAt":"2025"}]}""",
    )
    private val parsed get() = json.decodeFromJsonElement(Config.serializer(), config)
    private fun JsonObject.app(id: String) = this["apps"]!!.jsonArray.map { it.jsonObject }.first { it["id"] == JsonPrimitive(id) }
    private fun items() = parsed.apps.map { Item(it, AppState(it.id), it.packageName, null, Kind.UNBUILT) }

    @Test fun savingWithoutAChangeBuildsNothing() {
        val d = draftOf(parsed.apps[0], BUILTIN)
        assertFalse(d.rebuilds)
        val c = save(config, d, null)
        assertEquals(emptyList<String>(), c.build)
        val a = c.config.app("tube")
        assertEquals(JsonPrimitive(7), a["secret"])
        assertEquals(config.app("tube")["customize"], a["customize"])
        assertEquals(config["future"], c.config["future"])
        assertTrue(c.files.isEmpty())
    }

    @Test fun newTextsAreSavedWithoutABuild() {
        val d = draftOf(parsed.apps[0], BUILTIN)
        val n = d.copy(listing = d.texts.copy(summary = "New", screenshots = listOf("new:x") + d.texts.screenshots), shots = mapOf("x" to Shot(byteArrayOf(1), "jpg")))
        assertFalse(n.rebuilds)
        val c = save(config, n, null)
        assertTrue(c.build.isEmpty())
        val l = c.config.app("tube")["listing"]!!.jsonObject
        assertEquals(JsonPrimitive("New"), l["summary"])
        val file = c.files.keys.single()
        assertTrue(file.startsWith(".relevance/apps/tube/screenshots/") && file.endsWith(".jpg"))
        assertEquals(JsonArray(listOf(JsonPrimitive(file), JsonPrimitive(".relevance/apps/tube/screenshots/1.png"))), l["screenshots"])
    }

    @Test fun everythingThatChangesTheAppBuildsIt() {
        val d = draftOf(parsed.apps[0], BUILTIN)
        val own = CustomPatch("c1", "Mine", null, "https://x/y")
        for (n in listOf(d.copy(pin = "1"), d.copy(rename = "Other"), d.copy(newPkg = "a.b"), d.copy(chosen = d.chosen - "A"), d.copy(own = listOf(own)), d.copy(icon = IconChange(IconEdit(), null, false)), d.copy(moved = true, origin = Origin("url", "https://a/b.apk")))) {
            assertTrue("$n", n.rebuilds)
            assertEquals("$n", listOf("tube"), save(config, n, null).build)
        }
        // one that is switched off changes nothing
        val off = d.copy(own = listOf(own.copy(enabled = false)))
        assertFalse(off.rebuilds)
        assertTrue(save(config, off, null).build.isEmpty())
    }

    @Test fun aSecondOneGetsItsOwnFiles() {
        val d = copyOf(parsed.apps[0], items(), BUILTIN)
        assertEquals("Tube 2", d.rename)
        assertEquals("com.tube.clone", d.newPkg)
        val c = save(config, d, null, listOf("relevance.json", ".relevance/apps/tube/icon.png", ".relevance/apps/tube-3/icon.png"))
        assertEquals("tube-2", c.id)
        assertEquals(mapOf(".relevance/apps/tube-2/icon.png" to ".relevance/apps/tube/icon.png"), c.copies)
        val a = c.config.app("tube-2")
        assertFalse(".relevance/apps/tube/" in a.toString())
        assertEquals(JsonPrimitive(7), a["secret"])
        assertEquals(config.app("tube"), c.config.app("tube"))
        assertEquals(listOf("tube-2"), c.build)
    }

    @Test fun iconsAndUploads() {
        val d = draftOf(parsed.apps[0], BUILTIN).copy(icon = IconChange(IconEdit(hue = 9), IconFiles(byteArrayOf(1), byteArrayOf(2), "#ABCDEF"), true, byteArrayOf(3)))
        val c = save(config, d, null)
        assertEquals(setOf("icon.png", "icon-fg.png", "icon.json", "icon-base.png"), c.files.keys.map { it.removePrefix(".relevance/apps/tube/") }.toSet())
        val i = c.config.app("tube")["customize"]!!.jsonObject["icon"]!!.jsonObject
        assertEquals(JsonPrimitive("upload"), i["mode"])
        // the website and the build expect every field
        assertEquals(JsonPrimitive("tr"), i["edit"]!!.jsonObject["badge"]!!.jsonObject["corner"])
        assertNull(save(config, d.copy(icon = IconChange(IconEdit(), null, false)), null).config.app("tube")["customize"]!!.jsonObject["icon"])
    }

    @Test fun recipesSurviveTheWay() {
        val app = parsed.apps[0]
        val link = "https://relevance.digga.pw/recipe#" + recipeOf(app, BUILTIN)
        for (l in listOf(link, "relevance://recipe#" + link.substringAfter('#'), "https://relevance.digga.pw/recipe?auto#" + link.substringAfter('#'))) {
            val d = draftOf(recipeFrom(l)!!, BUILTIN)
            assertEquals(app.packageName, d.pkg)
            assertEquals("morphe", d.source!!.id)
            assertEquals(setOf("A", "B"), d.chosen.keys)
            assertEquals(JsonPrimitive(1), d.chosen["A"]!!["x"])
        }
        assertNull(recipeFrom("https://relevance.digga.pw/recipe#garbage"))
        assertNull(recipeFrom("https://example.com/x"))
        // a list this store doesn't have comes along
        val r = recipeFrom(link)!!.copy(patchSource = RecipeSource("morphe", "Mine", "https://github.com/me/p"))
        val c = save(config, draftOf(r, BUILTIN), null)
        val s = c.config["patchSources"]!!.jsonArray.single().jsonObject
        assertEquals(JsonPrimitive("https://github.com/me/p"), s["url"])
        assertEquals(s["id"], c.config.app("tube-2")["patchSourceId"])
    }

    @Test fun releasesOfOtherAppsStay() {
        assertTrue(isReleaseOf("tube-1.2-abcdef", "tube", listOf("tube-2")))
        assertTrue(isReleaseOf("source-tube-1.2", "tube", listOf("tube-2")))
        assertFalse(isReleaseOf("tube-2-1.2-abcdef", "tube", listOf("tube-2")))
        assertFalse(isReleaseOf("tuber-1.2-abcdef", "tube", emptyList()))
    }

    @Test fun settingsKeepWhatTheyDontKnow() {
        val n = config.set("settings/notifications/email", JsonPrimitive(true)).set("settings/store/domain", null)
        assertEquals(JsonPrimitive("T"), n["settings"]!!.jsonObject["store"]!!.jsonObject["title"])
        assertEquals(JsonPrimitive(true), n["settings"]!!.jsonObject["notifications"]!!.jsonObject["email"])
        assertEquals("https://me.github.io/Apps/fdroid/repo?fingerprint=AB", fdroidUrl(parsed, "Me/Apps"))
        assertEquals("https://me.github.io/fdroid/repo?fingerprint=AB", fdroidUrl(parsed, "Me/me.github.io"))
        val s = settled(json.decodeFromString("""{"status":"failed","current":{"version":"1"},"attention":{"kind":"x"},"sourceCert":{"sha256":[]},"z":1}"""), true)
        assertEquals(JsonPrimitive("ok"), s["status"])
        assertEquals(JsonNull, s["sourceCert"])
        assertEquals(JsonPrimitive(1), s["z"])
    }

    @Test fun logsAreSplitIntoSteps() {
        val log = """
            2025-01-01T00:00:00.0000000Z ##[group]Run actions/checkout@v4
            2025-01-01T00:00:01.0000000Z hidden
            2025-01-01T00:00:02.0000000Z ##[group]Run node .relevance/engine.mjs plan
            2025-01-01T00:00:02.0000000Z   APP: tube
            2025-01-01T00:00:02.0000000Z ##[endgroup]
            2025-01-01T00:00:03.5000000Z ✓ Version 1
            2025-01-01T00:00:04.0000000Z ##[error]Broken
        """.trimIndent()
        val l = parseLog(log)
        assertEquals(setOf("plan"), l.keys)
        assertEquals(listOf("✓ Version 1", "! Broken"), l["plan"]!!.map { it.text })
        assertEquals(1500, l["plan"]!![0].at - millis("2025-01-01T00:00:02Z")!!)
    }

    @Test fun descriptionsSurviveEditing() {
        for (h in listOf("<p>One &amp; two</p><p>Three<br>four</p>", "<h3>Head</h3><p><b>Bold</b> and <i>italic</i></p>", "<ul><li>a</li><li>b</li></ul>", "<ol><li>a</li><li>b</li></ol><p>x</p>", "<blockquote>q</blockquote>", "<p><a href=\"https://a.b/c?d=1&amp;e=2\">link</a></p>")) assertEquals(h, toHtml(toMarkup(h)))
        assertFalse("<script" in toHtml("<script>alert(1)</script>"))
        assertFalse("javascript:" in Regex("href=\"[^\"]*").findAll(toHtml("[x](javascript:alert(1))")).joinToString())
    }

    @Test fun keysAreReadable() {
        val k = SigningKey.make("tester")
        val s = KeyStore.getInstance("PKCS12").apply { load(ByteArrayInputStream(k.file), k.password.toCharArray()) }
        assertTrue(s.isKeyEntry("relevance"))
        k.certificate.verify(k.certificate.publicKey)
        assertEquals(4096, (k.certificate.publicKey as java.security.interfaces.RSAPublicKey).modulus.bitLength())
        assertEquals(k.fingerprint, SigningKey.read(k.file, k.password).fingerprint)
        // the copy the app saves opens without asking for the password
        assertEquals(k.fingerprint, SigningKey.restore(k.backup())?.fingerprint)
        assertEquals(null, SigningKey.restore(k.file))
        assertTrue(runCatching { SigningKey.read(k.file, "wrong") }.exceptionOrNull() is Problem)
        // for a look with other tools: RELEVANCE_TEST_OUT=folder
        System.getenv("RELEVANCE_TEST_OUT")?.let { out ->
            File(out, "key.p12").writeBytes(k.file); File(out, "key.txt").writeText(k.password); File(out, "key.pem").writeText(k.pem)
            File(out, "public.bin").takeIf { it.exists() }?.let { p -> for (n in listOf(0, 1, 64, 5000)) File(out, "sealed$n.bin").writeBytes(seal(ByteArray(n) { it.toByte() }, p.readBytes())) }
        }
    }
}
