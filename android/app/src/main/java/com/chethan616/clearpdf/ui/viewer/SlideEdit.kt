package com.chethan616.clearpdf.ui.viewer

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.chethan616.clearpdf.R
import com.chethan616.clearpdf.core.SlideBox
import com.chethan616.clearpdf.engine.toBitmap
import com.chethan616.clearpdf.ui.AppViewModel
import com.chethan616.clearpdf.ui.LucideIcons
import com.chethan616.clearpdf.ui.OpenDocument
import com.chethan616.clearpdf.ui.theme.Candy
import com.chethan616.clearpdf.ui.theme.ClearType
import com.chethan616.clearpdf.ui.theme.clear
import kotlin.math.roundToInt
import kotlinx.coroutines.withContext

/** The width of the slides' side panel. */
@Composable
fun slidePanelWidth(): Dp = if (LocalConfiguration.current.screenWidthDp >= 600) 168.dp else 92.dp

/** The outlines of the current slide's boxes while it is edited; the chosen one solid, with handles. */
fun DrawScope.drawSlideBoxes(vm: AppViewModel, doc: OpenDocument) {
    val v = doc.viewer
    val page = vm.slideIndex
    if (page >= v.pages.size) return
    val dashes = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
    for (box in vm.slideBoxes) {
        val a = v.pageToScreen(page, box.x0, box.y0)
        val b = v.pageToScreen(page, box.x1, box.y1)
        val chosen = box.id == vm.slidePicked
        // only empty and chosen boxes are outlined, as presentation programs show them
        if (!chosen && box.text.isNotEmpty()) continue
        if (!chosen && !box.editable) continue
        drawRect(
            if (chosen) SlidesRed else Color(0xFF8A8F98), a, Size(b.x - a.x, b.y - a.y),
            style = Stroke(if (chosen) 2.dp.toPx() else 1.dp.toPx(), pathEffect = if (chosen) null else dashes),
        )
        if (chosen) for (x in listOf(a.x, (a.x + b.x) / 2f, b.x)) for (y in listOf(a.y, (a.y + b.y) / 2f, b.y)) {
            if (x == (a.x + b.x) / 2f && y == (a.y + b.y) / 2f) continue
            drawCircle(Color.White, 4.5.dp.toPx(), Offset(x, y))
            drawCircle(SlidesRed, 4.5.dp.toPx(), Offset(x, y), style = Stroke(1.5.dp.toPx()))
        }
    }
}

