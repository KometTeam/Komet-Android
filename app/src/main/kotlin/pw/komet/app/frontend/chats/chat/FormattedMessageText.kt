package pw.komet.app.frontend.chats.chat

import pw.komet.app.frontend.widgets.ContentLottie
import pw.komet.app.core.config.ChatPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import pw.komet.app.frontend.widgets.unclippedBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import com.airbnb.lottie.compose.rememberLottieComposition
import com.airbnb.lottie.compose.LottieCompositionSpec
import androidx.compose.runtime.getValue
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.unit.em
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.Placeholder
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.ui.format.FormatRange
import pw.komet.app.ui.format.MessageFormatting
import pw.komet.app.ui.format.TextBlock
import pw.komet.app.ui.format.TextFormat
import pw.komet.app.ui.format.TextTarget

internal val BodyFontSize = 16.sp
internal val BodyLineHeight = 20.8.sp

/** A drawn paragraph: the styled text plus where its tappable pieces sit inside it. */
internal class FormattedParagraph(
    val quote: Boolean,
    val text: AnnotatedString,
    val targets: List<TargetSpan>,
    /** The ANIMOJI runs' animations, keyed as the text's inline content names them. */
    val animoji: Map<String, String> = emptyMap(),
)

internal class TargetSpan(val start: Int, val end: Int, val target: TextTarget)

@Composable
internal fun rememberFormattedBody(
    text: String,
    formats: List<FormatRange>,
    accent: Color,
    baseColor: Color,
): List<FormattedParagraph> = remember(text, formats, accent, baseColor) {
    MessageFormatting.blocks(text, formats).map { paragraph(it, accent, baseColor) }
}

/** The inline form the original uses for previews: one styled line, no tap targets. */
@Composable
internal fun rememberInlineBody(
    text: String,
    formats: List<FormatRange>,
    accent: Color,
    baseColor: Color,
): AnnotatedString = remember(text, formats, accent, baseColor) {
    val builder = AnnotatedString.Builder()
    for (piece in MessageFormatting.pieces(text, formats)) {
        val start = builder.length
        builder.append(piece.text)
        builder.addStyle(spanStyle(piece.formats, accent, baseColor), start, builder.length)
    }
    builder.toAnnotatedString()
}

private fun paragraph(block: TextBlock, accent: Color, baseColor: Color): FormattedParagraph {
    val builder = AnnotatedString.Builder()
    val targets = mutableListOf<TargetSpan>()
    val animoji = mutableMapOf<String, String>()
    for (piece in block.pieces) {
        val start = builder.length
        val animojiUrl = piece.animojiUrl
        if (animojiUrl != null) {
            val id = ANIMOJI_INLINE_PREFIX + animojiUrl
            animoji[id] = animojiUrl
            builder.appendInlineContent(id, piece.text)
        } else {
            builder.append(piece.text)
        }
        builder.addStyle(spanStyle(piece.formats, accent, baseColor), start, builder.length)
        piece.target?.let { targets += TargetSpan(start, builder.length, it) }
    }
    return FormattedParagraph(block.quote, builder.toAnnotatedString(), targets, animoji)
}

private const val ANIMOJI_INLINE_PREFIX = "animoji:"

/**
 * The original's inline `WidgetSpan`: an animoji in text is its animation in a box 1.5 times
 * the font size, the emoji itself standing in until the animation is in.
 */
internal fun FormattedParagraph.inlineContent(): Map<String, InlineTextContent> =
    animoji.mapValues { (_, url) ->
        InlineTextContent(Placeholder(1.5.em, 1.5.em, PlaceholderVerticalAlign.Center)) { emoji ->
            AnimojiAnimation(url, emoji, Modifier.fillMaxSize())
        }
    }

/** A looping animoji from its Lottie address, or [fallback] as text until it loads; still when autoplay is off. */
@Composable
internal fun AnimojiAnimation(url: String, fallback: String, modifier: Modifier) {
    val composition by rememberLottieComposition(LottieCompositionSpec.Url(url))
    val loaded = composition
    if (loaded == null) {
        Box(modifier, contentAlignment = Alignment.Center) { Text(fallback) }
    } else {
        ContentLottie(
            composition = loaded,
            modifier = modifier,
            cacheKey = url,
            isPlaying = ChatPreferences[ChatPreferences.Flag.AUTOPLAY_ANIMOJI],
        )
    }
}

