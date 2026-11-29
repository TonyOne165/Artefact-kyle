package com.chethan616.clearpdf.ui.viewer

import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clip
import androidx.compose.material3.Icon
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Column
import com.chethan616.clearpdf.ui.theme.ClearType
import androidx.compose.material3.Text
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.chethan616.clearpdf.R
import com.chethan616.clearpdf.ui.AppViewModel
import com.chethan616.clearpdf.ui.LucideIcons
import com.chethan616.clearpdf.ui.OpenDocument
import com.chethan616.clearpdf.ui.theme.Candy
import com.chethan616.clearpdf.ui.theme.clear

/**
 * Word editing as a PDF's text is edited: the paragraph tapped opens in a box over the page, at the
 * document's size and weight, outlined in the selection blue; typing happens right there, and the
 * text goes into the document when another paragraph is tapped or Done is.
 */
@Composable
fun WordEditLayer(vm: AppViewModel, doc: OpenDocument) {
    val para = vm.wordPara ?: return
    val v = doc.viewer
    val density = androidx.compose.ui.platform.LocalDensity.current
    val a = v.pageToScreen(para.page.toInt(), para.x0, para.y0)
    // an empty paragraph has no width of its own: its box runs to the right margin
    val pageWidth = doc.info.pages.getOrNull(para.page.toInt())?.width ?: para.x1
    val right = if (para.text.isEmpty()) maxOf(para.x1, pageWidth - para.x0) else para.x1
    val b = v.pageToScreen(para.page.toInt(), right, para.y1)
    val f = vm.wordFormat
    val points = f.optDouble("size", 11.0).toFloat().takeIf { it > 0f } ?: 11f
    val px = points * v.pixelsPerPoint(para.page.toInt())
    val sp = with(density) { (px / fontScale).toSp() }
    val focus = remember(para) { FocusRequester() }
    var value by remember(para) { mutableStateOf(TextFieldValue(vm.wordDraft, TextRange(vm.wordDraft.length))) }
    LaunchedEffect(para) { focus.requestFocus() }
    // the box kept in sight above the keyboard and the dock
    val imeBottom = androidx.compose.foundation.layout.WindowInsets.ime.getBottom(density)
    LaunchedEffect(para, imeBottom) {
        val room = v.viewH - imeBottom - with(density) { (RibbonHeight + 24.dp).toPx() }
        if (b.y > room) v.setScroll(v.scrollX, v.scrollY + (b.y - room))
    }
    with(density) {
        Box(
            Modifier.offset { androidx.compose.ui.unit.IntOffset(a.x.toInt(), a.y.toInt()) }
                .width((b.x - a.x).toDp() + 6.dp).heightIn(min = (b.y - a.y).toDp() + 6.dp)
                .background(Color.White).drawBehind { drawRect(Candy.Sky, size = size, style = Stroke(2.dp.toPx())) }
                .padding(3.dp),
        ) {
            BasicTextField(
                value = value,
                onValueChange = { value = it; vm.wordDraft = it.text },
                textStyle = TextStyle(
                    color = f.optString("color").takeIf { it.length == 6 }?.toLongOrNull(16)?.let { Color(0xFF000000 or it) } ?: Color.Black,
                    fontSize = sp, lineHeight = sp * 1.2f,
                    textDecoration = TextDecoration.combine(
                        listOfNotNull(
                            TextDecoration.Underline.takeIf { f.optBoolean("underline") },
                            TextDecoration.LineThrough.takeIf { f.optBoolean("strike") },
                        ),
                    ),
                    fontWeight = if (f.optBoolean("bold")) FontWeight.Bold else FontWeight.Normal,
                    fontStyle = if (f.optBoolean("italic")) FontStyle.Italic else FontStyle.Normal,
                ),
                cursorBrush = SolidColor(Candy.Sky),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        }
    }
}

/** The ribbon's height, which the paragraph box keeps clear of. */
private val RibbonHeight = 184.dp

private val RibbonAccent = Color(0xFF2B6CD4)

private enum class RibbonTab(val title: Int) {
    Home(R.string.word_tab_home),
    Insert(R.string.word_insert),
    Layout(R.string.word_tab_layout),
}

/** What takes the ribbon's lower rows while one of these is being chosen. */
private enum class RibbonPicker { TextColor, Highlight, Spacing }

/**
 * The ribbon while a Word document is edited, laid out as word processors lay theirs out: Done, the
 * tabs (Home, Insert, Layout), undo and redo, and under them the tab's tools on a solid ground.
 */
@Composable
fun WordEditDock(vm: AppViewModel, doc: OpenDocument) {
    var tab by remember { mutableStateOf(RibbonTab.Home) }
    var picker by remember { mutableStateOf<RibbonPicker?>(null) }
    val c = clear
    val ground = if (c.dark) Color(0xFF1F1F23) else Color(0xFFF7F7F9)
    Column(
        Modifier.fillMaxWidth().height(RibbonHeight)
            .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
            .background(ground)
            .padding(horizontal = 6.dp),
    ) {
        Row(Modifier.fillMaxWidth().height(46.dp), verticalAlignment = Alignment.CenterVertically) {
            RibbonKey(LucideIcons.Check, R.string.common_done, tint = RibbonAccent) { vm.stopWordEdit() }
            RibbonTab.entries.forEach { t ->
                Box(
                    Modifier.weight(1f).fillMaxHeight()
                        .clickable { tab = t; picker = null }
                        .drawBehind {
                            if (t == tab) drawRect(RibbonAccent, Offset(size.width * 0.2f, size.height - 3.dp.toPx()), Size(size.width * 0.6f, 3.dp.toPx()))
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(stringResource(t.title), style = ClearType.BodyStrong, color = if (t == tab) RibbonAccent else c.ink, maxLines = 1)
                }
            }
            RibbonKey(LucideIcons.Undo2, R.string.word_undo, enabled = doc.info.undo != null) { vm.wordRun(doc, "edit.undo") }
            RibbonKey(LucideIcons.Redo2, R.string.word_redo, enabled = doc.info.redo != null) { vm.wordRun(doc, "edit.redo") }
        }
        when (tab) {
            RibbonTab.Home -> HomeTab(vm, doc, picker) { picker = it }
            RibbonTab.Insert -> InsertTab(vm, doc)
            RibbonTab.Layout -> LayoutTab(vm, doc)
        }
    }
}

@Composable
private fun HomeTab(vm: AppViewModel, doc: OpenDocument, picker: RibbonPicker?, pick: (RibbonPicker?) -> Unit) {
    val f = vm.wordFormat
    fun run(command: String, params: Map<String, Any?> = emptyMap()) {
        pick(null)
        vm.wordRun(doc, command, params)
    }
    RibbonRow {
        RibbonKey(LucideIcons.Bold, R.string.word_bold, on = f.optBoolean("bold")) { run("format.bold") }
        RibbonKey(LucideIcons.Italic, R.string.word_italic, on = f.optBoolean("italic")) { run("format.italic") }
        RibbonKey(LucideIcons.Underline, R.string.common_tool_underline, on = f.optBoolean("underline")) { run("format.underline") }
        RibbonKey(LucideIcons.Strikethrough, R.string.word_strikethrough, on = f.optBoolean("strike")) { run("format.strikethrough") }
        RibbonKey(LucideIcons.Superscript, R.string.word_superscript, on = f.optBoolean("superscript")) { run("format.superscript") }
        RibbonKey(LucideIcons.Subscript, R.string.word_subscript, on = f.optBoolean("subscript")) { run("format.subscript") }
        RibbonDivider()
        RibbonKey(LucideIcons.AArrowDown, R.string.word_font_smaller) { run("format.shrinkFont") }
        val size = f.optDouble("size", 0.0)
        Text(
            if (size > 0) size.toString().removeSuffix(".0") else "–",
            style = ClearType.BodyStrong, color = clear.ink, textAlign = TextAlign.Center,
            modifier = Modifier.width(34.dp),
        )
        RibbonKey(LucideIcons.AArrowUp, R.string.word_font_bigger) { run("format.growFont") }
        RibbonDivider()
        RibbonKey(LucideIcons.TextColor, R.string.word_text_color, on = picker == RibbonPicker.TextColor) { pick(if (picker == RibbonPicker.TextColor) null else RibbonPicker.TextColor) }
        RibbonKey(LucideIcons.Highlighter, R.string.word_highlight, on = picker == RibbonPicker.Highlight) { pick(if (picker == RibbonPicker.Highlight) null else RibbonPicker.Highlight) }
        RibbonKey(LucideIcons.ClearFormat, R.string.word_clear_format) { run("format.clear") }
    }
    when (picker) {
        RibbonPicker.TextColor -> RibbonRow {
            RibbonChip(R.string.word_color_auto) { run("format.color", mapOf("color" to "auto")) }
            listOf(
                R.string.word_color_red to "C00000", R.string.word_color_orange to "ED7D31", R.string.word_color_yellow to "FFC000",
                R.string.word_color_green to "00B050", R.string.word_color_turquoise to "00B0F0", R.string.word_color_blue to "0070C0",
                R.string.word_color_purple to "7030A0", R.string.word_color_gray to "808080",
            ).forEach { (name, rgb) -> Swatch(name, Color(0xFF000000 or rgb.toLong(16))) { run("format.color", mapOf("color" to rgb)) } }
        }
        RibbonPicker.Highlight -> RibbonRow {
            RibbonChip(R.string.word_color_none) { run("format.highlight", mapOf("color" to "none")) }
            listOf(
                Triple(R.string.word_color_yellow, "yellow", Color.Yellow), Triple(R.string.word_color_green, "brightGreen", Color.Green),
                Triple(R.string.word_color_turquoise, "turquoise", Color.Cyan), Triple(R.string.word_color_pink, "pink", Color.Magenta),
            ).forEach { (name, value, shade) -> Swatch(name, shade) { run("format.highlight", mapOf("color" to value)) } }
        }
        RibbonPicker.Spacing -> RibbonRow {
            listOf(
                R.string.word_spacing_1 to 1.0, R.string.word_spacing_115 to 1.15,
                R.string.word_spacing_15 to 1.5, R.string.word_spacing_2 to 2.0,
            ).forEach { (name, value) -> RibbonChip(name) { run("para.lineSpacing", mapOf("value" to value)) } }
        }
        null -> RibbonRow {
            RibbonKey(LucideIcons.List, R.string.word_bullets) { run("para.bullets") }
            RibbonKey(LucideIcons.ListOrdered, R.string.word_numbering) { run("para.numbering") }
            RibbonKey(LucideIcons.IndentDecrease, R.string.word_outdent) { run("para.outdent") }
            RibbonKey(LucideIcons.IndentIncrease, R.string.word_indent) { run("para.indent") }
            RibbonDivider()
            RibbonKey(LucideIcons.AlignLeft, R.string.word_align_left) { run("para.alignLeft") }
            RibbonKey(LucideIcons.AlignCenter, R.string.word_align_center) { run("para.alignCenter") }
            RibbonKey(LucideIcons.AlignRight, R.string.word_align_right) { run("para.alignRight") }
            RibbonKey(LucideIcons.AlignJustify, R.string.word_justify) { run("para.justify") }
            RibbonKey(LucideIcons.LineSpacing, R.string.word_line_spacing) { pick(RibbonPicker.Spacing) }
        }
    }
    val style = f.optString("style")
    RibbonRow {
        RibbonChip(R.string.word_body_text, on = style == "Normal") { run("para.normal") }
        RibbonChip(R.string.word_heading_1, on = style == "Heading1") { run("para.heading1") }
        RibbonChip(R.string.word_heading_2, on = style == "Heading2") { run("para.heading2") }
        RibbonChip(R.string.word_heading_3, on = style == "Heading3") { run("para.heading3") }
    }
}

@Composable
private fun InsertTab(vm: AppViewModel, doc: OpenDocument) {
    fun insert(command: String, params: Map<String, Any?> = emptyMap()) = vm.wordInsert(doc, command, params)
    RibbonGroup(R.string.word_group_table) {
        RibbonChip(R.string.word_table_2) { insert("insert.table", mapOf("rows" to 2, "cols" to 2)) }
        RibbonChip(R.string.word_table_3) { insert("insert.table", mapOf("rows" to 3, "cols" to 3)) }
        RibbonChip(R.string.word_table_5) { insert("insert.table", mapOf("rows" to 5, "cols" to 4)) }
    }
    RibbonGroup(R.string.word_group_cells) {
        RibbonChip(R.string.word_row_below) { insert("table.insertRowBelow") }
        RibbonChip(R.string.word_column_right) { insert("table.insertColumnRight") }
        RibbonChip(R.string.word_delete_row) { insert("table.deleteRow") }
        RibbonChip(R.string.word_delete_column) { insert("table.deleteColumn") }
    }
    RibbonGroup(R.string.word_group_page) {
        RibbonChip(R.string.word_page_break) { insert("insert.pageBreak") }
        RibbonChip(R.string.word_page_number) { insert("insert.pageNumber", mapOf("position" to "bottom", "align" to "center")) }
    }
}

@Composable
private fun LayoutTab(vm: AppViewModel, doc: OpenDocument) {
    fun run(command: String, key: String, value: String) = vm.wordRun(doc, command, mapOf(key to value))
    RibbonGroup(R.string.word_orientation) {
        RibbonChip(R.string.word_portrait) { run("layout.orientation", "value", "portrait") }
        RibbonChip(R.string.word_landscape) { run("layout.orientation", "value", "landscape") }
    }
    RibbonGroup(R.string.word_margins) {
        RibbonChip(R.string.word_margins_normal) { run("layout.margins", "preset", "normal") }
        RibbonChip(R.string.word_margins_narrow) { run("layout.margins", "preset", "narrow") }
        RibbonChip(R.string.word_margins_wide) { run("layout.margins", "preset", "wide") }
    }
    RibbonGroup(R.string.word_paper) {
        RibbonChip(R.string.word_size_a4) { run("layout.size", "name", "A4") }
        RibbonChip(R.string.word_size_letter) { run("layout.size", "name", "Letter") }
    }
}

/** One line of the ribbon; what doesn't fit scrolls sideways. */
@Composable
private fun RibbonRow(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(44.dp).horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        content = content,
    )
}

/** A line of chips under a small name, which stays put while they scroll. */
@Composable
private fun RibbonGroup(name: Int, content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(name), style = ClearType.BodyStrong, color = clear.inkSoft, maxLines = 1, modifier = Modifier.width(96.dp).padding(start = 6.dp))
        RibbonRow(content)
    }
}

