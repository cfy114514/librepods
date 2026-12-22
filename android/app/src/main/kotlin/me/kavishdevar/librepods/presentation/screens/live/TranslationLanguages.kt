package me.kavishdevar.librepods.presentation.screens.live

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.translation.TranslationPair
import java.util.Locale

/** Only installed directions are valid. An inverse language pair may require its own download. */
internal class TranslationLanguages(available: List<TranslationPair>, private val locale: Locale) {
    private fun name(tag: String) = Locale.forLanguageTag(tag).getDisplayName(locale)
    val pairs = available.filter {
        it.source.isNotBlank() && it.target.isNotBlank() && !it.source.equals(it.target, ignoreCase = true)
    }.distinct().sortedWith(compareBy({ name(it.source) }, { name(it.target) }, { it.source }, { it.target }))

    fun choose(source: String?, target: String?): TranslationPair? =
        pairs.firstOrNull { it.source == source && it.target == target }
            ?: pairs.firstOrNull { it.source == source && Locale.forLanguageTag(it.target).language == locale.language }
            ?: pairs.firstOrNull { it.source == source }
            ?: pairs.firstOrNull { it.target == target }
            ?: pairs.firstOrNull {
                Locale.forLanguageTag(it.target).language == locale.language &&
                    Locale.forLanguageTag(it.source).language == "en"
            }
            ?: pairs.firstOrNull { Locale.forLanguageTag(it.target).language == locale.language }
            ?: pairs.firstOrNull()

    fun reversed(selected: TranslationPair?) = pairs.firstOrNull {
        it.source == selected?.target && it.target == selected.source
    }
}

@Composable
internal fun TranslationLanguagesPicker(
    languages: TranslationLanguages,
    selected: TranslationPair?,
    enabled: Boolean,
    select: (TranslationPair) -> Unit
) {
    var choosingSource by remember(enabled, languages) { mutableStateOf<Boolean?>(null) }
    val selectable = enabled && selected != null
    val reverse = languages.reversed(selected)
    StyledList {
        styledListItem(
            contentText = stringResource(R.string.translation_source),
            supportingText = languageName(selected?.source),
            enabled = selectable,
            onClick = { choosingSource = if (choosingSource == true) null else true }
        )
        styledListItem(
            contentText = stringResource(R.string.translation_target),
            supportingText = languageName(selected?.target),
            enabled = selectable,
            onClick = { choosingSource = if (choosingSource == false) null else false }
        )
        if (reverse != null && selectable) styledListItem(
            contentText = stringResource(R.string.translation_swap),
            onClick = { choosingSource = null; select(reverse) }
        )
    }
    choosingSource?.let { source ->
        val options = if (source) languages.pairs.map { it.source }.distinct()
            else languages.pairs.filter { it.source == selected?.source }.map { it.target }
        StyledList(title = stringResource(if (source) R.string.translation_source else R.string.translation_target)) {
            options.forEach { tag ->
                styledListItem(
                    contentText = languageName(tag),
                    selected = tag == (if (source) selected?.source else selected?.target),
                    onClick = {
                        val next = if (source) languages.choose(tag, selected?.target)
                            else languages.choose(selected?.source, tag)
                        if (next != null) select(next)
                        choosingSource = null
                    }
                )
            }
        }
    }
}

internal fun languageName(tag: String?): String = if (tag == null) "—"
    else Locale.forLanguageTag(tag).getDisplayName(Locale.getDefault()).ifBlank { tag }
