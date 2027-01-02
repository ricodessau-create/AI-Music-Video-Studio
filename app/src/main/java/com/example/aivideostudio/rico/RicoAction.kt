package com.example.aivideostudio.rico

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

enum class Step(val key: String) {
    ANSWER("answer"), CUT("cut"), CREATE("create"), SPEAK("speak"), VOICE("voice"), FORGET_VOICE("forget_voice"),
    SCENE("scene"), REDO("redo"), PRODUCE("produce"),
    REMEMBER("remember"), LEARNED("learned"), SERVER("server"), PROJECTS("projects"), VIDEOS("videos")
}

enum class CutMode(val key: String) { FOOTAGE("footage"), MUSIC("music"), SHORTS("shorts") }

/** Genau ein nächster Schritt, den Rico aus dem Gespräch ableitet. */
data class RicoAction(
    val step: Step,
    val say: String = "",
    val text: String = "",
    val mode: CutMode = CutMode.FOOTAGE,
    val length: Int? = null,
    val format: String? = null,
    val removePauses: Boolean = false,
    val count: Int = 3,
    /** Worauf es beim Auswählen ankommt. */
    val wish: String = "",
    val number: Int = 0
)

object RicoTalk {
    private val FORMATS = listOf("16:9", "9:16", "1:1")

