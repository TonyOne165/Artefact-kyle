package com.chethan616.clearpdf.ui.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.chethan616.clearpdf.R
import com.chethan616.clearpdf.ui.glass.GlassDialog
import com.chethan616.clearpdf.ui.glass.GlassTextField
import com.chethan616.clearpdf.ui.theme.ClearType
import com.chethan616.clearpdf.ui.theme.clear
import com.chethan616.clearpdf.ui.viewer.ExcelGreen
import com.chethan616.clearpdf.ui.viewer.officeGround

/** A function offered while writing formulas: the name the file keeps, its Spanish name, and what it does. */
internal class SheetFunction(val name: String, val spanish: String, val args: String, val es: String, val en: String)

internal val SheetFunctions = listOf(
    SheetFunction("SUM", "SUMA", "(A1:A5)", "Suma los números", "Adds the numbers"),
    SheetFunction("AVERAGE", "PROMEDIO", "(A1:A5)", "Promedio de los números", "Mean of the numbers"),
    SheetFunction("COUNT", "CONTAR", "(A1:A5)", "Cuántas celdas tienen números", "How many cells hold numbers"),
    SheetFunction("COUNTA", "CONTARA", "(A1:A5)", "Cuántas celdas no están vacías", "How many cells are not empty"),
    SheetFunction("MAX", "MAX", "(A1:A5)", "El número más grande", "The largest number"),
    SheetFunction("MIN", "MIN", "(A1:A5)", "El número más pequeño", "The smallest number"),
    SheetFunction("IF", "SI", "(A1>10, \"Sí\", \"No\")", "Un valor si se cumple la condición y otro si no", "One value if true, another if not"),
    SheetFunction("SUMIF", "SUMAR.SI", "(A1:A5, \">10\")", "Suma lo que cumple una condición", "Adds what meets a condition"),
    SheetFunction("COUNTIF", "CONTAR.SI", "(A1:A5, \">10\")", "Cuenta lo que cumple una condición", "Counts what meets a condition"),
    SheetFunction("AVERAGEIF", "PROMEDIO.SI", "(A1:A5, \">10\")", "Promedio de lo que cumple una condición", "Mean of what meets a condition"),
    SheetFunction("VLOOKUP", "BUSCARV", "(valor, A1:C9, 2, FALSE)", "Busca en la primera columna y trae otra", "Looks up a row by its first column"),
    SheetFunction("ROUND", "REDONDEAR", "(A1, 2)", "Redondea a los decimales pedidos", "Rounds to the decimals asked"),
    SheetFunction("ABS", "ABS", "(A1)", "Valor sin signo", "Value without its sign"),
    SheetFunction("SQRT", "RAIZ", "(A1)", "Raíz cuadrada", "Square root"),
    SheetFunction("POWER", "POTENCIA", "(A1, 2)", "Eleva a una potencia", "Raises to a power"),
    SheetFunction("PRODUCT", "PRODUCTO", "(A1:A5)", "Multiplica los números", "Multiplies the numbers"),
    SheetFunction("MOD", "RESIDUO", "(A1, 3)", "Residuo de una división", "Remainder of a division"),
    SheetFunction("INT", "ENTERO", "(A1)", "Parte entera", "Whole part"),
    SheetFunction("MEDIAN", "MEDIANA", "(A1:A5)", "Valor del medio", "Middle value"),
    SheetFunction("STDEV", "DESVEST", "(A1:A5)", "Desviación estándar", "Standard deviation"),
    SheetFunction("AND", "Y", "(A1>0, B1>0)", "Verdadero si todo se cumple", "True if all hold"),
    SheetFunction("OR", "O", "(A1>0, B1>0)", "Verdadero si algo se cumple", "True if any holds"),
    SheetFunction("IFERROR", "SI.ERROR", "(A1/B1, 0)", "Otro valor si hay un error", "A fallback for an error"),
    SheetFunction("CONCATENATE", "CONCATENAR", "(A1, \" \", B1)", "Une textos", "Joins texts"),
    SheetFunction("UPPER", "MAYUSC", "(A1)", "Texto en mayúsculas", "Text in capitals"),
    SheetFunction("LOWER", "MINUSC", "(A1)", "Texto en minúsculas", "Text in small letters"),
    SheetFunction("LEN", "LARGO", "(A1)", "Cuántas letras tiene", "Length of a text"),
    SheetFunction("TODAY", "HOY", "()", "La fecha de hoy", "Today's date"),
    SheetFunction("NOW", "AHORA", "()", "Fecha y hora de ahora", "Date and time now"),
    SheetFunction("PMT", "PAGO", "(tasa, meses, -monto)", "Cuota de un préstamo", "Loan payment"),
)

