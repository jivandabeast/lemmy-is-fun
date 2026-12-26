package dev.lif.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import dev.lif.lemmy.LinkTarget
import dev.lif.lemmy.resolveLink
import org.commonmark.ext.autolink.AutolinkExtension
import org.commonmark.ext.gfm.strikethrough.Strikethrough
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TableRow
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.node.AbstractVisitor
import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.Code
import org.commonmark.node.Emphasis
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.Image
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Link
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.Text as TextNode
import org.commonmark.node.ThematicBreak
import org.commonmark.parser.Parser
import org.commonmark.renderer.text.LineBreakRendering
import org.commonmark.renderer.text.TextContentRenderer

sealed interface MarkdownPart {
    data class Body(val text: String) : MarkdownPart
    data class Spoiler(val title: String, val text: String) : MarkdownPart
}

private val spoilerStart = Regex("""^\s*:::\s*spoiler\b\s*(.*)$""")
private val spoilerEnd = Regex("""^\s*:::\s*$""")

/** Lemmy spoilers are `::: spoiler Title` ... `:::`, which CommonMark doesn't know about. */
fun splitSpoilers(text: String): List<MarkdownPart> {
    val parts = mutableListOf<MarkdownPart>()
    val lines = text.lines()
    val body = mutableListOf<String>()
    fun flush() {
        if (body.any { it.isNotBlank() }) parts += MarkdownPart.Body(body.joinToString("\n"))
        body.clear()
    }
    var i = 0
    while (i < lines.size) {
        val start = spoilerStart.find(lines[i])
        if (start == null) {
            body += lines[i++]
            continue
        }
        flush()
        val end = (i + 1..lines.lastIndex).firstOrNull { spoilerEnd.matches(lines[it]) } ?: lines.size
        parts += MarkdownPart.Spoiler(
            start.groupValues[1].trim().ifEmpty { "spoiler" },
            lines.subList(i + 1, end).joinToString("\n"),
        )
        i = end + 1
    }
    flush()
    return parts
}

private val parser: Parser = listOf(
    StrikethroughExtension.builder().requireTwoTildes(true).build(),
    AutolinkExtension.create(),
    TablesExtension.create(),
).let { Parser.builder().extensions(it).build() }

private val plain = TextContentRenderer.builder().lineBreakRendering(LineBreakRendering.COMPACT).build()

/** Text without formatting, for previews. */
fun plainText(markdown: String): String {
    val document = parser.parse(markdown)
    val links = mutableListOf<Node>()
    document.accept(object : AbstractVisitor() {
        override fun visit(link: Link) { links += link; visitChildren(link) }
        override fun visit(image: Image) { links += image }
    })
    // Keep a link's words but not its address.
    links.forEach { link ->
        if (link is Link) link.children().toList().forEach(link::insertBefore)
        link.unlink()
    }
    return plain.render(document).trim()
}

/** `!community@server` or `@person@server`. */
private val mention = Regex("""(?<![\w/])[!@][A-Za-z0-9_]+@[A-Za-z0-9-]+(?:\.[A-Za-z0-9-]+)+""")

private fun Node.children() = generateSequence(firstChild) { it.next }

@Composable
fun Markdown(text: String, modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.bodyMedium) {
    val parts = remember(text) { splitSpoilers(text) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        parts.forEach { part ->
            when (part) {
                is MarkdownPart.Body -> Blocks(remember(part.text) { parser.parse(part.text) }, style)
                is MarkdownPart.Spoiler -> Spoiler(part, style)
            }
        }
    }
}

@Composable
private fun Spoiler(part: MarkdownPart.Spoiler, style: TextStyle) {
    var open by rememberSaveable(part.title, part.text) { mutableStateOf(false) }
    Text(
        (if (open) "▾ " else "▸ ") + part.title,
        Modifier.clickable { open = !open }.padding(vertical = 4.dp),
        style = style, fontWeight = FontWeight.Bold,
    )
    if (open) Markdown(part.text, Modifier.padding(start = 12.dp), style)
}

