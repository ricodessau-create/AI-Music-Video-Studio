package com.example.aivideostudio.rico

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.example.aivideostudio.comfyui.ComfyUiClient
import com.example.aivideostudio.comfyui.ComfyUiConnectionConfig
import com.example.aivideostudio.comfyui.ComfyUiSettings
import com.example.aivideostudio.comfyui.DirectorWorkflows
import com.example.aivideostudio.ui.AiVideoStudioDestinations
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Die Geschichte, die Rico für ein neues Projekt geschrieben hat. */
object RicoDraft {
    private var story = ""
    fun put(text: String) { story = text }
    fun take(): String = story.also { story = "" }
}

sealed interface Entry {
    data class Say(val mine: Boolean, val text: String, val error: Boolean = false) : Entry
    data class Load(val pack: Pack, val size: String) : Entry
    data class Result(val file: File) : Entry
    data class Record(val reading: Reading) : Entry
    data object Draft : Entry
}

data class RicoState(
    val entries: List<Entry> = emptyList(),
    val files: List<Uri> = emptyList(),
    val song: Uri? = null,
    val busy: String? = null,
    val recording: Boolean = false,
    val loading: Int? = null,
    val talkReady: Boolean = false,
    val mode: String = ""
)

class RicoViewModel(application: Application) : AndroidViewModel(application) {
    private val context get() = getApplication<Application>()
    private val brain = RicoBrain(application)
    private val voice = RicoVoice(application)
    private val notesFile = File(application.filesDir, "rico_notizen.txt")
    private val _state = MutableStateFlow(RicoState())
    val state = _state.asStateFlow()
    private val _open = Channel<String>(Channel.BUFFERED)
    /** Andere Bildschirme, die Rico öffnen will. */
    val open = _open.receiveAsFlow()
    private var job: Job? = null
    @Volatile private var stopRecording = false
    private var loadingPack: Pack? = null

    init {
        say("Hallo, ich bin Rico. Sag mir einfach, was du willst: Videos schneiden, ein Musikvideo oder Shorts bauen, deine Stimme klonen oder Ideen für dein nächstes Lied sammeln.")
        refresh()
        val problem = RicoModels.problem(context)
        if (!_state.value.talkReady) {
            if (problem == null) need(Pack.TALK) else if (serverUrl().isBlank()) say("$problem Videos schneiden geht trotzdem. Trägst du einen GPU-Server ein, kann ich darüber mit dir reden.")
        }
        viewModelScope.launch {
            WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(RicoDownloadWorker.WORK).collect { infos -> watch(infos.firstOrNull()) }
        }
    }

    private fun watch(info: WorkInfo?) {
        when (info?.state) {
            WorkInfo.State.RUNNING, WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> {
                if (loadingPack == null) loadingPack = Pack.TALK
                _state.update { it.copy(loading = info.progress.getInt(RicoDownloadWorker.KEY_PERCENT, 0)) }
            }
            else -> {
                val finished = loadingPack
                loadingPack = null
                _state.update { it.copy(loading = null) }
                refresh()
                if (finished == null) return
                if (info?.state == WorkInfo.State.SUCCEEDED) {
                    _state.update { s -> s.copy(entries = s.entries.filterNot { it is Entry.Load }) }
                    if (finished == Pack.VOICE) startVoice() else say("Fertig, jetzt kannst du frei mit mir reden. Beim ersten Mal brauche ich einen Moment zum Aufwachen.")
                } else if (info?.state == WorkInfo.State.FAILED) {
                    say(info.outputData.getString(RicoDownloadWorker.KEY_ERROR) ?: "Der Download ist fehlgeschlagen.", error = true)
                }
            }
        }
    }

    private fun refresh() {
        val ready = RicoModels.ready(context, Pack.TALK)
        _state.update { it.copy(talkReady = ready, mode = if (ready) "offline auf deinem Handy" else if (serverUrl().isNotBlank()) "über deinen Server" else "noch nicht geladen") }
    }

    private fun serverUrl() = ComfyUiSettings.load(context)
    private fun notes(): List<String> = if (notesFile.exists()) notesFile.readLines().filter { it.isNotBlank() } else emptyList()

    private fun say(text: String, mine: Boolean = false, error: Boolean = false) {
        if (text.isNotBlank()) _state.update { it.copy(entries = it.entries + Entry.Say(mine, text, error)) }
    }