private val SpanishNames = SheetFunctions.associate { it.spanish to it.name }
private val FunctionCall = Regex("([A-Za-zÁÉÍÓÚÑáéíóúñ][A-Za-zÁÉÍÓÚÑáéíóúñ.]*)\\(")

/**
 * A formula as the engine reads it: Spanish function names in English, `;` between arguments as
 * `,`, and the parentheses left open closed. Text in quotes stays as typed.
 */
internal fun englishFormula(typed: String): String {
    if (!typed.startsWith("=")) return typed
    val out = typed.split('"').mapIndexed { i, part ->
        if (i % 2 == 1) part
        else FunctionCall.replace(part) { m -> (SpanishNames[m.groupValues[1].uppercase()] ?: m.groupValues[1].uppercase()) + "(" }.replace(';', ',')
    }.joinToString("\"")
    val outside = out.split('"').filterIndexed { i, _ -> i % 2 == 0 }.joinToString("")
    val open = outside.count { it == '(' } - outside.count { it == ')' }
    return out + ")".repeat(open.coerceAtLeast(0))
}

private val TrailingReference = Regex("\\$?[A-Z]{1,3}\\$?[0-9]+$")

/** [formula] with the tapped cell [name] in it: after an operator it is added; over a reference it replaces it. */
internal fun addReference(formula: String, name: String): String = when {
    formula.lastOrNull()?.let { it in "=(,;:+-*/<>&^" } == true -> formula + name
    TrailingReference.containsMatchIn(formula) -> TrailingReference.replace(formula) { name }
    else -> "$formula,$name"
}

private val Typing = Regex("[=(,;+\\-*/<>&^]([A-Za-z.]+)$")

/** Under the formula bar while a formula is written: matching functions, the signs, and how to pick cells. */
@Composable
internal fun FormulaHelper(input: String, onInput: (String) -> Unit) {
    val spanish = LocalConfiguration.current.locales[0].language == "es"
    val typed = Typing.find(input)?.groupValues?.get(1)?.uppercase()
    val matches = if (typed == null) emptyList() else SheetFunctions.filter { it.name.startsWith(typed) || it.spanish.startsWith(typed) }
    Column(Modifier.fillMaxWidth().background(officeGround()).padding(horizontal = 8.dp)) {
        Row(Modifier.fillMaxWidth().height(40.dp).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            for (f in matches) {
                val shown = if (spanish) f.spanish else f.name
                Key("$shown(") { onInput(input.dropLast(typed.orEmpty().length) + shown + "(") }
            }
            if (matches.isEmpty()) for (sign in listOf("(", ")", ":", ",", "+", "-", "*", "/", ">", "<", "=", "&", "$")) Key(sign) { onInput(input + sign) }
        }
        Text(stringResource(R.string.sheet_formula_tap), style = ClearType.Caption, color = clear.inkSoft, maxLines = 1)
    }
}

@Composable
private fun Key(label: String, onClick: () -> Unit) {
    Box(
        Modifier.padding(horizontal = 3.dp).height(32.dp).clip(RoundedCornerShape(6.dp))
            .background(ExcelGreen.copy(alpha = 0.22f)).clickable(onClick = onClick).padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = ClearType.BodyStrong, color = clear.ink, maxLines = 1)
    }
}

/** The list of functions, searched by either name; a tap picks one. */
@Composable
internal fun FunctionDialog(onDismiss: () -> Unit, onPick: (SheetFunction) -> Unit) {
    val spanish = LocalConfiguration.current.locales[0].language == "es"
    var search by remember { mutableStateOf("") }
    val shown = SheetFunctions.filter {
        val q = search.trim()
        q.isEmpty() || it.name.contains(q, true) || it.spanish.contains(q, true) || it.es.contains(q, true) || it.en.contains(q, true)
    }
    GlassDialog(onDismiss = onDismiss, title = stringResource(R.string.sheet_insert_function), dismiss = stringResource(R.string.word_cancel), onDismissButton = onDismiss) {
        GlassTextField(search, { search = it }, stringResource(R.string.sheet_search_function), Modifier.fillMaxWidth())
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
            items(shown) { f ->
                Column(Modifier.fillMaxWidth().clickable { onPick(f) }.padding(vertical = 8.dp)) {
                    Text((if (spanish) f.spanish else f.name) + f.args, style = ClearType.BodyStrong, color = clear.ink, maxLines = 1)
                    Text(if (spanish) f.es else f.en, style = ClearType.Caption, color = clear.inkSoft, maxLines = 2)
                }
            }
        }
    }
}
