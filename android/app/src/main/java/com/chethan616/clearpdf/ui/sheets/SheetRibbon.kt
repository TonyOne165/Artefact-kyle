package com.chethan616.clearpdf.ui.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.chethan616.clearpdf.R
import com.chethan616.clearpdf.ui.LucideIcons
import com.chethan616.clearpdf.ui.glass.GlassDialog
import com.chethan616.clearpdf.ui.glass.GlassTextField
import com.chethan616.clearpdf.ui.theme.ClearType
import com.chethan616.clearpdf.ui.theme.clear
import com.chethan616.clearpdf.ui.viewer.ExcelGreen
import com.chethan616.clearpdf.ui.viewer.RibbonHeader
import com.chethan616.clearpdf.ui.viewer.RibbonChip
import com.chethan616.clearpdf.ui.viewer.RibbonDivider
import com.chethan616.clearpdf.ui.viewer.RibbonGroup
import com.chethan616.clearpdf.ui.viewer.RibbonKey
import com.chethan616.clearpdf.ui.viewer.RibbonRow
import com.chethan616.clearpdf.ui.viewer.Swatch

/** The ribbon's height: the tabs and two rows of tools. */
internal val SheetRibbonHeight = 136.dp

private enum class SheetTab(val title: Int) {
    File(R.string.word_tab_file),
    Home(R.string.word_tab_home),
    Insert(R.string.word_insert),
    Formulas(R.string.sheet_tab_formulas),
    Data(R.string.sheet_tab_data),
}

private enum class SheetPicker { TextColor, Fill, Borders }

/** What the ribbon asks a typed value for. */
private enum class SheetAsk(val title: Int) {
    ColumnWidth(R.string.sheet_column_width),
    RowHeight(R.string.sheet_row_height),
    Rename(R.string.sheet_rename),
}

/** What the ribbon does to the workbook. */
internal class SheetActions(
    /** Run a GridCraft command on the chosen cells; [needsCell] ones ask for a choice first. */
    val run: (command: String, params: Map<String, Any?>, needsCell: Boolean) -> Unit,
    val newSheet: () -> Unit,
    val picture: () -> Unit,
    /** Sign at the chosen cell, with the saved signature or a new one. */
    val sign: (saved: Boolean) -> Unit,
    val functions: () -> Unit,
    val export: (format: String) -> Unit,
    val save: () -> Unit,
    val print: () -> Unit,
    val share: () -> Unit,
    val back: () -> Unit,
    val search: () -> Unit,
)

/**
 * A workbook's tools at the top, as a spreadsheet program lays them out: Back, the tabs (File,
 * Home, Insert, Formulas, Data), search, and under them the tab's tools on a solid ground.
 */
