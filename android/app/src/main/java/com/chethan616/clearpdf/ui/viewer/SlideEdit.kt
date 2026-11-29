package com.chethan616.clearpdf.ui.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.chethan616.clearpdf.R
import com.chethan616.clearpdf.core.SlideBox
import com.chethan616.clearpdf.ui.AppViewModel
import com.chethan616.clearpdf.ui.LucideIcons
import com.chethan616.clearpdf.ui.OpenDocument
import com.chethan616.clearpdf.ui.theme.Candy
import com.chethan616.clearpdf.ui.theme.ClearType
import com.chethan616.clearpdf.ui.theme.clear
import kotlin.math.roundToInt

/** The outlines of the current slide's boxes while it is edited; the chosen one solid. */
fun DrawScope.drawSlideBoxes(vm: AppViewModel, doc: OpenDocument) {
    val v = doc.viewer
    val page = vm.slideIndex
    if (page >= v.pages.size) return
    val dashes = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
    for (box in vm.slideBoxes) {
        val a = v.pageToScreen(page, box.x0, box.y0)
        val b = v.pageToScreen(page, box.x1, box.y1)
        val chosen = box.id == vm.slidePicked
        drawRect(
            if (chosen) Candy.Sky else Color(0xFF8A8F98), a, Size(b.x - a.x, b.y - a.y),
            style = Stroke(if (chosen) 2.5.dp.toPx() else 1.dp.toPx(), pathEffect = if (chosen) null else dashes),
        )
    }
}