    private fun need(pack: Pack) {
        val entry = Entry.Load(pack, RicoModels.gigabytes(RicoModels.missingBytes(context, pack)))
        _state.update { s -> s.copy(entries = s.entries.filterNot { it is Entry.Load && it.pack == pack } + entry) }
    }

    fun load(pack: Pack) {
        loadingPack = pack
        _state.update { it.copy(loading = 0) }
        RicoDownloadWorker.start(context, pack)
    }

    fun stopLoading() {
        loadingPack = null
        WorkManager.getInstance(context).cancelUniqueWork(RicoDownloadWorker.WORK)
    }

    fun addFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        _state.update { it.copy(files = it.files + uris) }
        say("${_state.value.files.size} Aufnahmen sind dabei. Was soll ich daraus machen?")
    }

    fun setSong(uri: Uri?) {
        if (uri == null) return
        _state.update { it.copy(song = uri) }
        say("Das Lied ist dabei.")
    }

    fun clearFiles() = _state.update { it.copy(files = emptyList(), song = null) }

    fun stop() {
        job?.cancel()
    }

    private fun work(label: String, block: suspend () -> Unit) {
        if (_state.value.busy != null) return
        _state.update { it.copy(busy = label) }
        job = viewModelScope.launch {
            try {
                block()
            } catch (exception: CancellationException) {
                say("Gestoppt.")
                throw exception
            } catch (exception: Throwable) {
                say(if (exception is OutOfMemoryError) "Der Speicher reicht gerade nicht. Schließ andere Apps und versuch es noch einmal." else exception.message ?: "Das hat nicht geklappt.", error = true)
            } finally {
                _state.update { it.copy(busy = null, recording = false) }
            }
        }
    }

    private fun status(text: String) = _state.update { if (it.busy == null) it else it.copy(busy = text) }

    fun send(message: String) {
        val text = message.trim()
        if (text.isEmpty() || _state.value.busy != null) return
        say(text, mine = true)
        if (Regex("vergiss alles", RegexOption.IGNORE_CASE).containsMatchIn(text)) return forgetNotes()
        work("Rico denkt nach") { act(understand(text)) }
    }

    fun run(action: RicoAction) = work("Moment") { act(action) }

    private suspend fun understand(text: String): RicoAction {
        refresh()
        val offline = _state.value.talkReady
        if (!offline && serverUrl().isBlank()) return RicoTalk.local(text)
        val history = _state.value.entries.filterIsInstance<Entry.Say>().filterNot { it.error }.map { Turn(it.mine, it.text) }
            .dropWhile { !it.mine }.takeLast(12).dropWhile { !it.mine }
        val appState = RicoTalk.state(_state.value.files.size, _state.value.song != null, voice.exists())
        val system = RicoTalk.system(notes(), offline)
        val answer = if (offline) {
            brain.talk(system, merge(history), appState) { partial -> RicoTalk.partialSay(partial).takeIf { it.isNotBlank() }?.let(::status) }
        } else {
            val url = serverUrl()
            val client = ComfyUiClient(ComfyUiConnectionConfig(url, secret = ComfyUiSettings.loadSecret(context, url)))
            val problem = client.connectionError() ?: if (client.hasModel("CLIPLoader", DirectorWorkflows.MODEL)) null else "Auf deinem Server fehlt mein Sprachmodell."
            if (problem != null) {
                say("$problem Lade mich lieber direkt aufs Handy.", error = true)
                if (RicoModels.problem(context) == null) need(Pack.TALK)
                return RicoTalk.local(text)
            }
            client.runForText(DirectorWorkflows.write(system + "\n\nChat:\n" + history.joinToString("\n") { (if (it.mine) "User: " else "You: ") + it.text.take(3000) } + appState))
        }
        return RicoTalk.parse(answer)
    }

    /** Das Gespräch muss abwechselnd geführt sein. */
    private fun merge(history: List<Turn>): List<Turn> = history.fold(emptyList()) { list, turn ->
        val last = list.lastOrNull()
        if (last != null && last.mine == turn.mine) list.dropLast(1) + last.copy(text = last.text + "\n" + turn.text) else list + turn
    }

    private suspend fun act(action: RicoAction) {
        when (action.step) {
            Step.ANSWER -> say(action.say)
            Step.CUT -> cut(action)
            Step.CREATE -> {
                RicoDraft.put(action.text)
                say(action.say.ifBlank { "Ich habe dir die Geschichte geschrieben." } + "\n\n" + action.text)
                _state.update { it.copy(entries = it.entries + Entry.Draft) }
            }
            Step.VOICE -> { say(action.say); startVoice() }
            Step.FORGET_VOICE -> { voice.forget(); say("Deine Stimme ist gelöscht.") }
            Step.SPEAK -> speak(action)
            Step.REMEMBER -> {
                withContext(Dispatchers.IO) { notesFile.appendText(action.text.replace('\n', ' ') + "\n") }
                say(action.say.ifBlank { "Das merke ich mir." })
            }
            Step.LEARNED -> notes().let { list -> say(if (list.isEmpty()) "Ich habe mir noch nichts gemerkt." else "Das habe ich mir gemerkt:\n" + list.joinToString("\n") { "• $it" } + "\n\nSchreib „Vergiss alles“, dann lösche ich es.") }
            Step.SERVER -> { say(action.say); _open.send(AiVideoStudioDestinations.SERVER) }
            Step.PROJECTS -> { say(action.say); _open.send(AiVideoStudioDestinations.PROJECT_LIST) }
            Step.VIDEOS -> { say(action.say); _open.send(AiVideoStudioDestinations.VIDEOS) }
        }
    }

    private fun forgetNotes() {
        notesFile.delete()
        say("Erledigt, ich habe alles Gemerkte gelöscht.")
    }

    private suspend fun cut(action: RicoAction) {
        val state = _state.value
        if (state.files.isEmpty()) return say("Füge zuerst deine Videos hinzu, unten links über das Plus.")
        if (action.mode == CutMode.MUSIC && state.song == null) return say("Für ein Musikvideo brauche ich noch das Lied. Tippe unten auf die Note.")
        say(action.say.ifBlank { "Ich schneide." })
        // Das Sprachmodell macht Platz für den Videoschnitt.
        brain.sleep()
        status("Ich sehe mir die Aufnahmen an")
        val made = VideoCutter(context).cut(state.files, state.song, action, ::status)
        _state.update { s -> s.copy(entries = s.entries + Entry.Say(false, if (made.size == 1) "Fertig. Du findest es auch unter „Meine Videos“." else "Fertig, ${made.size} Videos. Du findest sie auch unter „Meine Videos“.") + made.map { Entry.Result(it) }) }
    }

    private fun startVoice() {
        val problem = RicoModels.problem(context)
        if (problem != null) return say(problem)
        if (!RicoModels.ready(context, Pack.VOICE)) return need(Pack.VOICE)
        _state.update { s -> s.copy(entries = s.entries.filterNot { it is Entry.Record } + Entry.Record(VoiceText.reading())) }
    }

    fun record(reading: Reading) = work("Aufnahme läuft. Lies den Text in Ruhe vor.") {
        stopRecording = false
        brain.sleep()
        _state.update { it.copy(recording = true) }
        val pcm = voice.record { stopRecording }
        _state.update { it.copy(recording = false, busy = "Ich prüfe die Aufnahme. Das dauert ein paar Minuten.") }
        voice.enroll(brain, pcm, reading)
        _state.update { s -> s.copy(entries = s.entries.filterNot { it is Entry.Record }) }
        say("Deine Stimme ist gespeichert, nur auf diesem Handy. Sag mir, was ich damit sprechen soll.")
    }

    fun finishRecording() {
        stopRecording = true
    }

    private suspend fun speak(action: RicoAction) {
        if (!voice.exists()) {
            say("Dafür brauche ich zuerst deine Stimme.")
            return startVoice()
        }
        if (!RicoModels.ready(context, Pack.VOICE)) return need(Pack.VOICE)
        say(action.say.ifBlank { "Ich spreche den Text." })
        status("Ich spreche. Auf dem Handy dauert das einige Minuten.")
        val file = voice.speak(brain, action.text)
        _state.update { it.copy(entries = it.entries + Entry.Result(file)) }
    }

    fun openProject() {
        _open.trySend(AiVideoStudioDestinations.NEW_PROJECT)
    }

    /** Im Hintergrund würde das Modell nur Speicher belegen. */
    fun rest() {
        if (_state.value.busy == null) brain.sleep()
    }

    override fun onCleared() {
        brain.sleep()
    }
}