/** Every slide in a column at the left, the one in view framed; a tap shows it. */
@Composable
fun SlidePanel(vm: AppViewModel, doc: OpenDocument, width: Dp) {
    val density = LocalDensity.current
    val v = doc.viewer
    val list = rememberLazyListState()
    val current = v.currentPage
    LaunchedEffect(current) {
        if (list.layoutInfo.visibleItemsInfo.none { it.index == current }) list.animateScrollToItem(current)
    }
    with(density) {
        LazyColumn(
            state = list,
            modifier = Modifier.padding(top = v.padTop.toDp(), bottom = v.padBottom.toDp()).width(width).fillMaxSize()
                .background(officeGround()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(doc.info.pages.size) { i -> SlideThumbnail(vm, doc, i, chosen = i == current) }
            item {
                Box(
                    Modifier.fillMaxWidth().padding(8.dp).height(40.dp).border(1.dp, SlidesRed)
                        .clickable { vm.slideRun(doc, "slide.add", mapOf("layout" to "content")) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("+ " + stringResource(R.string.slide_new_short), style = ClearType.Label, color = clear.ink, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun SlideThumbnail(vm: AppViewModel, doc: OpenDocument, index: Int, chosen: Boolean) {
    val page = doc.info.pages.getOrNull(index) ?: return
    val picture by produceState<ImageBitmap?>(null, doc.id, index, doc.info.generation) {
        val eng = vm.engine ?: return@produceState
        val scale = 300f / page.width.coerceAtLeast(1f)
        value = runCatching {
            withContext(eng.thumbnails) { eng.session.renderPage(doc.id, index.toUInt(), scale, null).toBitmap().asImageBitmap() }
        }.getOrNull() ?: value
    }
    Row(Modifier.fillMaxWidth().clickable { vm.slideShow(doc, index) }.padding(start = 4.dp, end = 8.dp, top = 2.dp)) {
        Text("${index + 1}", style = ClearType.Caption, color = if (chosen) SlidesRed else clear.inkSoft, modifier = Modifier.width(20.dp))
        Box(
            Modifier.weight(1f).aspectRatio(page.width.coerceAtLeast(1f) / page.height.coerceAtLeast(1f))
                .border(if (chosen) 2.5.dp else 0.5.dp, if (chosen) SlidesRed else Color(0xFF8A8F98))
                .padding(if (chosen) 2.5.dp else 0.5.dp).background(Color.White),
        ) {
            picture?.let { Image(it, null, Modifier.fillMaxSize()) }
        }
    }
}

/** Hints in the empty placeholders, and the box being typed in over its place on the slide. */
@Composable
fun SlideEditLayer(vm: AppViewModel, doc: OpenDocument, start: Dp) {
    // the boxes of the slide in view, while none is chosen
    val v = doc.viewer
    val current = v.currentPage
    LaunchedEffect(current, doc.info.generation, vm.slidePicked == null) {
        if (vm.slidePicked == null) vm.loadSlide(doc, current)
    }
    val page = vm.slideIndex
    if (page >= v.pages.size || page != current) return
    val density = LocalDensity.current
    val padTop = v.padTop
    with(density) {
        Box(Modifier.fillMaxSize().padding(start = start, top = padTop.toDp()).clipToBounds()) {
            for (box in vm.slideBoxes) {
                if (box.text.isNotEmpty() || box.placeholder.isEmpty() || !box.editable) continue
                if (vm.slideTyping && box.id == vm.slidePicked) continue
                val a = v.pageToScreen(page, box.x0, box.y0)
                val b = v.pageToScreen(page, box.x1, box.y1)
                Box(
                    Modifier.offset { IntOffset(a.x.toInt(), (a.y - padTop).toInt()) }
                        .size((b.x - a.x).toDp(), (b.y - a.y).toDp()),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        stringResource(if (box.placeholder == "title") R.string.slide_add_title else R.string.slide_add_text),
                        style = if (box.placeholder == "title") ClearType.Title else ClearType.Body,
                        color = Color(0xFF8A8F98), textAlign = TextAlign.Center,
                    )
                }
            }
            if (vm.slideTyping) vm.slideBoxes.firstOrNull { it.id == vm.slidePicked }?.let { SlideTextBox(vm, doc, it, page) }
        }
    }
}

@Composable
private fun SlideTextBox(vm: AppViewModel, doc: OpenDocument, box: SlideBox, page: Int) {
    val v = doc.viewer
    val density = LocalDensity.current
    val a = v.pageToScreen(page, box.x0, box.y0)
    val b = v.pageToScreen(page, box.x1, box.y1)
    val sp = with(density) { (box.size * v.pixelsPerPoint(page) / fontScale).toSp() }
    val focus = remember(box.id) { FocusRequester() }
    var value by remember(page, box.id) { mutableStateOf(TextFieldValue(vm.slideDraft, TextRange(vm.slideDraft.length))) }
    LaunchedEffect(box.id) { focus.requestFocus() }
    val imeBottom = WindowInsets.ime.getBottom(density)
    val padTop = v.padTop
    // a box the keyboard would cover is shown just under the ribbon while it is typed in
    val hidden = b.y > v.viewH - imeBottom - with(density) { 24.dp.toPx() }
    val y = if (hidden && imeBottom > 0) 0f else a.y - padTop
    with(density) {
        Box(
            Modifier.offset { IntOffset(a.x.toInt(), y.toInt()) }
                .width((b.x - a.x).toDp()).heightIn(min = if (hidden) 48.dp else (b.y - a.y).toDp())
                // the slide's own ground isn't known here: one the text reads on
                .background(if (light(box.color)) Color(0xF0202124) else Color(0xF0FFFFFF))
                .drawBehind { drawRect(SlidesRed, size = size, style = Stroke(2.dp.toPx())) }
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

private fun light(rgb: UInt): Boolean {
    val n = rgb.toInt()
    return (n shr 16 and 255) * 0.3 + (n shr 8 and 255) * 0.6 + (n and 255) * 0.1 > 170
}

private enum class SlideTab(val title: Int) {
    File(R.string.word_tab_file),
    Home(R.string.word_tab_home),
    Insert(R.string.word_insert),
    Design(R.string.slide_tab_design),
    Format(R.string.slide_tab_format),
    Slide(R.string.slide_tab),
}

private enum class SlidePicker { TextColor, Font }

/** Text, shape and background colours offered. */
private val Palette = listOf(
    R.string.sheet_black to "000000", R.string.slide_white to "FFFFFF", R.string.word_color_red to "C00000",
    R.string.word_color_orange to "ED7D31", R.string.word_color_yellow to "FFC000", R.string.word_color_green to "00B050",
    R.string.word_color_turquoise to "00B0F0", R.string.word_color_blue to "0070C0", R.string.word_color_purple to "7030A0",
    R.string.word_color_gray to "808080",
)

@Composable
private fun Colours(pick: (String) -> Unit) {
    Palette.forEach { (name, rgb) -> Swatch(name, Color(0xFF000000 or rgb.toLong(16))) { pick(rgb) } }
}

/** A presentation's ribbon, at the top while it is edited. */
@Composable
fun SlideEditDock(vm: AppViewModel, doc: OpenDocument) {
    var tab by remember { mutableStateOf(SlideTab.Home) }
    var picker by remember { mutableStateOf<SlidePicker?>(null) }
    val c = clear
    val box = vm.slideBoxes.firstOrNull { it.id == vm.slidePicked }
    fun format(params: (SlideBox) -> Map<String, Any?>) = vm.slideFormat(doc, params)
    // kept here, above the tabs, so it is still there when the gallery answers
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) vm.slideAddPicture(doc, uri)
    }

    Column(Modifier.fillMaxWidth().height(WordRibbonHeight).background(officeGround())) {
        RibbonHeader(
            SlidesRed, SlideTab.entries.map { it.title }, tab.ordinal, { tab = SlideTab.entries[it]; picker = null },
            leading = { RibbonKey(LucideIcons.Check, R.string.common_done, tint = Color.White) { vm.stopSlideEdit() } },
            trailing = {
                RibbonKey(LucideIcons.Undo2, R.string.word_undo, enabled = doc.info.undo != null, tint = Color.White) { vm.slideRun(doc, "undo") }
                RibbonKey(LucideIcons.Redo2, R.string.word_redo, enabled = doc.info.redo != null, tint = Color.White) { vm.slideRun(doc, "redo") }
                RibbonKey(LucideIcons.Presentation, R.string.office_present, tint = Color.White) { vm.slideFlush(doc) { vm.presenting = doc } }
            },
        )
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
                    RibbonKey(LucideIcons.TextColor, R.string.word_text_color, on = picker == SlidePicker.TextColor) {
                        picker = if (picker == SlidePicker.TextColor) null else SlidePicker.TextColor
                    }
                    Box(
                        Modifier.height(36.dp).clickable { picker = if (picker == SlidePicker.Font) null else SlidePicker.Font }.padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text(stringResource(R.string.slide_font), style = ClearType.BodyStrong, color = c.ink) }
                }
                when (picker) {
                    SlidePicker.TextColor -> RibbonRow { Colours { rgb -> picker = null; format { mapOf("color" to rgb) } } }
                    SlidePicker.Font -> RibbonRow {
                        listOf("Source Sans 3", "Source Serif 4", "Inter", "JetBrains Mono", "Arial", "Calibri", "Times New Roman").forEach { font ->
                            Box(
                                Modifier.height(36.dp).clickable { picker = null; format { mapOf("font" to font) } }.padding(horizontal = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) { Text(font, style = ClearType.BodyStrong, color = c.ink, maxLines = 1) }
                        }
                    }
                    null -> RibbonRow {
                        RibbonKey(LucideIcons.AlignLeft, R.string.word_align_left, on = box?.align == "l") { format { mapOf("align" to "l") } }
                        RibbonKey(LucideIcons.AlignCenter, R.string.word_align_center, on = box?.align == "c") { format { mapOf("align" to "c") } }
                        RibbonKey(LucideIcons.AlignRight, R.string.word_align_right, on = box?.align == "r") { format { mapOf("align" to "r") } }
                        RibbonDivider()
                        RibbonKey(LucideIcons.List, R.string.word_bullets) { format { mapOf("bullets" to true) } }
                        RibbonChip(R.string.slide_bullets_off) { format { mapOf("bullets" to false) } }
                    }
                }
                Text(stringResource(R.string.slide_hint), style = ClearType.Caption, color = c.inkSoft, maxLines = 2, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
            }
            SlideTab.Insert -> {
                RibbonRow {
                    RibbonChip(R.string.office_picture) { gallery.launch("image/*") }
                    RibbonChip(R.string.slide_text_box) { vm.slideRun(doc, "shape.add") }
                    RibbonDivider()
                    RibbonChip(R.string.sign_draw) { vm.signOffice(false) { vm.signAtNextTap(it) } }
                    RibbonChip(R.string.sign_saved) { vm.signOffice(true) { vm.signAtNextTap(it) } }
                }
                RibbonGroup(R.string.slide_shapes) {
                    listOf(
                        R.string.slide_shape_rect to "rect", R.string.slide_shape_round to "roundRect", R.string.slide_shape_ellipse to "ellipse",
                        R.string.slide_shape_triangle to "triangle", R.string.slide_shape_arrow to "rightArrow", R.string.slide_shape_star to "star5",
                        R.string.slide_shape_diamond to "diamond",
                    ).forEach { (name, geometry) -> RibbonChip(name) { vm.slideRun(doc, "shape.add", mapOf("geometry" to geometry)) } }
                }
                RibbonGroup(R.string.slide_new) { NewSlideChips(vm, doc) }
            }
            SlideTab.Design -> {
                RibbonGroup(R.string.slide_designs) {
                    listOf(
                        Triple(R.string.slide_design_light, "light", 0xFFFFFFFF to 0xFF2E6FD8),
                        Triple(R.string.slide_design_night, "night", 0xFF14182B to 0xFF5B8DEF),
                        Triple(R.string.slide_design_ocean, "ocean", 0xFFEAF4F8 to 0xFF1B7FA6),
                        Triple(R.string.slide_design_coral, "coral", 0xFFFFF8F1 to 0xFFE8604C),
                        Triple(R.string.slide_design_forest, "forest", 0xFF17352B to 0xFFC9A227),
                        Triple(R.string.slide_design_classic, "classic", 0xFFFFFFFF to 0xFF7A1F2B),
                    ).forEach { (name, design, look) ->
                        // a small sample of the design: its ground and its band, its name on it
                        val (ground, accent) = look
                        Column(
                            Modifier.padding(horizontal = 3.dp).size(76.dp, 40.dp).border(1.dp, Color(0xFF8A8F98)).background(Color(ground))
                                .clickable { vm.slideRun(doc, "design", mapOf("name" to design)) },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                Text(stringResource(name), style = ClearType.Caption, color = if (light((ground and 0xFFFFFF).toInt().toUInt())) Color.Black else Color.White, maxLines = 1)
                            }
                            Box(Modifier.fillMaxWidth().height(6.dp).background(Color(accent)))
                        }
                    }
                }
                RibbonGroup(R.string.slide_background) {
                    RibbonChip(R.string.word_color_none) { vm.slideRun(doc, "background", mapOf("color" to "none")) }
                    Colours { rgb -> vm.slideRun(doc, "background", mapOf("color" to rgb)) }
                }
                RibbonGroup(R.string.slide_background_all) {
                    RibbonChip(R.string.word_color_none) { vm.slideRun(doc, "background", mapOf("color" to "none", "all" to true)) }
                    Colours { rgb -> vm.slideRun(doc, "background", mapOf("color" to rgb, "all" to true)) }
                }
            }
            SlideTab.Format -> {
                RibbonGroup(R.string.slide_fill) {
                    RibbonChip(R.string.word_color_none) { vm.slideShape(doc, "shape.style", mapOf("fill" to "none")) }
                    Colours { rgb -> vm.slideShape(doc, "shape.style", mapOf("fill" to rgb)) }
                }
                RibbonGroup(R.string.slide_outline) {
                    RibbonChip(R.string.word_color_none) { vm.slideShape(doc, "shape.style", mapOf("line" to "none")) }
                    Colours { rgb -> vm.slideShape(doc, "shape.style", mapOf("line" to rgb)) }
                }
                RibbonGroup(R.string.slide_arrange) {
                    RibbonChip(R.string.slide_left) { vm.slideShape(doc, "shape.move", mapOf("dx" to -12)) }
                    RibbonChip(R.string.slide_right) { vm.slideShape(doc, "shape.move", mapOf("dx" to 12)) }
                    RibbonChip(R.string.slide_up) { vm.slideShape(doc, "shape.move", mapOf("dy" to -12)) }
                    RibbonChip(R.string.slide_down) { vm.slideShape(doc, "shape.move", mapOf("dy" to 12)) }
                    RibbonDivider()
                    RibbonChip(R.string.slide_wider) { vm.slideShape(doc, "shape.move", mapOf("dw" to 24)) }
                    RibbonChip(R.string.slide_narrower) { vm.slideShape(doc, "shape.move", mapOf("dw" to -24)) }
                    RibbonChip(R.string.slide_taller) { vm.slideShape(doc, "shape.move", mapOf("dh" to 24)) }
                    RibbonChip(R.string.slide_shorter) { vm.slideShape(doc, "shape.move", mapOf("dh" to -24)) }
                    RibbonDivider()
                    RibbonChip(R.string.slide_rotate) { vm.slideShape(doc, "shape.rotate", mapOf("by" to 15)) }
                    RibbonChip(R.string.slide_front) { vm.slideShape(doc, "shape.order", mapOf("front" to true)) }
                    RibbonChip(R.string.slide_back) { vm.slideShape(doc, "shape.order", mapOf("front" to false)) }
                    RibbonChip(R.string.slide_copy_box) { vm.slideShape(doc, "shape.duplicate") }
                    RibbonChip(R.string.slide_delete_box) { vm.slideShape(doc, "shape.delete") }
                }
            }
            SlideTab.Slide -> {
                RibbonGroup(R.string.slide_new) { NewSlideChips(vm, doc) }
                RibbonGroup(R.string.slide_this) {
                    RibbonChip(R.string.slide_duplicate) { vm.slideRun(doc, "slide.duplicate") }
                    RibbonChip(R.string.slide_delete) { vm.slideRun(doc, "slide.delete") }
                    RibbonChip(R.string.slide_move_back) { vm.slideRun(doc, "slide.move", mapOf("step" to -1)) }
                    RibbonChip(R.string.slide_move_forward) { vm.slideRun(doc, "slide.move", mapOf("step" to 1)) }
                }
            }
        }
    }
}

@Composable
private fun NewSlideChips(vm: AppViewModel, doc: OpenDocument) {
    listOf(
        R.string.slide_layout_content to "content", R.string.slide_layout_title to "title", R.string.slide_layout_title_only to "titleOnly",
        R.string.slide_layout_section to "section", R.string.slide_layout_two to "two", R.string.slide_layout_comparison to "comparison",
        R.string.slide_layout_blank to "blank",
    ).forEach { (name, layout) -> RibbonChip(name) { vm.slideRun(doc, "slide.add", mapOf("layout" to layout)) } }
}