/** Mirrors the original's `applyTextFormats`: a link is underlined, only a mention is coloured. */
private fun spanStyle(
    formats: Set<TextFormat>,
    accent: Color,
    baseColor: Color,
    quoteBackground: Color = Color.Unspecified,
): SpanStyle {
    if (formats.isEmpty()) return SpanStyle()
    val heading = TextFormat.Heading in formats
    val decorations = buildList {
        if (TextFormat.Underline in formats || TextFormat.Link in formats) {
            add(TextDecoration.Underline)
        }
        if (TextFormat.Strikethrough in formats) add(TextDecoration.LineThrough)
    }
    return SpanStyle(
        color = when {
            TextFormat.UserMention in formats -> accent
            TextFormat.Quote in formats -> baseColor.copy(alpha = 0.85f)
            else -> Color.Unspecified
        },
        background = if (TextFormat.Quote in formats) quoteBackground else Color.Unspecified,
        fontSize = if (heading) BodyFontSize * 1.08f else TextUnit.Unspecified,
        fontWeight = if (heading || TextFormat.Strong in formats) FontWeight.Bold else null,
        fontStyle = if (TextFormat.Emphasized in formats) FontStyle.Italic else null,
        fontFamily = if (TextFormat.Monospaced in formats) FontFamily.Monospace else null,
        textDecoration = if (decorations.isEmpty()) null else TextDecoration.combine(decorations),
    )
}

/**
 * What the composer draws while a message is written. A text field has no block layout, so
 * QUOTE is a tinted run here rather than a plate of its own, as in the original.
 */
@Composable
internal fun rememberComposerBody(
    text: String,
    ranges: List<FormatRange>,
    revision: Int,
    accent: Color,
    baseColor: Color,
): AnnotatedString = remember(text, revision, accent, baseColor) {
    val builder = AnnotatedString.Builder()
    val quoteBackground = baseColor.copy(alpha = 0.12f)
    for (piece in MessageFormatting.pieces(text, ranges, detectEntities = false)) {
        val start = builder.length
        builder.append(piece.text)
        builder.addStyle(
            spanStyle(piece.formats, accent, baseColor, quoteBackground),
            start,
            builder.length,
        )
    }
    builder.toAnnotatedString()
}

/** The quote paragraph: a tinted rounded block with the quote glyph in its top-right corner. */
@Composable
internal fun QuoteParagraph(baseColor: Color, content: @Composable (Modifier) -> Unit) {
    Box(
        Modifier
            .background(baseColor.copy(alpha = 0.12f), RoundedCornerShape(10.dp))
            .padding(start = 9.dp, top = 5.dp, end = 9.dp, bottom = 6.dp),
    ) {
        content(Modifier.padding(end = QuoteGlyphSize + 2.dp))
        SymbolIcon(
            Symbols.format_quote,
            color = baseColor.copy(alpha = 0.55f),
            size = QuoteGlyphSize,
            fill = true,
            modifier = Modifier.align(Alignment.TopEnd),
        )
    }
}

private val QuoteGlyphSize = 13.6.dp

/** Where a drawn paragraph sits on screen, so the row's single gesture handler can hit-test it. */
internal class TextRegion {
    var coordinates: LayoutCoordinates? = null
    var layout: TextLayoutResult? = null
    var targets: List<TargetSpan> = emptyList()

    fun targetAt(point: Offset): TextTarget? {
        val placed = layout ?: return null
        if (targets.isEmpty()) return null
        val bounds = coordinates?.takeIf { it.isAttached }?.unclippedBounds() ?: return null
        if (!bounds.contains(point)) return null
        val offset = placed.getOffsetForPosition(point - bounds.topLeft)
        return targets.firstOrNull { offset >= it.start && offset < it.end }?.target
    }
}
