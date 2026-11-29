package space.nbtca.app.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import coil.compose.SubcomposeAsyncImageContent
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import space.nbtca.app.core.util.htmlUnescape
import space.nbtca.app.ui.theme.AppThemeColors
import space.nbtca.app.ui.theme.LocalWrapBlogCode

/**
 * Markdown 渲染：支持 1~6 级标题、段落、有序/无序列表、引用、代码块、分隔线、
 * 行内链图片（含被链接包裹的图片），以及行内粗体/斜体/代码/可点击链接。
 *
 * @param skipLeadingTitle 正文首行 H1 若与文章标题相同则跳过，避免标题重复。
 */
@Composable
internal fun rememberMarkdownBlocks(
    markdown: String,
    skipLeadingTitle: String
): List<MdBlock> {
    val blocks by produceState(emptyList<MdBlock>(), markdown, skipLeadingTitle) {
        value = withContext(Dispatchers.Default) {
            skipDuplicateTitle(parseMarkdownBlocks(markdown), skipLeadingTitle)
        }
    }
    return blocks
}

internal fun LazyListScope.articleMarkdown(blocks: List<MdBlock>) {
    items(blocks, contentType = { it.javaClass }) { block ->
        Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp)) { RenderBlock(block) }
    }
}

private fun skipDuplicateTitle(blocks: List<MdBlock>, title: String?): List<MdBlock> {
    if (title.isNullOrBlank()) return blocks
    val index = blocks.indexOfFirst { it !is MdBlock.Rule }
    if (index < 0) return blocks
    val first = blocks[index]
    return if (first is MdBlock.Heading && first.level == 1 &&
        first.text.trim().equals(title.trim(), ignoreCase = true)
    ) {
        blocks.filterIndexed { i, _ -> i != index }
    } else {
        blocks
    }
}

@Composable
private fun RenderBlock(block: MdBlock) {
    when (block) {
        is MdBlock.Heading -> Text(
            text = inline(block.text),
            fontSize = when (block.level) {
                1 -> 22.sp
                2 -> 19.sp
                else -> 17.sp
            },
            fontWeight = FontWeight.Bold,
            lineHeight = when (block.level) {
                1 -> 30.sp
                2 -> 27.sp
                else -> 24.sp
            },
            color = AppThemeColors.textPrimary
        )

        is MdBlock.Paragraph -> Text(
            text = inline(block.text),
            fontSize = 16.sp,
            lineHeight = 26.sp,
            color = AppThemeColors.textPrimary
        )

        is MdBlock.Bullet -> Row {
            Text("•", color = MaterialTheme.colorScheme.primary, fontSize = 16.sp, modifier = Modifier.padding(end = 8.dp))
            Text(
                text = inline(block.text),
                fontSize = 16.sp,
                lineHeight = 26.sp,
                color = AppThemeColors.textPrimary
            )
        }

        is MdBlock.Ordered -> Row {
            Text(
                text = "${block.number}.",
                color = MaterialTheme.colorScheme.primary,
                fontSize = 16.sp,
                modifier = Modifier.padding(end = 8.dp)
            )
            Text(
                text = inline(block.text),
                fontSize = 16.sp,
                lineHeight = 26.sp,
                color = AppThemeColors.textPrimary
            )
        }

        is MdBlock.Quote -> Row {
            Box(
                modifier = Modifier
                    .padding(end = 10.dp)
                    .width(3.dp)
                    .height(20.dp)
                    .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp))
            )
            Text(
                text = inline(block.text),
                fontSize = 15.sp,
                lineHeight = 24.sp,
                color = AppThemeColors.textSecondary
            )
        }

        is MdBlock.Code -> Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    MaterialTheme.colorScheme.surfaceContainer,
                    MaterialTheme.shapes.small
                )
                .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
        ) {
            val context = LocalContext.current
            var copied by remember(block.text) { mutableStateOf(false) }
            LaunchedEffect(copied) {
                if (copied) {
                    delay(2000)
                    copied = false
                }
            }
            DisableSelection {
                TextButton(modifier = Modifier.align(Alignment.End), onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("代码", block.text))
                    copied = true
                }) { Text(if (copied) "已复制" else "复制代码") }
            }
            val wrap = LocalWrapBlogCode.current
            Text(
                text = block.text,
                modifier = if (wrap) Modifier else Modifier.horizontalScroll(rememberScrollState()),
                softWrap = wrap,
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
                lineHeight = 20.sp,
                color = AppThemeColors.textPrimary
            )
        }

        is MdBlock.Image -> MarkdownImage(src = block.src, alt = block.alt)
        is MdBlock.Table -> MarkdownTable(block)

        MdBlock.Rule -> Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(AppThemeColors.divider)
        )
    }
}

