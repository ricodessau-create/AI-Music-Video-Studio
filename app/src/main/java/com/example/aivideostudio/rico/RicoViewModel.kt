package com.example.aivideostudio.rico

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.aivideostudio.comfyui.ComfyUiClient
import com.example.aivideostudio.comfyui.ComfyUiConnectionConfig
import com.example.aivideostudio.comfyui.ComfyUiSettings
import com.example.aivideostudio.comfyui.DirectorWorkflows
import com.example.aivideostudio.comfyui.WorkflowRepository
import com.example.aivideostudio.data.DEFAULT_NEGATIVE
import com.example.aivideostudio.data.DEFAULT_STYLE
import com.example.aivideostudio.data.GenerationStatus
import com.example.aivideostudio.data.RenderMode
import com.example.aivideostudio.data.SceneEntity
import com.example.aivideostudio.data.createWithScenes
import com.example.aivideostudio.data.outdated
import com.example.aivideostudio.di.ServiceLocator
import com.example.aivideostudio.render.RenderWorker
import com.example.aivideostudio.render.SingleSceneRegenerationWorker
import com.example.aivideostudio.ui.AiVideoStudioDestinations
import com.example.aivideostudio.util.FileCopyUtils
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Die Geschichte, die Rico für ein neues Projekt geschrieben hat. */
object RicoDraft {
    private var story = ""
    private var song: Uri? = null
    fun put(text: String, song: Uri?) { story = text; this.song = song }
    fun takeSong(): Uri? = song.also { song = null }
    fun take(): String = story.also { story = "" }
}

sealed interface Entry {
    data class Say(val mine: Boolean, val text: String, val error: Boolean = false) : Entry
    data class Load(val pack: Pack, val size: String) : Entry
    data class Result(val file: File, val title: String? = null) : Entry
    data class Record(val reading: Reading) : Entry
    data class Draft(val story: String, val format: String) : Entry
    /** Zeigt immer den aktuellen Stand des offenen Projekts. */
    data object Project : Entry
}

/** Das offene Projekt; [percent] ist gesetzt, solange das Video entsteht. */
data class OpenProject(val id: String, val name: String, val scenes: List<SceneEntity>, val percent: Int? = null, val step: String = "") {
    val done get() = scenes.count { it.generationStatus == GenerationStatus.GENERATED.name }
}