@Composable
private fun RibbonKey(icon: ImageVector, label: Int, enabled: Boolean = true, on: Boolean = false, tint: Color? = null, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(RoundedCornerShape(8.dp))
            .background(if (on) RibbonAccent.copy(alpha = 0.22f) else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            stringResource(label),
            Modifier.size(22.dp),
            tint = tint ?: if (on) RibbonAccent else clear.ink.copy(alpha = if (enabled) 1f else 0.38f),
        )
    }
}

@Composable
private fun RibbonChip(name: Int, on: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.padding(horizontal = 2.dp).height(36.dp).clip(RoundedCornerShape(8.dp))
            .background(if (on) RibbonAccent.copy(alpha = 0.22f) else clear.ink.copy(alpha = 0.07f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(stringResource(name), style = ClearType.BodyStrong, color = if (on) RibbonAccent else clear.ink, maxLines = 1)
    }
}

@Composable
private fun Swatch(name: Int, shade: Color, onClick: () -> Unit) {
    val label = stringResource(name)
    Box(
        Modifier.size(40.dp).clickable(onClickLabel = label, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(shade))
    }
}

@Composable
private fun RibbonDivider() {
    Box(Modifier.padding(horizontal = 4.dp).width(1.dp).height(26.dp).background(clear.ink.copy(alpha = 0.18f)))
}
