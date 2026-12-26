package me.kavishdevar.librepods.data

import java.text.Normalizer

/** Build the search text once, off the UI thread, alongside the launchable apps. */
internal class StemShortcutCatalog(options: List<StemShortcutOption>) {
    private val index = options.map { option -> option to fold(option.label + " " + option.detail) }

    fun filter(text: String, selected: StemShortcutTarget?): List<StemShortcutOption> {
        val words = fold(text).split(whitespace).filter { it.isNotEmpty() }
        val matches = ArrayList<StemShortcutOption>(index.size)
        var active: StemShortcutOption? = null
        for ((option, keys) in index) {
            if (!words.all { it in keys }) continue
            if (option.target == selected) active = option else matches.add(option)
        }
        if (active != null) matches.add(0, active)
        return matches
    }

    private companion object {
        // Strip Latin diacritics, while keeping e.g. が and か distinct.
        val marks = Regex("(?<=\\p{IsLatin})\\p{M}+")
        val whitespace = Regex("\\s+")
        fun fold(text: String) = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFKD).replace(marks, "")
    }
}
