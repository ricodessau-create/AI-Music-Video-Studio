package com.example.aivideostudio.render

/** Wählt das Offline-Motiv nach dem Text der Szene. */
enum class BackdropMotif(private val words: List<String>) {
    SHIELDWALL(listOf("shieldwall", "shield wall", "shields", "warriors", "army", "schild", "krieger")),
    FORTRESS(listOf("fortress", "gate", "castle", "settlement", "festung", "burg", "palisade")),
    FOREST(listOf("forest", "woods", "pine", "tree", "wald", "bäume", "tannen")),
    COAST(listOf("coast", "sea", "ocean", "waves", "shore", "küste", "meer", "wellen")),
    MOUNTAINS(listOf("mountain", "cliff", "peak", "wasteland", "landscape", "horizon", "berg", "klippe", "gebirge"));

    companion object {
        /** null = kein passendes Wort, dann wechseln sich die bisherigen Motive ab. */
        fun from(text: String): BackdropMotif? =
            entries.firstOrNull { motif ->
                motif.words.any { Regex("\\b" + Regex.escape(it) + "(s|es|e|n|en|line|lines)?\\b", RegexOption.IGNORE_CASE).containsMatchIn(text) }
            }
    }
}