@Composable
private fun Blocks(parent: Node, style: TextStyle) {
    val opener = LocalLinkOpener.current
    val linkColor = MaterialTheme.colorScheme.primary
    val codeColor = LocalListColors.current.panel
    val barColor = MaterialTheme.colorScheme.outlineVariant

    @Composable
    fun inline(node: Node): AnnotatedString =
        remember(node, linkColor, codeColor, opener) { inlineText(node.children().toList(), linkColor, codeColor) { opener(it, null) } }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        parent.children().forEach { node ->
            when (node) {
                is Heading -> Text(
                    inline(node), fontWeight = FontWeight.Bold,
                    style = style.copy(fontSize = style.fontSize * (1.4f - 0.08f * (node.level - 1)).coerceAtLeast(1f)),
                )
                is BlockQuote -> Column(
                    Modifier
                        .drawBehind { drawRect(barColor, size = Size(3.dp.toPx(), size.height)) }
                        .padding(start = 10.dp),
                ) { Blocks(node, style.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)) }
                is BulletList -> node.children().forEach { ListItem("•", it, style) }
                is OrderedList -> node.children().forEachIndexed { i, item ->
                    ListItem("${(node.markerStartNumber ?: 1) + i}.", item, style)
                }
                is FencedCodeBlock -> CodeBlock(node.literal, style)
                is IndentedCodeBlock -> CodeBlock(node.literal, style)
                is ThematicBreak -> HorizontalDivider()
                is HtmlBlock -> Text(node.literal, style = style)
                is TableBlock -> Column(Modifier.horizontalScroll(rememberScrollState())) {
                    node.children().flatMap { it.children() }.filterIsInstance<TableRow>().forEachIndexed { i, row ->
                        Row(Modifier.padding(vertical = 3.dp)) {
                            row.children().forEach { cell ->
                                Text(
                                    inline(cell), Modifier.width(140.dp).padding(end = 8.dp),
                                    style = style, fontWeight = if (i == 0) FontWeight.Bold else null,
                                )
                            }
                        }
                    }
                }
                else -> pieces(node).forEach { piece ->
                    when (piece) {
                        is Piece.Words -> {
                            val emoji = remember(piece) { emojiIn(piece.nodes) }
                            Text(
                                remember(piece, linkColor, codeColor, opener) { inlineText(piece.nodes, linkColor, codeColor) { opener(it, null) } },
                                style = style, inlineContent = emoji,
                            )
                        }
                        is Piece.Picture -> Picture(piece, style)
                    }
                }
            }
        }
    }
}

private sealed interface Piece {
    data class Words(val nodes: List<Node>) : Piece
    /** [link] is where a tap goes when the picture is itself a link. */
    data class Picture(val url: String, val alt: String, val link: String?) : Piece
}

private val Image.isPicture get() = !isEmoji && resolveLink(destination, "") !is LinkTarget.Video

/** Lemmy writes its custom emoji as pictures with this title. */
private val Image.isEmoji get() = title.orEmpty().startsWith("emoji")

private fun words(node: Node): String = if (node is TextNode) node.literal else node.children().joinToString("") { words(it) }

/** Splits a paragraph so that its pictures get lines of their own. */
private fun pieces(paragraph: Node): List<Piece> = buildList {
    val run = mutableListOf<Node>()
    fun flush() {
        val kept = run.dropWhile { it.isBreak }.dropLastWhile { it.isBreak }
        if (kept.any { it !is TextNode || it.literal.isNotBlank() }) add(Piece.Words(kept))
        run.clear()
    }
    paragraph.children().forEach { node ->
        val image = node as? Image ?: (node as? Link)?.firstChild?.takeIf { it.next == null } as? Image
        if (image != null && image.isPicture) {
            flush()
            add(Piece.Picture(image.destination, words(image), (node as? Link)?.destination))
        } else run += node
    }
    flush()
}

private val Node.isBreak get() = this is SoftLineBreak || this is HardLineBreak

private fun emojiIn(nodes: List<Node>): Map<String, InlineTextContent> = buildMap {
    fun visit(node: Node) {
        if (node is Image && node.isEmoji) put(node.destination, InlineTextContent(
            Placeholder(1.5.em, 1.5.em, PlaceholderVerticalAlign.Center),
        ) { AsyncImage(node.destination, words(node), Modifier.fillMaxSize()) })
        node.children().forEach(::visit)
    }
    nodes.forEach(::visit)
}

