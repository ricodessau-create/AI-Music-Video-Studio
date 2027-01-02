package com.example.aivideostudio.rico

import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.example.aivideostudio.MainActivity
import com.example.aivideostudio.di.ServiceLocator
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RicoDeviceTest {
    @get:Rule val permission: GrantPermissionRule = GrantPermissionRule.grant("android.permission.POST_NOTIFICATIONS")
    private val tools = InstrumentationRegistry.getInstrumentation()
    private val app = tools.targetContext
    private fun asset(name: String): Uri {
        val target = File(app.filesDir, name)
        tools.context.assets.open(name).use { input -> target.outputStream().use { input.copyTo(it) } }
        return Uri.fromFile(target)
    }
    private fun note(text: String) { Log.i("RICOTEST", text) }

    private fun cut(action: RicoAction, song: Uri? = null): List<Triple<Double, String?, String?>> = runBlocking {
        val files = listOf(asset("a.mp4"), asset("b.mp4"), asset("bild.jpg"))
        VideoCutter(app).cut(files, song, action, null, emptyList()) { note(it) }.map { file ->
            val r = MediaMetadataRetriever().apply { setDataSource(file.path) }
            Triple(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong() / 1000.0,
                r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH) + "x" + r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT) + " r" + r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION),
                r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)).also { note("$action -> $it") }
        }
    }

    @Test(timeout = 400_000) fun schnitt() { val v = cut(RicoAction(Step.CUT, length = 8)); assertEquals(1, v.size); assertEquals(8.0, v[0].first, 1.5) }
    @Test(timeout = 400_000) fun ohnePausen() { val v = cut(RicoAction(Step.CUT, removePauses = true)); assertTrue(v[0].first > 2); assertEquals("yes", v[0].third) }
    @Test(timeout = 400_000) fun musikvideo() { val v = cut(RicoAction(Step.CUT, mode = CutMode.MUSIC), asset("lied.mp3")); assertEquals(8.0, v[0].first, 1.5); assertEquals("yes", v[0].third) }
    @Test(timeout = 400_000) fun shorts() { val v = cut(RicoAction(Step.CUT, mode = CutMode.SHORTS, length = 5, count = 2)); assertTrue(v.isNotEmpty()); assertEquals("yes", v[0].third) }

    @Test(timeout = 400_000) fun sehenUndHoeren() = runBlocking {
        val out = File(app.getExternalFilesDir(null), "shots").apply { mkdirs() }
        File(out, "blatt_video.jpg").writeBytes(Levels.sheet(app, asset("a.mp4"), false, 1.0, 6.0)!!)
        File(out, "blatt_bild.jpg").writeBytes(Levels.sheet(app, asset("bild.jpg"), true, 0.0, 3.0)!!)
        val wav = Levels.wav(app, asset("a.mp4"), 2.0, 5.0)!!
        note("wav ${wav.size}")
        assertTrue(wav.size in 140_000..200_000)
    }

    @Test(timeout = 400_000) fun laden() = runBlocking {
        val good = File(app.cacheDir, "probe.js").also { it.delete() }
        Fetch.file("https://ricodessau.de/downloads/downloads.js", good, 2188, "b8f49a4823046a80cf664da6bb27a31468d9388fa407fb0c9d1cba9cc97c8acb")
        assertEquals(2188L, good.length())
        val bad = File(app.cacheDir, "falsch.js")
        assertTrue(runCatching { Fetch.file("https://ricodessau.de/downloads/downloads.js", bad, 2188, "0".repeat(64)) }.isFailure)
        assertFalse(bad.exists())
        assertNull(Updater.check(app))
    }

    @Test(timeout = 400_000) fun oberflaecheUndDrehbuch() {
        val device = UiDevice.getInstance(tools)
        val out = File(app.getExternalFilesDir(null), "shots").apply { mkdirs() }
        fun shot(name: String) { Thread.sleep(1200); device.takeScreenshot(File(out, name + ".png")) }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var model: RicoViewModel
            scenario.onActivity { model = ViewModelProvider(it)[RicoViewModel::class.java] }
            fun until(what: String, seconds: Int = 60, check: () -> Boolean) {
                repeat(seconds * 5) { if (check()) return; Thread.sleep(200) }
                fail("$what: ${model.state.value.entries.takeLast(3)} busy=${model.state.value.busy}")
            }
            shot("1-start")
            val button = device.wait(Until.findObject(By.textContains("Rico")), 10_000)
            note("Knopf ${button?.text}")
            button.click()
            assertNotNull(device.wait(Until.findObject(By.text("Shorts")), 10_000))
            shot("2-chat")
            val draft = Entry.Draft("Wide shot of a woman singing at a stormy fjord at dusk. A wolf howls on the cliff above her. She runs through a dark pine forest. Her band plays around a fire. She lifts her sword at dawn.", "9:16")
            scenario.onActivity { model.createProject(draft) }
            until("Hinweis Lied", 5) { model.state.value.entries.any { it is Entry.Say && "Lied" in it.text && "brauche" in it.text } }
            val song = asset("lied.mp3")
            scenario.onActivity { model.setSong(song); model.createProject(draft) }
            until("Projekt") { model.state.value.project != null && model.state.value.busy == null }
            val open = model.state.value.project!!
            note("Projekt ${open.name}, ${open.scenes.size} Szenen")
            assertTrue(open.scenes.size >= 2)
            scenario.onActivity { model.run(RicoAction(Step.SCENE, "Mach ich.", "Close-up of the wolf under the full moon.", number = 2)) }
            until("Szene") { model.state.value.project!!.scenes[1].prompt == "Close-up of the wolf under the full moon." }
            shot("3-drehbuch")
            until("frei") { model.state.value.busy == null }
            scenario.onActivity { model.run(RicoAction(Step.SCENE, "", "x", number = 99)) }
            until("Szene 99") { model.state.value.entries.any { it is Entry.Say && "Szene 99 gibt es nicht" in it.text } }
            until("frei") { model.state.value.busy == null }
            scenario.onActivity { model.run(RicoAction(Step.REDO, "", number = 1)) }
            until("Server fehlt") { model.state.value.entries.any { it is Entry.Say && "GPU-Server" in it.text && "neu erzeugen" in it.text } }
            val count = model.state.value.entries.size
            until("frei") { model.state.value.busy == null }
            scenario.onActivity { model.openScenes() }
            Thread.sleep(2500); shot("4-szenen")
            device.pressBack()
            assertNotNull(device.wait(Until.findObject(By.text("Shorts")), 10_000))
            scenario.onActivity { assertSame(model, ViewModelProvider(it)[RicoViewModel::class.java]) }
            assertEquals(count, model.state.value.entries.size)
            val video = asset("a.mp4")
            scenario.onActivity { model.addFiles(listOf(video)); model.send("schneide ein Video mit 5 Sekunden") }
            until("Schnitt im Chat", 120) { model.state.value.entries.any { it is Entry.Result } }
            Thread.sleep(3000); shot("5-ergebnis"); assertNotNull("Ansehen sichtbar", device.findObject(By.text("Ansehen")))
            scenario.onActivity { model.openForm(draft) }
            Thread.sleep(2000); shot("6-formular")
        }
        runBlocking { assertTrue(ServiceLocator.getProjectRepository(app).getProject(app.getSharedPreferences("rico", 0).getString("project", "")!!) != null) }
    }
}