@Composable
private fun MarkdownTable(table: MdBlock.Table) {
    val colors = MaterialTheme.colorScheme
    val weights = remember(table) {
        table.alignments.indices.map { col ->
            table.rows.maxOf { it.getOrNull(col).orEmpty().length }.coerceIn(7, 24)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val minimum = 80.dp
        val extra = (maxWidth - minimum * weights.size).coerceAtLeast(0.dp)
        val total = weights.sum().toFloat()
        Column(Modifier.horizontalScroll(rememberScrollState())) {
            table.rows.forEachIndexed { index, row ->
                Row(Modifier.height(IntrinsicSize.Min)) {
                    weights.forEachIndexed { col, weight ->
                        val header = index == 0
                        Box(Modifier.width(minimum + extra * (weight / total)).fillMaxHeight()
                            .background(if (header) colors.surfaceContainerHigh else colors.surface)
                            .border(0.5.dp, colors.outlineVariant).padding(8.dp)) {
                            Text(inline(row.getOrNull(col).orEmpty()), Modifier.fillMaxWidth(),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (header) FontWeight.Bold else FontWeight.Normal,
                                textAlign = table.alignments[col], color = colors.onSurface)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MarkdownImage(src: String, alt: String) {
    SubcomposeAsyncImage(
        model = src,
        contentDescription = alt,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp)),
        contentScale = ContentScale.FillWidth,
        loading = {
            Box(modifier = Modifier.fillMaxWidth().height(160.dp).background(AppThemeColors.surfaceElevated))
        },
        error = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(120.dp)
                    .background(AppThemeColors.surfaceElevated),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.BrokenImage,
                    contentDescription = alt,
                    tint = AppThemeColors.textSecondary
                )
            }
        },
        success = { SubcomposeAsyncImageContent() }
    )
}

/** 行内语法：**粗体**、*斜体*、`代码`、[链接](url)；图片在内联文本中直接略过（已按块渲染）。 */
@Composable
private fun inline(text: String): AnnotatedString {
    val colors = MaterialTheme.colorScheme
    val codeBg = colors.surfaceContainerHigh
    val accent = colors.primary
    return remember(text, codeBg, accent) { buildInline(text, codeBg, accent) }
}

private fun buildInline(raw: String, codeBg: Color, accent: Color): AnnotatedString {
    val text = htmlUnescape(raw)
    return buildAnnotatedString {
        var i = 0
        while (i < text.length) {
            when {
                text.startsWith("**", i) -> {
                    val end = text.indexOf("**", i + 2)
                    if (end > i + 2) {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                            append(text.substring(i + 2, end))
                        }
                        i = end + 2
                    } else {
                        append("**"); i += 2
                    }
                }

                text.startsWith("__", i) -> {
                    val end = text.indexOf("__", i + 2)
                    if (end > i + 2) {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                            append(text.substring(i + 2, end))
                        }
                        i = end + 2
                    } else {
                        append("__"); i += 2
                    }
                }

                text[i] == '*' -> {
                    val end = text.indexOf('*', i + 1)
                    if (end > i + 1) {
                        withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                            append(text.substring(i + 1, end))
                        }
                        i = end + 1
                    } else {
                        append('*'); i += 1
                    }
                }

                text[i] == '`' -> {
                    val end = text.indexOf('`', i + 1)
                    if (end > i + 1) {
                        withStyle(
                            SpanStyle(
                                fontFamily = FontFamily.Monospace,
                                background = codeBg,
                                color = accent,
                                fontSize = 15.sp
                            )
                        ) {
                            append(text.substring(i + 1, end))
                        }
                        i = end + 1
                    } else {
                        append('`'); i += 1
                    }
                }

                // 图片语法（可能还包在链接里）：整段跳过，避免出现多余的 "!" 与重复 alt。
                text.startsWith("![", i) -> {
                    val closeBracket = text.indexOf(']', i + 2)
                    val hasUrl = closeBracket > 0 && closeBracket + 1 < text.length && text[closeBracket + 1] == '('
                    if (hasUrl) {
                        val end = text.indexOf(')', closeBracket + 2)
                        if (end > 0) {
                            i = advancePastLinkWrapper(text, end + 1)
                        } else {
                            i = text.length
                        }
                    } else {
                        i += 2
                    }
                }

                text[i] == '[' -> {
                    val close = text.indexOf(']', i + 1)
                    val hasUrl = close > i + 1 && close + 1 < text.length && text[close + 1] == '('
                    if (hasUrl) {
                        val end = text.indexOf(')', close + 2)
                        if (end > close + 2) {
                            val label = text.substring(i + 1, close)
                            val url = text.substring(close + 2, end).trim()
                            withLink(
                                LinkAnnotation.Url(
                                    url = url,
                                    styles = TextLinkStyles(
                                        style = SpanStyle(
                                            color = accent,
                                            textDecoration = TextDecoration.Underline
                                        )
                                    )
                                )
                            ) {
                                append(label.ifEmpty { url })
                            }
                            i = end + 1
                        } else {
                            append(text[i]); i += 1
                        }
                    } else {
                        append(text[i]); i += 1
                    }
                }

                else -> {
                    append(text[i]); i += 1
                }
            }
        }
    }
}