/** The box being typed in, over its place on the slide. */
@Composable
fun SlideEditLayer(vm: AppViewModel, doc: OpenDocument) {
    // the boxes of the slide in view, while none is chosen
    val current = doc.viewer.currentPage
    LaunchedEffect(current, doc.info.generation, vm.slidePicked == null) {
        if (vm.slidePicked == null) vm.loadSlide(doc, current)
    }
    if (!vm.slideTyping) return
    val box = vm.slideBoxes.firstOrNull { it.id == vm.slidePicked } ?: return
    val v = doc.viewer
    val page = vm.slideIndex
    if (page >= v.pages.size) return
    val density = LocalDensity.current
    val a = v.pageToScreen(page, box.x0, box.y0)
    val b = v.pageToScreen(page, box.x1, box.y1)
    val sp = with(density) { (box.size * v.pixelsPerPoint(page) / fontScale).toSp() }
    val focus = remember(box.id) { FocusRequester() }
    var value by remember(page, box.id) { mutableStateOf(TextFieldValue(vm.slideDraft, TextRange(vm.slideDraft.length))) }
    LaunchedEffect(box.id) { focus.requestFocus() }
    val imeBottom = WindowInsets.ime.getBottom(density)
    LaunchedEffect(box.id, imeBottom, v.padBottom) {
        val end = v.pageToScreen(page, box.x0, box.y1).y
        val room = v.viewH - imeBottom - with(density) { 24.dp.toPx() }
        if (end > room) v.setScroll(v.scrollX, v.scrollY + (end - room))
    }
    val padTop = v.padTop
    with(density) {
        Box(Modifier.fillMaxSize().padding(top = padTop.toDp()).clipToBounds()) {
            Box(
                Modifier.offset { IntOffset(a.x.toInt(), (a.y - padTop).toInt()) }
                    .width((b.x - a.x).toDp()).heightIn(min = (b.y - a.y).toDp())
                    // the slide's own ground isn't known here: one the text reads on
                    .background(if (light(box.color)) Color(0xF0202124) else Color(0xF0FFFFFF))
                    .drawBehind { drawRect(Candy.Sky, size = size, style = Stroke(2.dp.toPx())) }
                    .padding(4.dp),
            ) {
                BasicTextField(
                    value = value,
                    onValueChange = { value = it; vm.slideDraft = it.text },
                    textStyle = TextStyle(
                        color = Color(0xFF000000 or box.color.toLong()),
                        fontSize = sp, lineHeight = sp * 1.2f,
                        textAlign = when (box.align) { "c" -> TextAlign.Center; "r" -> TextAlign.End; else -> TextAlign.Start },
                        fontWeight = if (box.bold) FontWeight.Bold else FontWeight.Normal,
                        fontStyle = if (box.italic) FontStyle.Italic else FontStyle.Normal,
                        textDecoration = if (box.underline) TextDecoration.Underline else TextDecoration.None,
                    ),
                    cursorBrush = SolidColor(Candy.Sky),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
            }
        }
    }
}

private fun light(rgb: UInt): Boolean {
    val n = rgb.toInt()
    return (n shr 16 and 255) * 0.3 + (n shr 8 and 255) * 0.6 + (n and 255) * 0.1 > 170
}

private enum class SlideTab(val title: Int) {
    File(R.string.word_tab_file),
    Home(R.string.word_tab_home),
    Insert(R.string.word_insert),
    Slide(R.string.slide_tab),
}

private enum class SlidePicker { TextColor }

/** A presentation's ribbon, at the top while it is edited. */
@Composable
fun SlideEditDock(vm: AppViewModel, doc: OpenDocument) {
    var tab by remember { mutableStateOf(SlideTab.Home) }
    var picker by remember { mutableStateOf<SlidePicker?>(null) }
    val c = clear
    val box = vm.slideBoxes.firstOrNull { it.id == vm.slidePicked }
    fun format(params: (SlideBox) -> Map<String, Any?>) = vm.slideFormat(doc, params)

    Column(Modifier.fillMaxWidth().height(WordRibbonHeight).background(if (c.dark) Color(0xFF1F1F23) else Color(0xFFF7F7F9)).padding(horizontal = 6.dp)) {
        Row(Modifier.fillMaxWidth().height(46.dp), verticalAlignment = Alignment.CenterVertically) {
            RibbonKey(LucideIcons.Check, R.string.common_done, tint = RibbonAccent) { vm.stopSlideEdit() }
            SlideTab.entries.forEach { t ->
                Box(
                    Modifier.weight(1f).fillMaxHeight()
                        .clickable { tab = t; picker = null }
                        .drawBehind {
                            if (t == tab) drawRect(RibbonAccent, Offset(size.width * 0.15f, size.height - 3.dp.toPx()), Size(size.width * 0.7f, 3.dp.toPx()))
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(stringResource(t.title), style = ClearType.Label, color = if (t == tab) RibbonAccent else c.ink, maxLines = 1)
                }
            }
            RibbonKey(LucideIcons.Undo2, R.string.word_undo, enabled = doc.info.undo != null) { vm.slideRun(doc, "undo") }
            RibbonKey(LucideIcons.Redo2, R.string.word_redo, enabled = doc.info.redo != null) { vm.slideRun(doc, "redo") }
        }
        when (tab) {
            SlideTab.File -> {
                RibbonGroup(R.string.word_group_export) {
                    RibbonChip(R.string.office_export_pdf) { vm.slideFlush(doc) { vm.exportOffice(doc, "pdf") } }
                    RibbonChip(R.string.slide_save_pptx) { vm.slideFlush(doc) { vm.exportOffice(doc, "pptx") } }
                }
                RibbonGroup(R.string.word_group_document) {
                    RibbonChip(R.string.word_save) { vm.slideFlush(doc) {} }
                    RibbonChip(R.string.word_share) { vm.slideFlush(doc) { vm.share(doc) } }
                }
            }
            SlideTab.Home -> {
                RibbonRow {
                    RibbonKey(LucideIcons.Bold, R.string.word_bold, on = box?.bold == true) { format { mapOf("bold" to !it.bold) } }
                    RibbonKey(LucideIcons.Italic, R.string.word_italic, on = box?.italic == true) { format { mapOf("italic" to !it.italic) } }
                    RibbonKey(LucideIcons.Underline, R.string.common_tool_underline, on = box?.underline == true) { format { mapOf("underline" to !it.underline) } }
                    RibbonDivider()
                    RibbonKey(LucideIcons.AArrowDown, R.string.word_font_smaller) { format { mapOf("size" to (it.size / 1.12f).roundToInt().coerceAtLeast(6)) } }
                    Text(box?.size?.roundToInt()?.toString() ?: "–", style = ClearType.BodyStrong, color = c.ink, textAlign = TextAlign.Center, modifier = Modifier.width(34.dp))
                    RibbonKey(LucideIcons.AArrowUp, R.string.word_font_bigger) { format { mapOf("size" to (it.size * 1.12f + 0.5f).roundToInt().coerceAtMost(400)) } }
                    RibbonDivider()
                    RibbonKey(LucideIcons.TextColor, R.string.word_text_color, on = picker == SlidePicker.TextColor) { picker = if (picker == null) SlidePicker.TextColor else null }
                }
                if (picker == SlidePicker.TextColor) RibbonRow {
                    listOf(
                        R.string.sheet_black to "000000", R.string.slide_white to "FFFFFF", R.string.word_color_red to "C00000",
                        R.string.word_color_orange to "ED7D31", R.string.word_color_yellow to "FFC000", R.string.word_color_green to "00B050",
                        R.string.word_color_blue to "0070C0", R.string.word_color_purple to "7030A0", R.string.word_color_gray to "808080",
                    ).forEach { (name, rgb) -> Swatch(name, Color(0xFF000000 or rgb.toLong(16))) { picker = null; format { mapOf("color" to rgb) } } }
                } else RibbonRow {
                    RibbonKey(LucideIcons.AlignLeft, R.string.word_align_left, on = box?.align == "l") { format { mapOf("align" to "l") } }
                    RibbonKey(LucideIcons.AlignCenter, R.string.word_align_center, on = box?.align == "c") { format { mapOf("align" to "c") } }
                    RibbonKey(LucideIcons.AlignRight, R.string.word_align_right, on = box?.align == "r") { format { mapOf("align" to "r") } }
                }
                Text(stringResource(R.string.slide_hint), style = ClearType.Caption, color = c.inkSoft, maxLines = 2, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
            }
            SlideTab.Insert -> {
                RibbonGroup(R.string.slide_group_box) {
                    RibbonChip(R.string.slide_text_box) { vm.slideRun(doc, "shape.add") }
                    RibbonChip(R.string.slide_delete_box) { vm.slideShape(doc, "shape.delete") }
                }
                RibbonGroup(R.string.slide_group_move) {
                    RibbonChip(R.string.slide_left) { vm.slideShape(doc, "shape.move", mapOf("dx" to -12)) }
                    RibbonChip(R.string.slide_right) { vm.slideShape(doc, "shape.move", mapOf("dx" to 12)) }
                    RibbonChip(R.string.slide_up) { vm.slideShape(doc, "shape.move", mapOf("dy" to -12)) }
                    RibbonChip(R.string.slide_down) { vm.slideShape(doc, "shape.move", mapOf("dy" to 12)) }
                }
                RibbonGroup(R.string.slide_group_size) {
                    RibbonChip(R.string.slide_wider) { vm.slideShape(doc, "shape.move", mapOf("dw" to 24)) }
                    RibbonChip(R.string.slide_narrower) { vm.slideShape(doc, "shape.move", mapOf("dw" to -24)) }
                    RibbonChip(R.string.slide_taller) { vm.slideShape(doc, "shape.move", mapOf("dh" to 24)) }
                    RibbonChip(R.string.slide_shorter) { vm.slideShape(doc, "shape.move", mapOf("dh" to -24)) }
                }
            }
            SlideTab.Slide -> {
                RibbonGroup(R.string.slide_new) {
                    RibbonChip(R.string.slide_layout_content) { vm.slideRun(doc, "slide.add", mapOf("layout" to "content")) }
                    RibbonChip(R.string.slide_layout_title) { vm.slideRun(doc, "slide.add", mapOf("layout" to "title")) }
                    RibbonChip(R.string.slide_layout_title_only) { vm.slideRun(doc, "slide.add", mapOf("layout" to "titleOnly")) }
                    RibbonChip(R.string.slide_layout_blank) { vm.slideRun(doc, "slide.add", mapOf("layout" to "blank")) }
                }
                RibbonGroup(R.string.slide_this) {
                    RibbonChip(R.string.slide_duplicate) { vm.slideRun(doc, "slide.duplicate") }
                    RibbonChip(R.string.slide_delete) { vm.slideRun(doc, "slide.delete") }
                    RibbonChip(R.string.slide_move_back) { vm.slideRun(doc, "slide.move", mapOf("step" to -1)) }
                    RibbonChip(R.string.slide_move_forward) { vm.slideRun(doc, "slide.move", mapOf("step" to 1)) }
                }
                RibbonRow { RibbonChip(R.string.office_present) { vm.slideFlush(doc) { vm.presenting = doc } } }
            }
        }
    }
}