data class RicoState(
    val entries: List<Entry> = emptyList(),
    val files: List<Uri> = emptyList(),
    val song: Uri? = null,
    val busy: String? = null,
    val recording: Boolean = false,
    val loading: Int? = null,
    val talkReady: Boolean = false,
    val mode: String = "",
    val project: OpenProject? = null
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
    /** Der Schnitt, der auf Ricos Augen und Ohren wartet. */
    private var waiting: RicoAction? = null
    private val repository = ServiceLocator.getProjectRepository(application)
    private val jobs = WorkManager.getInstance(application)
    private val settings = application.getSharedPreferences("rico", Context.MODE_PRIVATE)
    private var projectJob: Job? = null

    init {
        say("Hallo, ich bin Rico. Sag mir einfach, was du willst: Videos schneiden, ein Musikvideo oder Shorts bauen, deine Stimme klonen oder Ideen für dein nächstes Lied sammeln.")
        settings.getString("project", null)?.let { id -> viewModelScope.launch { if (repository.getProject(id) != null) show(id) } }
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
                    if (finished == Pack.VOICE) startVoice() else if (finished == Pack.SENSES) {
                        val action = waiting
                        waiting = null
                        say("Fertig, jetzt kann ich auch sehen und hören.")
                        if (action != null) run(action)
                    } else say("Fertig, jetzt kannst du frei mit mir reden. Beim ersten Mal brauche ich einen Moment zum Aufwachen.")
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
        say((if (_state.value.files.size == 1) "Eine Aufnahme ist dabei." else "${_state.value.files.size} Aufnahmen sind dabei.") + " Was soll ich daraus machen?")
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
        val history = history()
        val appState = RicoTalk.state(_state.value.files.size, _state.value.song != null, voice.exists(), _state.value.project != null)
        val system = system(offline)
        val answer = if (offline) {
            brain.talk(system, history, appState) { partial -> RicoTalk.partialSay(partial).takeIf { it.isNotBlank() }?.let(::status) }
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
        return RicoTalk.check(RicoTalk.parse(answer), text)
    }

    private fun system(offline: Boolean) = RicoTalk.system(notes(), offline) +
        _state.value.project?.let { project -> RicoTalk.project(project.name, project.scenes.map { it.prompt }) }.orEmpty()

    private fun history(): List<Turn> = RicoTalk.recent(
        merge(_state.value.entries.filterIsInstance<Entry.Say>().filterNot { it.error }.map { Turn(it.mine, it.text) }.dropWhile { !it.mine })
    ).dropWhile { !it.mine }

    private var resting: Job? = null
    private var warming: Job? = null

    /** Weckt Rico, sobald der Chat offen ist; bis die erste Nachricht getippt ist, hat er meist alles gelesen. */
    fun warm() {
        resting?.cancel()
        if (!_state.value.talkReady || _state.value.busy != null || warming?.isActive == true) return
        // Endet das Gespräch mit einer eigenen Nachricht, käme sonst zweimal hintereinander dieselbe Seite.
        val history = history().dropLastWhile { it.mine }
        warming = viewModelScope.launch {
            try { brain.warm(system(true), history) } catch (exception: CancellationException) { throw exception } catch (_: Exception) { /* Die nächste Nachricht meldet den Fehler. */ }
        }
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
                say(action.say.ifBlank { "Ich habe dir die Geschichte geschrieben." } + "\n\n" + action.text)
                _state.update { it.copy(entries = it.entries + Entry.Draft(action.text, action.format ?: "16:9")) }
            }
            Step.SCENE -> changeScene(action)
            Step.REDO -> redo(action)
            Step.PRODUCE -> withProject { say(action.say); showCard() }
            Step.VOICE -> { say(action.say); startVoice() }
            Step.FORGET_VOICE -> { voice.forget(); say("Deine Stimme ist gelöscht.") }
            Step.SPEAK -> speak(action)
            Step.REMEMBER -> {
                withContext(Dispatchers.IO) { notesFile.appendText(action.text.replace('\n', ' ') + "\n") }
                say(action.say.ifBlank { "Das merke ich mir." })
            }
            Step.LEARNED -> notes().let { list -> say(if (list.isEmpty()) "Ich habe mir noch nichts gemerkt." else "Das habe ich mir gemerkt:\n" + list.joinToString("\n") { "• $it" } + "\n\nSchreib „Vergiss alles“, dann lösche ich es.") }
            Step.SERVER -> { say("Hier trägst du deinen Server ein."); _open.send(AiVideoStudioDestinations.SERVER) }
            Step.PROJECTS -> pickProject(action)
            Step.VIDEOS -> { say("Hier sind deine fertigen Videos."); _open.send(AiVideoStudioDestinations.VIDEOS) }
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
        val able = RicoModels.problem(context) == null
        val senses = able && RicoModels.ready(context, Pack.SENSES)
        // Ein Wunsch braucht Augen; Shorts werden mit Ohren besser, gehen aber auch ohne.
        if (action.wish.isNotBlank() && action.mode != CutMode.SHORTS && able && !senses) {
            waiting = action
            say("Dafür muss ich mir deine Szenen wirklich ansehen. Lade dazu einmal meine Augen und Ohren, danach schneide ich gleich los.")
            return need(Pack.SENSES)
        }
        if (action.wish.isNotBlank() && !senses) say("Auf diesem Handy kann ich nicht in die Aufnahmen hineinsehen. Ich wähle deshalb nur nach Schärfe, Helligkeit, Bewegung und Ton aus.")
        say(action.say.ifBlank { "Ich schneide." })
        brain.sleep()
        status("Ich sehe mir die Aufnahmen an")
        val made = VideoCutter(context).cut(state.files, state.song, action, brain.takeIf { senses && (action.wish.isNotBlank() || action.mode == CutMode.SHORTS) }, notes(), ::status)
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

    /** Über das Formular lassen sich noch Figurenbilder und Stil wählen. */
    fun openForm(draft: Entry.Draft) {
        RicoDraft.put(draft.story, _state.value.song)
        _open.trySend(AiVideoStudioDestinations.NEW_PROJECT)
    }

    fun createProject(draft: Entry.Draft) {
        val song = _state.value.song ?: return say("Dafür brauche ich noch das Lied. Tippe unten auf die Note.")
        work("Ich höre mir das Lied an und schreibe das Drehbuch") {
            val path = withContext(Dispatchers.IO) { FileCopyUtils.copyUriToInternalStorage(context, song, "song_input") } ?: error("Das Lied ließ sich nicht öffnen.")
            val url = serverUrl()
            val id = repository.createWithScenes(
                name = withContext(Dispatchers.IO) { songName(song) },
                songFilePath = path,
                story = draft.story,
                resolutionLabel = "1080p",
                aspectRatio = draft.format,
                renderMode = if (url.isBlank()) RenderMode.AIHORDE else RenderMode.COMFYUI,
                comfyUiBaseUrl = url.ifBlank { null },
                style = DEFAULT_STYLE,
                negativePrompt = DEFAULT_NEGATIVE,
                characterReferenceImagePath = null,
                workflowId = withContext(Dispatchers.IO) { WorkflowRepository().listWorkflows(context).firstOrNull()?.id },
                manualGenre = null
            )
            _state.update { s -> s.copy(entries = s.entries.filterNot { it is Entry.Draft }) }
            say("Das Drehbuch steht. Sag mir, was ich ändern soll, zum Beispiel „Szene 3 soll nachts am Fjord spielen“.")
            show(id)
        }
    }

    private fun songName(uri: Uri): String =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }?.substringBeforeLast('.')?.ifBlank { null } ?: "Mein Musikvideo"

    /** Öffnet ein Projekt im Chat und verfolgt Szenen und Fortschritt. */
    private suspend fun show(id: String) {
        val project = repository.getProject(id) ?: return
        settings.edit().putString("project", id).apply()
        projectJob?.cancel()
        _state.update { it.copy(project = OpenProject(id, project.name, repository.getScenes(id))) }
        showCard()
        projectJob = viewModelScope.launch {
            var running = false
            combine(repository.observeScenes(id), jobs.getWorkInfosForUniqueWorkFlow(RenderWorker.workName(id))) { scenes, infos -> scenes to infos.firstOrNull() }.collect { (scenes, info) ->
                val active = info != null && !info.state.isFinished
                _state.update {
                    it.copy(project = OpenProject(
                        id, project.name, scenes.sortedBy { scene -> scene.orderIndex },
                        if (active) info!!.progress.getInt(RenderWorker.KEY_PROGRESS_PERCENT, 0) else null,
                        info?.progress?.getString(RenderWorker.KEY_CURRENT_SCENE).orEmpty()
                    ))
                }
                if (running && info?.state == WorkInfo.State.SUCCEEDED) {
                    info.outputData.getString(RenderWorker.KEY_OUTPUT_PATH)?.let { path ->
                        say("Dein Video „${project.name}“ ist fertig.")
                        _state.update { it.copy(entries = it.entries + Entry.Result(File(path), project.name)) }
                    }
                }
                if (running && info?.state == WorkInfo.State.FAILED) say(info.outputData.getString(RenderWorker.KEY_ERROR_MESSAGE) ?: "Das Video konnte nicht erzeugt werden.", error = true)
                running = active
            }
        }
    }

    private fun showCard() = _state.update { s -> s.copy(entries = s.entries.filterNot { it is Entry.Project } + Entry.Project) }

    private suspend fun withProject(block: suspend (OpenProject) -> Unit) {
        val open = _state.value.project
        if (open != null && repository.getProject(open.id) != null) return block(open)
        val names = repository.observeProjects().first().take(10).joinToString("\n") { "• ${it.name}" }
        say(if (names.isEmpty()) "Es gibt noch kein Projekt. Erzähl mir die Idee und füge dein Lied hinzu, dann lege ich eins an." else "Welches Projekt meinst du?\n$names")
    }

    private suspend fun pickProject(action: RicoAction) {
        val found = action.text.takeIf { it.isNotBlank() }?.let { name ->
            val all = repository.observeProjects().first()
            all.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: all.firstOrNull { it.name.contains(name, ignoreCase = true) }
        }
        if (found != null) say("Hier ist „${found.name}“.")
        else if (action.text.isNotBlank()) say("Ein Projekt mit dem Namen „${action.text}“ finde ich nicht. Hier sind alle.")
        if (found != null) show(found.id) else _open.send(AiVideoStudioDestinations.PROJECT_LIST)
    }

    private suspend fun changeScene(action: RicoAction) = withScene(action.number) { _, scene ->
        repository.updateScene(scene.copy(prompt = action.text).outdated())
        say(action.say.ifBlank { "Szene ${action.number} ist geändert." } + "\n\nSzene ${action.number}: ${action.text}")
        showCard()
    }

    private suspend fun redo(action: RicoAction) = withScene(action.number) { open, scene ->
        useCurrentServer(open.id)
        if (repository.getProject(open.id)?.renderMode != RenderMode.COMFYUI.name) return@withScene say("Einzelne Szenen kann nur dein GPU-Server neu erzeugen. Trag ihn unter „Server & Zugang“ ein.")
        say(action.say.ifBlank { "Ich erzeuge Szene ${action.number} neu. Ich sage Bescheid, wenn sie fertig ist." })
        val request = OneTimeWorkRequestBuilder<SingleSceneRegenerationWorker>().setInputData(
            workDataOf(
                SingleSceneRegenerationWorker.KEY_PROJECT_ID to open.id,
                SingleSceneRegenerationWorker.KEY_SCENE_ID to scene.id,
                SingleSceneRegenerationWorker.KEY_USE_NEW_SEED to true
            )
        ).build()
        jobs.enqueueUniqueWork("scene_job_${open.id}", ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        viewModelScope.launch {
            val result = jobs.getWorkInfoByIdFlow(request.id).first { it != null && it.state.isFinished }
            if (result.state != WorkInfo.State.SUCCEEDED) {
                return@launch say(result.outputData.getString(SingleSceneRegenerationWorker.KEY_ERROR_MESSAGE) ?: "Szene ${action.number} wurde nicht fertig.", error = true)
            }
            say("Szene ${action.number} ist fertig.")
            val path = repository.getScenes(open.id).firstOrNull { it.id == scene.id }?.generatedMediaPath
            if (path != null) _state.update { it.copy(entries = it.entries + Entry.Result(File(path), "Szene ${action.number}")) }
        }
    }

    private suspend fun withScene(number: Int, block: suspend (OpenProject, SceneEntity) -> Unit) = withProject { open ->
        val scene = repository.getScenes(open.id).sortedBy { it.orderIndex }.getOrNull(number - 1)
        when {
            open.percent != null -> say("Das Video entsteht gerade. Halte es zuerst an, dann ändere ich die Szene.")
            scene == null -> say("Szene $number gibt es nicht. Das Projekt hat ${open.scenes.size} Szenen.")
            else -> block(open, scene)
        }
    }

    /** Ein gemieteter Server hat jedes Mal eine neue Adresse. */
    private suspend fun useCurrentServer(projectId: String) {
        val project = repository.getProject(projectId) ?: return
        val url = serverUrl()
        if (url.isBlank() || project.renderMode == RenderMode.COMFYUI.name && project.comfyUiBaseUrl == url) return
        val workflow = project.selectedWorkflowId ?: withContext(Dispatchers.IO) { WorkflowRepository().listWorkflows(context).firstOrNull()?.id }
        repository.updateProjectSettings(project, RenderMode.COMFYUI, url, workflow)
    }

    /** Startet erst nach dem Tippen, denn ein gemieteter Server kostet Geld. */
    fun produce() {
        val open = _state.value.project ?: return
        if (open.percent != null) return
        viewModelScope.launch {
            useCurrentServer(open.id)
            jobs.enqueueUniqueWork(
                RenderWorker.workName(open.id), ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<RenderWorker>().setInputData(workDataOf(RenderWorker.KEY_PROJECT_ID to open.id)).addTag(RenderWorker.workName(open.id)).build()
            )
        }
    }

    fun stopProducing() {
        _state.value.project?.let { jobs.cancelUniqueWork(RenderWorker.workName(it.id)) }
    }

    fun openScenes() {
        _state.value.project?.let { _open.trySend(AiVideoStudioDestinations.sceneEditorRoute(it.id)) }
    }

    /** Im Hintergrund würde das Modell nur Speicher belegen. */
    fun rest() {
        resting?.cancel()
        resting = viewModelScope.launch {
            delay(60_000)
            if (_state.value.busy == null) {
                warming?.cancel()
                brain.sleep()
            }
        }
    }

    override fun onCleared() {
        brain.sleep()
    }
}