/** 若图片外还包了一层 [![...](..)](..)，跳到外层右括号之后。 */
private fun advancePastLinkWrapper(text: String, afterImage: Int): Int {
    var index = afterImage
    if (index < text.length && text[index] == ']' &&
        index + 1 < text.length && text[index + 1] == '('
    ) {
        val end = text.indexOf(')', index + 2)
        if (end > 0) index = end + 1
    }
    return index
}

internal sealed interface MdBlock {
    data class Table(val rows: List<List<String>>, val alignments: List<TextAlign>) : MdBlock
    data class Heading(val level: Int, val text: String) : MdBlock
    data class Paragraph(val text: String) : MdBlock
    data class Bullet(val text: String) : MdBlock
    data class Ordered(val number: String, val text: String) : MdBlock
    data class Quote(val text: String) : MdBlock
    data class Code(val text: String) : MdBlock
    data class Image(val alt: String, val src: String) : MdBlock
    data object Rule : MdBlock
}

private val FENCE: String = String(charArrayOf('`', '`', '`'))
private val HEADING = Regex("^(#{1,6})\\s+(.*)$")
private val ORDERED = Regex("^(\\d+)[.)]\\s+(.*)$")
private val IMAGE = Regex("!\\[([^\\]]*)\\]\\(([^)\\s]+)[^)]*\\)")
private val LINK_WRAPPED_IMAGE = Regex("\\[(!\\[[^\\]]*\\]\\([^)]*\\))\\]\\([^)]*\\)")

private val TABLE_DELIMITER = Regex(":?-+:?")

private fun tableCells(raw: String): List<String> {
    val line = raw.trim()
    if ('|' !in line) return emptyList()
    val cells = mutableListOf<String>()
    val cell = StringBuilder()
    var i = if (line.startsWith('|')) 1 else 0
    var separated = i == 1
    var ended = false
    while (i < line.length) {
        val ch = line[i++]
        ended = ch == '|'
        when {
            ended -> {
                separated = true
                cells.add(cell.toString().trim())
                cell.clear()
            }
            ch == '\\' && (line.getOrNull(i) == '|' || line.getOrNull(i) == '\\') -> cell.append(line[i++])
            else -> cell.append(ch)
        }
    }
    if (!separated) return emptyList()
    if (!ended) cells.add(cell.toString().trim())
    return cells
}