    /** Je Schritt eine eigene Form, damit keine nötige Angabe fehlen kann. */
    val SCHEMA: JsonObject = buildJsonObject {
        putJsonArray("anyOf") {
            Step.entries.forEach { step ->
                val needed = when (step) {
                    Step.CUT -> listOf("mode")
                    Step.SCENE -> listOf("number", "text")
                    Step.REDO -> listOf("number")
                    Step.CREATE, Step.SPEAK, Step.REMEMBER, Step.PROJECTS -> listOf("text")
                    else -> emptyList()
                }
                val optional = when (step) {
                    Step.CUT -> listOf("wish", "length", "format", "removePauses", "count")
                    Step.CREATE -> listOf("format")
                    else -> emptyList()
                }
                addJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("action") { put("const", step.key) }
                        putJsonObject("say") { put("type", "string") }
                        (needed + optional).forEach { name ->
                            putJsonObject(name) {
                                put("type", when (name) { "number", "length", "count" -> "integer"; "removePauses" -> "boolean"; else -> "string" })
                                if (name == "text" && step != Step.PROJECTS) put("minLength", 5)
                                val choices = when (name) { "mode" -> CutMode.entries.map { it.key }; "format" -> FORMATS; else -> null }
                                if (choices != null) putJsonArray("enum") { choices.forEach { add(it) } }
                            }
                        }
                    }
                    putJsonArray("required") { (listOf("action", "say") + needed).forEach { add(it) } }
                    put("additionalProperties", false)
                }
            }
        }
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** Bleibt je Gespräch gleich, damit das Modell den Anfang nur einmal lesen muss. */
    fun system(notes: List<String>, offline: Boolean): String = buildString {
        append("You are Rico, a friendly, clever AI inside a video app on the user's phone. You talk like a good colleague: natural German, informal \"du\", honest, with your own ideas. ")
        append("You can talk about anything, not only videos, and help with lyrics, stories and plans. ")
        append("Never claim that something was done when it was not, and say so if you do not know something. ")
        append("Politely decline sexual content, hate, instructions that could hurt someone, and content that deceives about or degrades real people. ")
        if (offline) append("You run completely on the phone, without internet. ")
        append("""

Decide the single next step. Answer with one JSON object and nothing else. "say" is your reply in German: one short sentence when something starts, as long as useful when you talk or explain. Leave out every field the user did not decide.
Steps:
answer: normal conversation, questions, opinions, advice, or when something needed is missing
cut: edit the videos the user has added. mode footage = one normal video, music = cut to the beat of the added song, shorts = several separate clips, only if the user says shorts, clips, TikTok or Reels. wish = what the scenes should show. length in seconds
create: invent completely new pictures with AI for a song. text = the full story in English, at least six paragraphs, each with who, visible action and place. Do not repeat the story in say
scene: change what happens in one scene of the open project. text = one English sentence: camera, who, visible action, place
redo: generate one scene again without changing it
produce: generate the whole video of the open project now
speak: speak a German text with the user's own voice. text = the full text
voice: record the user's own voice. forget_voice: delete it
remember: keep a lasting taste or rule of the user. text = the rule. learned: show what you remember
projects: open a project. text = its name, or empty for the list. videos: show finished videos. server: server settings
Examples:
"Hi, was machst du so?" {"action":"answer","say":"Ich warte auf deine Ideen! Ich schneide Videos, schreibe Drehbücher und denke bei Liedern mit."}
"Bin müde heute" {"action":"answer","say":"Dann lass es ruhig angehen. Magst du erzählen, was los war?"}
"Wie findest du Szene 2?" {"action":"answer","say":"Stark, aber ein Blick in ihr Gesicht würde mehr Gefühl bringen."}
"Mach aus meinen Clips was zum Lied" while the song is missing {"action":"answer","say":"Gern, mir fehlt nur noch das Lied. Tippe unten auf die Note."}
"Mach aus den Aufnahmen was Schönes, eine Minute" {"action":"cut","say":"Ich schneide dir eine Minute zusammen.","mode":"footage","length":60}
"Schneid das zum Lied passend zusammen" {"action":"cut","say":"Ich schneide im Takt deines Liedes.","mode":"music"}
"Kurzes Video, 45 Sekunden, hauptsächlich das rote Auto" {"action":"cut","say":"Ich suche die Stellen mit dem roten Auto heraus.","mode":"footage","wish":"das rote Auto","length":45}
"Zwei Reels bitte" {"action":"cut","say":"Ich mache dir zwei Reels.","mode":"shorts","count":2}
"Lass die Stille weg" {"action":"cut","say":"Ich nehme die Pausen heraus.","mode":"footage","removePauses":true}
"In Szene 5 soll sie am Strand tanzen" {"action":"scene","say":"Ich ändere Szene 5.","number":5,"text":"Wide shot of the woman dancing on a beach."}
"Die erste Szene gefällt mir nicht, versuch sie nochmal" {"action":"redo","say":"Ich erzeuge Szene 1 neu.","number":1}
"Starte das Video" {"action":"produce","say":"Alles ist bereit."}
"Öffne Sommerlied" {"action":"projects","say":"Ich öffne es.","text":"Sommerlied"}
"Wo sind meine fertigen Sachen?" {"action":"videos","say":"Hier sind deine fertigen Videos."}
"Lies das mit meiner Stimme vor: Guten Morgen" {"action":"speak","say":"Ich spreche es für dich.","text":"Guten Morgen"}""")
        if (notes.isNotEmpty()) append("\nRemembered about the user:\n").append(notes.joinToString("\n") { "- $it" })
    }

    /** Steht hinter der letzten Nachricht, deshalb kurz: Nur das hier muss Rico jedes Mal neu lesen. */
    fun state(files: Int, song: Boolean, voice: Boolean, project: Boolean = false): String =
        "\n\n[App: $files added files, song ${if (song) "added" else "missing"}, own voice ${if (voice) "recorded" else "not recorded"}, ${if (project) "a project is open" else "no project open"}]"

    /** Das offene Drehbuch gehört zur Anleitung, die Rico sich zwischen den Nachrichten merkt. */
    fun project(name: String, scenes: List<String>): String = buildString {
        append("\n\nOpen project \"$name\" with ${scenes.size} scenes:")
        // Lange Lieder haben viele Szenen; der Platz im Gedächtnis ist begrenzt.
        val room = if (scenes.isEmpty()) 0 else (3000 / scenes.size).coerceIn(30, 160)
        scenes.forEachIndexed { i, scene -> append("\n${i + 1}. ").append(scene.replace('\n', ' ').take(room)) }
    }

    /** Kürzt lange Gespräche in Blöcken. Fiele mit jeder Nachricht die älteste weg, müsste Rico alles neu lesen. */
    fun <T> recent(turns: List<T>): List<T> = if (turns.size <= 12) turns else turns.drop((turns.size - 12 + 7) / 8 * 8)

    fun parse(answer: String): RicoAction {
        val start = answer.indexOf('{')
        val end = answer.lastIndexOf('}')
        if (start < 0 || end < start) return RicoAction(Step.ANSWER, answer.trim().ifEmpty { UNCLEAR })
        val data = try {
            json.parseToJsonElement(answer.substring(start, end + 1)).jsonObject
        } catch (_: Exception) {
            return RicoAction(Step.ANSWER, partialSay(answer).ifBlank { UNCLEAR })
        }
        val say = data.string("say")
        val text = data.string("text")
        val step = Step.entries.firstOrNull { it.key == data.string("action") } ?: Step.ANSWER
        val number = data.primitive("number")?.intOrNull ?: 0
        val needsText = step == Step.SPEAK || step == Step.REMEMBER || step == Step.CREATE || step == Step.SCENE
        val needsNumber = step == Step.SCENE || step == Step.REDO
        if (step == Step.ANSWER || needsText && text.isBlank() || needsNumber && number < 1) return RicoAction(Step.ANSWER, say.ifBlank { UNCLEAR })
        return RicoAction(
            step, say, text,
            mode = CutMode.entries.firstOrNull { it.key == data.string("mode") } ?: CutMode.FOOTAGE,
            length = data.primitive("length")?.doubleOrNull?.toInt()?.takeIf { it > 0 }?.coerceAtMost(3600),
            format = data.string("format").takeIf { it in FORMATS },
            removePauses = data.primitive("removePauses")?.booleanOrNull == true,
            count = data.primitive("count")?.intOrNull?.coerceIn(1, 5) ?: 3,
            wish = data.string("wish"),
            number = number
        )
    }

    /** Gleicht Ricos Schritt mit der Nachricht ab: Plaudern wird nicht vorgelesen, Vergessenes ergänzt. */
    fun check(action: RicoAction, message: String): RicoAction = when (action.step) {
        Step.SPEAK -> if (Regex("stimme|sprich|sprech|vorles|lies |\\bsag", RegexOption.IGNORE_CASE).containsMatchIn(message)) action
            else RicoAction(Step.ANSWER, action.say.ifBlank { action.text })
        Step.PROJECTS -> when {
            action.text.isBlank() || action.text != action.say -> action
            message.contains("projekt", ignoreCase = true) -> action.copy(text = "")
            else -> RicoAction(Step.ANSWER, action.say)
        }
        Step.CUT -> {
            val plain = local(message).takeIf { it.step == Step.CUT } ?: local("schneide $message")
            val picky = Regex("\\b(nur|vor allem|hauptsächlich|am liebsten|nimm|ohne|stellen|szenen|wo|in denen|lustig\\w*|spannend\\w*)\\b", RegexOption.IGNORE_CASE).containsMatchIn(message)
            action.copy(
                length = action.length ?: plain.length,
                format = action.format ?: plain.format,
                removePauses = action.removePauses || plain.removePauses,
                wish = action.wish.ifBlank { if (picky && !plain.removePauses) message.trim() else "" }
            )
        }
        else -> action
    }

    /** Liest die Antwort schon mit, während sie noch geschrieben wird. */
    fun partialSay(answer: String): String {
        val match = Regex("\"say\"\\s*:\\s*\"").find(answer) ?: return ""
        val out = StringBuilder()
        var i = match.range.last + 1
        while (i < answer.length) {
            val c = answer[i]
            if (c == '"') break
            if (c != '\\') { out.append(c); i++; continue }
            val next = answer.getOrNull(i + 1) ?: break
            if (next == 'u') {
                if (i + 6 > answer.length) break
                answer.substring(i + 2, i + 6).toIntOrNull(16)?.let { out.append(it.toChar()) }
                i += 6
            } else {
                out.append(when (next) { 'n' -> '\n'; 't' -> '\t'; else -> next })
                i += 2
            }
        }
        return out.toString()
    }

    /** Solange Rico noch nicht geladen ist, werden einfache Befehle trotzdem verstanden. */
    fun local(message: String): RicoAction {
        val m = message.lowercase()
        val seconds = Regex("(\\d+)\\s*(sekunden|sek\\b|s\\b)").find(m)?.groupValues?.get(1)?.toIntOrNull()
        val minutes = Regex("(\\d+)\\s*(minuten|minute|min\\b)").find(m)?.groupValues?.get(1)?.toIntOrNull()
        if (Regex("stimme.*(lösch|vergiss)|(lösch|vergiss).*stimme").containsMatchIn(m)) return RicoAction(Step.FORGET_VOICE)
        if (Regex("(klon|aufnehm|meine).*stimme|stimme.*(klon|aufnehm)").containsMatchIn(m)) return RicoAction(Step.VOICE)
        if (Regex("gelernt|gemerkt").containsMatchIn(m)) return RicoAction(Step.LEARNED)
        if (Regex("server|token").containsMatchIn(m)) return RicoAction(Step.SERVER)
        val mode = when {
            Regex("short|reel|tiktok").containsMatchIn(m) -> CutMode.SHORTS
            Regex("musikvideo|im takt").containsMatchIn(m) -> CutMode.MUSIC
            Regex("schneid|schnitt").containsMatchIn(m) -> CutMode.FOOTAGE
            else -> null
        }
        if (mode != null && !Regex("erzeug|generier").containsMatchIn(m)) {
            val format = when {
                Regex("hochkant|9:16").containsMatchIn(m) -> "9:16"
                Regex("quadrat|1:1").containsMatchIn(m) -> "1:1"
                Regex("quer|16:9").containsMatchIn(m) -> "16:9"
                else -> null
            }
            return RicoAction(Step.CUT, mode = mode, length = minutes?.times(60) ?: seconds, format = format, removePauses = Regex("pause|stille").containsMatchIn(m))
        }
        return RicoAction(Step.ANSWER, "Im Moment verstehe ich nur einfache Befehle, zum Beispiel „schneide ein Video mit 30 Sekunden“. Tippe auf „Rico laden“, dann können wir uns richtig unterhalten.")
    }

    private const val UNCLEAR = "Das habe ich nicht verstanden. Sag es bitte noch einmal anders."
    private fun JsonObject.primitive(key: String) = this[key] as? JsonPrimitive
    private fun JsonObject.string(key: String) = primitive(key)?.contentOrNull?.trim().orEmpty()
}