/** Sizes of pictures seen so far, so that scrolling back doesn't make the list jump. */
private val pictureSizes = mutableStateMapOf<String, IntSize>()

/** Tapping opens the picture full screen. One that can't be shown becomes a link. */
@Composable
private fun Picture(picture: Piece.Picture, style: TextStyle) {
    val opener = LocalLinkOpener.current
    val context = LocalContext.current
    val host = LocalActions.current.session.host
    val url = if (picture.url.startsWith("/")) "https://$host${picture.url}" else picture.url
    val open = { if (picture.link != null) opener(picture.link, null) else opener(url, "image/") }
    var failed by remember(url) { mutableStateOf(false) }
    if (failed) {
        Text(
            "[image${if (picture.alt.isBlank()) "" else ": " + picture.alt}]", Modifier.clickable { opener(picture.link ?: url, null) },
            color = MaterialTheme.colorScheme.primary, style = style, textDecoration = TextDecoration.Underline,
        )
        return
    }
    val size = pictureSizes[url]
    // Small pictures keep their size, and big ones shrink to fit the width and a good part of the screen's height.
    val shape = if (size == null) Modifier.fillMaxWidth().height(140.dp) else {
        val scale = minOf(1f, 420f / size.height)
        Modifier.width((size.width * scale).dp).aspectRatio(size.width.toFloat() / size.height)
    }
    AsyncImage(
        // A fixed request size keeps the measured size independent of the space it is shown in.
        remember(url) { ImageRequest.Builder(context).data(sizedImage(url, 1080)).size(1080, 2400).build() },
        contentDescription = picture.alt.ifBlank { "Image" },
        modifier = shape.background(LocalListColors.current.panel).clickable(onClickLabel = "Open image", onClick = open),
        onSuccess = { state -> pictureSizes[url] = state.result.image.run { IntSize(width.coerceAtLeast(1), height.coerceAtLeast(1)) } },
        onError = { failed = true },
    )
}

@Composable
private fun ListItem(marker: String, item: Node, style: TextStyle) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(marker, style = style)
        Blocks(item, style)
    }
}

@Composable
private fun CodeBlock(code: String, style: TextStyle) {
    Text(
        code.trimEnd(), style = style, fontFamily = FontFamily.Monospace, softWrap = false,
        modifier = Modifier
            .background(LocalListColors.current.panel)
            .horizontalScroll(rememberScrollState())
            .padding(8.dp),
    )
}

private fun inlineText(nodes: List<Node>, linkColor: Color, codeColor: Color, open: (String) -> Unit) = buildAnnotatedString {
    val styles = TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline))

    fun link(url: String, content: () -> Unit) =
        withLink(LinkAnnotation.Clickable(url, styles) { open(url) }) { content() }

    fun visit(node: Node, inLink: Boolean) {
        val each = { node.children().forEach { visit(it, inLink) } }
        when (node) {
            is TextNode -> {
                var from = 0
                if (!inLink) mention.findAll(node.literal).forEach { match ->
                    append(node.literal.substring(from, match.range.first))
                    link(match.value) { append(match.value) }
                    from = match.range.last + 1
                }
                append(node.literal.substring(from))
            }
            is SoftLineBreak -> append(' ')
            is HardLineBreak -> append('\n')
            is Emphasis -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { each() }
            is StrongEmphasis -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { each() }
            is Strikethrough -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { each() }
            is Code -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeColor)) {
                append(node.literal)
            }
            is Link -> link(node.destination) { node.children().forEach { visit(it, true) } }
            is Image -> if (node.isEmoji) appendInlineContent(node.destination, node.title) else {
                val label = { append("[image"); if (node.firstChild != null) { append(": "); each() }; append("]"); Unit }
                if (inLink) label() else link(node.destination) { label() }
            }
            is HtmlInline -> append(node.literal)
            else -> each()
        }
    }
    nodes.forEach { visit(it, false) }
}