@Composable
internal fun SheetRibbon(actions: SheetActions, canUndo: Boolean, canRedo: Boolean, searching: Boolean, sheetName: String) {
    var tab by remember { mutableStateOf(SheetTab.Home) }
    var picker by remember { mutableStateOf<SheetPicker?>(null) }
    var ask by remember { mutableStateOf<SheetAsk?>(null) }
    val c = clear
    fun cells(command: String, params: Map<String, Any?> = emptyMap()) {
        picker = null
        actions.run(command, params, true)
    }
    fun book(command: String, params: Map<String, Any?> = emptyMap()) = actions.run(command, params, false)

    Column(Modifier.fillMaxWidth().height(SheetRibbonHeight)) {
        RibbonHeader(
            ExcelGreen, SheetTab.entries.map { it.title }, tab.ordinal, { tab = SheetTab.entries[it]; picker = null },
            leading = { RibbonKey(LucideIcons.ChevronLeft, R.string.common_back, tint = Color.White) { actions.back() } },
            trailing = {
                RibbonKey(LucideIcons.Undo2, R.string.word_undo, enabled = canUndo, tint = Color.White) { book("edit.undo") }
                RibbonKey(LucideIcons.Redo2, R.string.word_redo, enabled = canRedo, tint = Color.White) { book("edit.redo") }
                RibbonKey(if (searching) LucideIcons.X else LucideIcons.Search, R.string.viewer_find_in_document, tint = Color.White) { actions.search() }
            },
        )
        when (tab) {
            SheetTab.File -> {
                RibbonGroup(R.string.word_group_export) {
                    RibbonChip(R.string.office_export_pdf) { actions.export("pdf") }
                    RibbonChip(R.string.sheet_save_xlsx) { actions.export("xlsx") }
                    RibbonChip(R.string.sheet_save_csv) { actions.export("csv") }
                }
                RibbonGroup(R.string.word_group_document) {
                    RibbonChip(R.string.word_save) { actions.save() }
                    RibbonChip(R.string.sheet_print) { actions.print() }
                    RibbonChip(R.string.word_share) { actions.share() }
                }
            }
            SheetTab.Home -> {
                RibbonRow {
                    RibbonKey(LucideIcons.Scissors, R.string.sheet_cut) { cells("edit.cut") }
                    RibbonKey(LucideIcons.Copy, R.string.sheet_copy) { cells("edit.copy") }
                    RibbonKey(LucideIcons.ClipboardPaste, R.string.sheet_paste) { cells("edit.paste") }
                    RibbonDivider()
                    RibbonKey(LucideIcons.Bold, R.string.word_bold) { cells("home.bold") }
                    RibbonKey(LucideIcons.Italic, R.string.word_italic) { cells("home.italic") }
                    RibbonKey(LucideIcons.Underline, R.string.common_tool_underline) { cells("home.underline") }
                    RibbonKey(LucideIcons.Strikethrough, R.string.word_strikethrough) { cells("home.strikethrough") }
                    RibbonKey(LucideIcons.AArrowDown, R.string.word_font_smaller) { cells("home.decreaseFontSize") }
                    RibbonKey(LucideIcons.AArrowUp, R.string.word_font_bigger) { cells("home.increaseFontSize") }
                    RibbonDivider()
                    RibbonKey(LucideIcons.TextColor, R.string.word_text_color, on = picker == SheetPicker.TextColor) { picker = if (picker == SheetPicker.TextColor) null else SheetPicker.TextColor }
                    RibbonKey(LucideIcons.PaintBucket, R.string.sheet_fill, on = picker == SheetPicker.Fill) { picker = if (picker == SheetPicker.Fill) null else SheetPicker.Fill }
                    RibbonKey(LucideIcons.Borders, R.string.sheet_borders, on = picker == SheetPicker.Borders) { picker = if (picker == SheetPicker.Borders) null else SheetPicker.Borders }
                    RibbonDivider()
                    RibbonKey(LucideIcons.Trash2, R.string.sheet_clear) { cells("edit.clearContents") }
                    RibbonKey(LucideIcons.ClearFormat, R.string.word_clear_format) { cells("edit.clearFormats") }
                }
                when (picker) {
                    SheetPicker.TextColor -> RibbonRow {
                        listOf(
                            R.string.sheet_black to "000000", R.string.word_color_red to "C00000", R.string.word_color_orange to "ED7D31",
                            R.string.word_color_green to "00B050", R.string.word_color_blue to "0070C0", R.string.word_color_purple to "7030A0",
                            R.string.word_color_gray to "808080",
                        ).forEach { (name, rgb) -> Swatch(name, Color(0xFF000000 or rgb.toLong(16))) { cells("home.fontColor", mapOf("color" to "#$rgb")) } }
                    }
                    SheetPicker.Fill -> RibbonRow {
                        RibbonChip(R.string.sheet_fill_none) { cells("home.fillColor", mapOf("color" to "none")) }
                        listOf(
                            R.string.sheet_fill_yellow to "FFF2A8", R.string.sheet_fill_green to "C9F2D0", R.string.sheet_fill_blue to "CFE3FF",
                            R.string.sheet_fill_pink to "FFD3E0", R.string.word_color_orange to "F4B183", R.string.word_color_gray to "D9D9D9",
                        ).forEach { (name, rgb) -> Swatch(name, Color(0xFF000000 or rgb.toLong(16))) { cells("home.fillColor", mapOf("color" to "#$rgb")) } }
                    }
                    SheetPicker.Borders -> RibbonRow {
                        listOf(
                            R.string.sheet_borders_all to "all", R.string.sheet_borders_outside to "outside",
                            R.string.sheet_borders_bottom to "bottom", R.string.sheet_borders_none to "none",
                        ).forEach { (name, preset) -> RibbonChip(name) { cells("home.borders", mapOf("preset" to preset)) } }
                    }
                    null -> RibbonRow {
                        RibbonKey(LucideIcons.AlignLeft, R.string.word_align_left) { cells("home.alignLeft") }
                        RibbonKey(LucideIcons.AlignCenter, R.string.word_align_center) { cells("home.alignCenter") }
                        RibbonKey(LucideIcons.AlignRight, R.string.word_align_right) { cells("home.alignRight") }
                        RibbonKey(LucideIcons.AlignTop, R.string.sheet_align_top) { cells("home.alignTop") }
                        RibbonKey(LucideIcons.AlignMiddle, R.string.sheet_align_middle) { cells("home.alignMiddle") }
                        RibbonKey(LucideIcons.AlignBottom, R.string.sheet_align_bottom) { cells("home.alignBottom") }
                        RibbonKey(LucideIcons.WrapText, R.string.sheet_wrap) { cells("home.wrapText") }
                        RibbonChip(R.string.sheet_merge) { cells("home.mergeCenter") }
                        RibbonChip(R.string.sheet_unmerge) { cells("home.unmergeCells") }
                        RibbonDivider()
                        RibbonChip(R.string.sheet_currency) { cells("home.accounting", mapOf("symbol" to "$")) }
                        RibbonKey(LucideIcons.Percent, R.string.sheet_percent) { cells("home.percent") }
                        RibbonKey(LucideIcons.Hash, R.string.sheet_comma) { cells("home.comma") }
                        RibbonChip(R.string.sheet_more_decimals) { cells("home.increaseDecimal") }
                        RibbonChip(R.string.sheet_fewer_decimals) { cells("home.decreaseDecimal") }
                        RibbonChip(R.string.sheet_date) { cells("home.numberFormat", mapOf("code" to "dd/mm/yyyy")) }
                        RibbonDivider()
                        listOf(
                            R.string.sheet_style_title to "Title", R.string.sheet_style_heading to "Heading 1", R.string.sheet_style_total to "Total",
                            R.string.sheet_style_good to "Good", R.string.sheet_style_bad to "Bad", R.string.sheet_style_neutral to "Neutral",
                            R.string.sheet_style_normal to "Normal",
                        ).forEach { (name, style) -> RibbonChip(name) { cells("home.cellStyle", mapOf("name" to style)) } }
                    }
                }
            }
            SheetTab.Insert -> {
                RibbonGroup(R.string.sheet_group_cells) {
                    RibbonChip(R.string.sheet_insert_row) { cells("home.insertRows") }
                    RibbonChip(R.string.sheet_insert_column) { cells("home.insertColumns") }
                    RibbonChip(R.string.word_delete_row) { cells("home.deleteRows") }
                    RibbonChip(R.string.word_delete_column) { cells("home.deleteColumns") }
                    RibbonDivider()
                    RibbonChip(R.string.sheet_column_width) { ask = SheetAsk.ColumnWidth }
                    RibbonChip(R.string.sheet_row_height) { ask = SheetAsk.RowHeight }
                    RibbonChip(R.string.sheet_autofit) { cells("home.autofitColumnWidth") }
                    RibbonDivider()
                    RibbonChip(R.string.sheet_hide_rows) { cells("home.hideRows") }
                    RibbonChip(R.string.sheet_show_rows) { cells("home.unhideRows") }
                    RibbonChip(R.string.sheet_hide_columns) { cells("home.hideColumns") }
                    RibbonChip(R.string.sheet_show_columns) { cells("home.unhideColumns") }
                }
                RibbonRow {
                    RibbonChip(R.string.office_picture) { actions.picture() }
                    RibbonChip(R.string.sign_draw) { actions.sign(false) }
                    RibbonChip(R.string.sign_saved) { actions.sign(true) }
                    RibbonDivider()
                    listOf(
                        R.string.sheet_chart_area to "area", R.string.sheet_chart_scatter to "scatter", R.string.sheet_chart_doughnut to "doughnut",
                        R.string.sheet_chart_column to "column", R.string.sheet_chart_bar to "bar",
                        R.string.sheet_chart_line to "line", R.string.sheet_chart_pie to "pie",
                    ).forEach { (name, type) -> RibbonChip(name) { cells("insert.chart", mapOf("type" to type)) } }
                    RibbonDivider()
                    RibbonChip(R.string.sheet_new) { actions.newSheet() }
                    RibbonChip(R.string.sheet_rename) { ask = SheetAsk.Rename }
                    RibbonChip(R.string.sheet_delete) { book("home.deleteSheet") }
                }
            }
            SheetTab.Formulas -> {
                RibbonGroup(R.string.sheet_group_functions) {
                    RibbonChip(R.string.sheet_insert_function, on = true) { actions.functions() }
                    listOf(
                        R.string.sheet_sum to "SUM", R.string.sheet_average to "AVERAGE", R.string.sheet_count to "COUNT",
                        R.string.sheet_max to "MAX", R.string.sheet_min to "MIN",
                    ).forEach { (name, function) -> RibbonChip(name) { cells("formulas.autoSum", mapOf("function" to function)) } }
                }
                Text(stringResource(R.string.sheet_formula_hint), style = ClearType.Caption, color = c.inkSoft, maxLines = 2, modifier = Modifier.padding(8.dp))
            }
            SheetTab.Data -> {
                RibbonGroup(R.string.sheet_group_sort) {
                    RibbonChip(R.string.sheet_sort_az) { cells("data.sortAscending") }
                    RibbonChip(R.string.sheet_sort_za) { cells("data.sortDescending") }
                    RibbonDivider()
                    RibbonChip(R.string.sheet_remove_duplicates) { cells("data.removeDuplicates") }
                    RibbonChip(R.string.sheet_fill_down) { cells("edit.fillDown") }
                    RibbonChip(R.string.sheet_fill_right) { cells("edit.fillRight") }
                    RibbonChip(R.string.sheet_gridlines) { book("view.gridlines") }
                }
                RibbonGroup(R.string.sheet_group_freeze) {
                    RibbonChip(R.string.sheet_freeze_here) { cells("view.freezePanes") }
                    RibbonChip(R.string.sheet_freeze_top) { book("view.freezeTopRow") }
                    RibbonChip(R.string.sheet_unfreeze) { book("view.unfreezePanes") }
                }
            }
        }
    }

    ask?.let { what ->
        var typed by remember(what) { mutableStateOf(if (what == SheetAsk.Rename) sheetName else "") }
        GlassDialog(
            onDismiss = { ask = null },
            title = stringResource(what.title),
            confirm = stringResource(R.string.word_apply),
            onConfirm = {
                val number = typed.replace(',', '.').trim().toFloatOrNull()?.takeIf { it > 0f }
                when (what) {
                    SheetAsk.ColumnWidth -> number?.let { cells("home.columnWidth", mapOf("chars" to it)) }
                    SheetAsk.RowHeight -> number?.let { cells("home.rowHeight", mapOf("points" to it)) }
                    SheetAsk.Rename -> typed.trim().takeIf { it.isNotEmpty() }?.let { book("sheet.rename", mapOf("name" to it)) }
                }
                ask = null
            },
            dismiss = stringResource(R.string.word_cancel),
            onDismissButton = { ask = null },
        ) {
            GlassTextField(
                typed, { typed = it },
                stringResource(
                    when (what) {
                        SheetAsk.ColumnWidth -> R.string.sheet_width_hint
                        SheetAsk.RowHeight -> R.string.sheet_height_hint
                        SheetAsk.Rename -> R.string.sheet_rename
                    },
                ),
                Modifier.fillMaxWidth().background(Color.Transparent),
                keyboardOptions = KeyboardOptions(keyboardType = if (what == SheetAsk.Rename) KeyboardType.Text else KeyboardType.Decimal),
            )
        }
    }
}
