package app.awo

import app.awo.edit.Edit
import app.awo.edit.NanoReply
import app.awo.edit.OnlineReply
import app.awo.edit.Param
import app.awo.edit.Pre
import app.awo.edit.Scene
import app.awo.edit.Usage
import app.awo.smart.Courier
import app.awo.smart.Gate
import app.awo.smart.Outcome
import app.awo.smart.Refused
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SmartTest {
    private val look = Edit().with(Param.Exposure, 10).with(Param.Fade, 30)
    private fun reply(change: (JSONObject) -> Unit = {}): String {
        val v = JSONObject(); OnlineReply.MAY.forEach { v.put(it.key, 5) }; change(v)
        return JSONObject().put("values", v).put("reason", "Lifted the shadows").toString()
    }

    /** Counts what tries to leave the phone. */
    private class Spy(val says: String = "", val fails: Refused? = null) { var made = 0; var sent = 0; var counted = 0; var previews = 0
        val courier = object : Courier { override suspend fun ask(key: String, jpeg: ByteArray, question: String): String { sent++; fails?.let { throw Courier.Failed(it) }; return says } }
        fun gate(on: Boolean = true, key: String? = "k", usage: Usage = Usage("2026-12", 0, 0)) = Gate({ on }, { key }, { usage }, { counted++ }, { made++; courier })
        fun run(g: Gate, look: Edit) = runBlocking { g.fit("Warm film", look, Pre(), { previews++; ByteArray(1) }) }
    }

    // ---- With online mode off, the app makes no network calls

    @Test fun `with online mode off nothing is made, encoded or sent`() {
        val s = Spy(reply())
        assertEquals(Outcome.Not(Refused.Off), s.run(s.gate(on = false), look))
        assertEquals(listOf(0, 0, 0, 0), listOf(s.made, s.sent, s.previews, s.counted))
    }

    @Test fun `no key or a full month sends nothing either`() {
        val s = Spy(reply())
        assertEquals(Outcome.Not(Refused.NoKey), s.run(s.gate(key = null), look))
        assertEquals(Outcome.Not(Refused.Cap), s.run(s.gate(usage = Usage("2026-12", 25, 25)), look))
        assertEquals(0, s.sent + s.made + s.previews)
    }

    /** The gate only proves something if it is the only way out, so no other file may touch the network. */
    @Test fun `only the online file can reach the network`() {
        val src = listOf(File("src/main/java"), File("app/src/main/java")).first { it.exists() }
        // XMP's segments in a JPEG are labelled "http://ns.adobe.com/…": a name inside the file, not an address (edit/Portrait.kt reads them)
        val ways = Regex("""java\.net\.|okhttp|HttpURLConnection|HttpEngine|android\.net\.(http|ConnectivityManager)|com\.anthropic|WebView|DownloadManager|javax\.net|Socket\(|https?://(?!ns\.adobe\.com/)""")
        val found = src.walkTopDown().filter { it.extension == "kt" && ways.containsMatchIn(it.readText()) }.map { it.name }.toSet()
        assertEquals(setOf("Online.kt"), found)
        // and what that file sends goes through the gate
        val online = src.walkTopDown().first { it.name == "Online.kt" }.readText()
        assertEquals("the courier is handed to the gate and to nobody else", 1, Regex("""\{ Claude\(\) \}""").findAll(online).count())
        assertFalse(src.walkTopDown().filter { it.extension == "kt" && it.name != "Online.kt" }.any { "Claude(" in it.readText() })
    }

    @Test fun `the usage statistics of ML Kit have no way out`() {
        val m = listOf(File("src/main/AndroidManifest.xml"), File("app/src/main/AndroidManifest.xml")).first { it.exists() }.readText()
        assertTrue(Regex("""TransportBackendDiscovery"\s+tools:node="remove"""").containsMatchIn(m))
    }

    // ---- Invalid or out-of-range values are rejected

    @Test fun `a good answer sets light and colour and leaves the rest of the look`() {
        val a = OnlineReply.read(reply(), look)!!
        assertEquals(5, a.edit[Param.Exposure]); assertEquals(30, a.edit[Param.Fade]); assertEquals("Lifted the shadows", a.reason)
    }

    @Test fun `anything wrong throws the whole answer away`() {
        val bad = listOf<(JSONObject) -> Unit>({ it.put("exposure", 101) }, { it.put("contrast", -400) }, { it.put("warmth", 2.5) }, { it.put("tint", "12") }, { it.put("tint", JSONObject.NULL) }, { it.remove("vignette") }, { it.put("fade", 10) }, { it.put("rotate", 10) })
        for (b in bad) assertNull(OnlineReply.read(reply(b), look))
        for (t in listOf("", "sure!", "[]", "{}", """{"values":{}}""", """{"reason":"x"}""")) assertNull(OnlineReply.read(t, look))
        assertNull(OnlineReply.read(JSONObject(reply()).put("crop", 1).toString(), look)); assertNull(OnlineReply.read(JSONObject(reply()).apply { remove("reason") }.toString(), look))
        val s = Spy("nonsense"); assertEquals(Outcome.Not(Refused.Odd), s.run(s.gate(), look)); assertEquals(1, s.counted)
    }

    @Test fun `a failure says why, and only counts if something was sent`() { for (r in listOf(Refused.BadKey, Refused.Offline, Refused.Busy)) { val s = Spy(fails = r); assertEquals(Outcome.Not(r), s.run(s.gate(), look)); assertEquals(if (r == Refused.Offline) 0 else 1, s.counted) } }

    @Test fun `the question carries the look and nothing about the photo`() {
        val q = JSONObject(OnlineReply.ask("Warm film", look, Pre(stops = .5f, reason = "Brightened 0.5 stops")))
        assertEquals(setOf("look", "lookValues", "firstSuggestion"), q.keys().asSequence().toSet())
        assertEquals(10, q.getJSONObject("lookValues").getInt("exposure"))
    }

    @Test fun `the count starts again each month`() {
        val u = Usage("2026-12", 25, 25); assertTrue(u.full); assertFalse(u.at("2027-01").full); assertEquals(25, u.at("2026-12").sent)
        assertFalse(Usage("2026-12", 9000, 0).full)
    }

    @Test fun `the phone's model is believed only when it answers with a scene`() {
        assertEquals(Scene.Night, NanoReply.read("night")); assertEquals(Scene.Food, NanoReply.read(" Food.\n")); assertNotNull(NanoReply.read("**landscape**"))
        for (t in listOf("", "a cat", "people, food", "This photo shows a lovely night in the city")) assertNull(NanoReply.read(t))
    }
}
