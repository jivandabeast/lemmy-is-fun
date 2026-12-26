package dev.lif.app

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Test

class FormattingTest {
    /** `|` marks the cursor, or both ends of the selection. */
    private fun field(marked: String): TextFieldValue {
        val from = marked.indexOf('|')
        val to = marked.lastIndexOf('|').let { if (it == from) from else it - 1 }
        return TextFieldValue(marked.replace("|", ""), TextRange(from, to))
    }

    private fun TextFieldValue.marked() = StringBuilder(text).insert(selection.max, "|")
        .apply { if (!selection.collapsed) insert(selection.min, "|") }.toString()

    @Test fun `wraps the selection and keeps it selected`() =
        assertEquals("a **|bc|** d", field("a |bc| d").wrap("**").marked())

    @Test fun `puts the cursor between empty markers`() = assertEquals("a *|*", field("a |").wrap("*").marked())

    @Test fun `quotes every line on lines of its own`() =
        assertEquals("Hi\n> one\n>\n> two\n\n|", field("Hi|").quote("one\n\ntwo\n").marked())

    @Test fun `spoilers start on a new line`() =
        assertEquals("a\n::: spoiler Spoiler\n|b|\n:::\n", field("a|b|").spoiler().marked())

    @Test fun `completes link addresses`() {
        assertEquals("[site](https://a.example)|", field("|").link("site", "a.example").marked())
        assertEquals("[http://b.example](http://b.example)|", field("|x|").link("", "http://b.example").marked())
    }
}