internal fun parseMarkdownBlocks(markdown: String): List<MdBlock> {
    val blocks = mutableListOf<MdBlock>()
    val paragraph = StringBuilder()
    val codeBuffer = StringBuilder()
    var inCode = false

    fun flushParagraph() {
        val text = paragraph.toString().trim()
        paragraph.setLength(0)
        if (text.isEmpty()) return
        text.split(Regex("\\n\\s*\\n")).map { it.trim() }.filter { it.isNotEmpty() }
            .forEach { chunk -> addTextWithImages(blocks, chunk) }
    }

    val lines = markdown.lines()
    var index = 0
    while (index < lines.size) {
        val line = lines[index++]
        if (line.trimStart().startsWith(FENCE)) {
            if (inCode) {
                blocks.add(MdBlock.Code(codeBuffer.toString().removeSuffix("\n")))
                codeBuffer.setLength(0)
                inCode = false
            } else {
                flushParagraph()
                inCode = true
            }
            continue
        }
        if (inCode) {
            codeBuffer.append(line).append('\n')
            continue
        }

        val trimmed = line.trim().replace(LINK_WRAPPED_IMAGE, "$1")
        if ('|' in trimmed && index < lines.size) {
            val delimiters = tableCells(lines[index])
            if (delimiters.isNotEmpty() && delimiters.all(TABLE_DELIMITER::matches)) {
                val header = tableCells(trimmed)
                if (header.size == delimiters.size) {
                    flushParagraph()
                    index++
                    val rows = mutableListOf(header)
                    while (index < lines.size) {
                        val cells = tableCells(lines[index].replace(LINK_WRAPPED_IMAGE, "$1"))
                        if (cells.isEmpty() || lines[index].trimStart().startsWith(FENCE)) break
                        rows.add(cells)
                        index++
                    }
                    blocks.add(MdBlock.Table(rows, delimiters.map {
                        when {
                            it.startsWith(':') && it.endsWith(':') -> TextAlign.Center
                            it.endsWith(':') -> TextAlign.End
                            else -> TextAlign.Start
                        }
                    }))
                    continue
                }
            }
        }
        val heading = HEADING.find(trimmed)
        when {
            trimmed.isEmpty() -> flushParagraph()
            heading != null -> {
                flushParagraph()
                blocks.add(MdBlock.Heading(heading.groupValues[1].length, heading.groupValues[2].trim()))
            }
            trimmed == "---" || trimmed == "***" -> {
                flushParagraph(); blocks.add(MdBlock.Rule)
            }
            trimmed.startsWith("> ") -> {
                flushParagraph(); blocks.add(MdBlock.Quote(trimmed.removePrefix("> ")))
            }
            trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("+ ") -> {
                flushParagraph()
                addTextWithImages(blocks, trimmed.substring(2), bullet = true)
            }
            ORDERED.matches(trimmed) -> {
                val result = ORDERED.find(trimmed)!!
                flushParagraph()
                addTextWithImages(blocks, result.groupValues[2], orderNumber = result.groupValues[1])
            }
            else -> paragraph.append(trimmed).append('\n')
        }
    }
    if (inCode && codeBuffer.isNotEmpty()) blocks.add(MdBlock.Code(codeBuffer.toString().removeSuffix("\n")))
    flushParagraph()
    return blocks
}

/**
 * 一行里可能同时有文字与图片（如 "![分享过程](url)分享过程" 或
 * "这是协会的 logo！ ![logo](url)"），按图片切分成 段落/图片/段落。
 */
private fun addTextWithImages(
    blocks: MutableList<MdBlock>,
    line: String,
    bullet: Boolean = false,
    orderNumber: String? = null
) {
    val matches = IMAGE.findAll(line).toList()
    if (matches.isEmpty()) {
        when {
            orderNumber != null -> blocks.add(MdBlock.Ordered(orderNumber, line))
            bullet -> blocks.add(MdBlock.Bullet(line))
            else -> blocks.add(MdBlock.Paragraph(line))
        }
        return
    }

    var cursor = 0
    matches.forEach { match ->
        val before = line.substring(cursor, match.range.first).trim()
        if (before.isNotEmpty()) {
            when {
                orderNumber != null -> blocks.add(MdBlock.Ordered(orderNumber, before))
                bullet -> blocks.add(MdBlock.Bullet(before))
                else -> blocks.add(MdBlock.Paragraph(before))
            }
        }
        blocks.add(MdBlock.Image(alt = match.groupValues[1], src = match.groupValues[2]))
        cursor = match.range.last + 1
    }
    val after = line.substring(cursor).trim()
    // 图片后紧跟的说明文字通常就是图片标题，直接丢弃避免与 alt 重复。
    if (after.isNotEmpty() && after != matches.last().groupValues[1].trim()) {
        blocks.add(MdBlock.Paragraph(after))
    }
}
