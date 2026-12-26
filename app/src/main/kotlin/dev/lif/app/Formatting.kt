package dev.lif.app

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/** Puts markers around the selection, or around the cursor so typing continues between them. */
fun TextFieldValue.wrap(before: String, after: String = before): TextFieldValue {
    val (from, to) = selection.min to selection.max
    val chosen = text.substring(from, to)
    val end = from + before.length + chosen.length
    return TextFieldValue(
        text.replaceRange(from, to, before + chosen + after),
        if (chosen.isEmpty()) TextRange(end) else TextRange(from + before.length, end),
    )
}

/** Lemmy's fold-out block, with the selection inside. */
fun TextFieldValue.spoiler(): TextFieldValue = onOwnLines("::: spoiler Spoiler\n", "\n:::\n")

/** Adds [quoted] as a quotation at the cursor, leaving the cursor below it. */
fun TextFieldValue.quote(quoted: String): TextFieldValue {
    val block = quoted.trim().lines().joinToString("\n") { "> $it".trimEnd() } + "\n\n"
    return copy(selection = TextRange(selection.max)).onOwnLines(block, "")
}

fun TextFieldValue.link(label: String, address: String): TextFieldValue {
    val url = address.trim().let { if ("://" in it) it else "https://$it" }
    val added = "[${label.trim().ifEmpty { url }}]($url)"
    return TextFieldValue(
        text.replaceRange(selection.min, selection.max, added), TextRange(selection.min + added.length),
    )
}

private fun TextFieldValue.onOwnLines(before: String, after: String): TextFieldValue {
    val start = text.substring(0, selection.min)
    return wrap((if (start.isEmpty() || start.endsWith("\n")) "" else "\n") + before, after)
}
