package com.chethan616.clearpdf.ui

import com.chethan616.clearpdf.ui.sheets.addReference
import com.chethan616.clearpdf.ui.sheets.englishFormula
import org.junit.Assert.assertEquals
import org.junit.Test

class SheetFormulaTest {
    @Test
    fun spanishNamesBecomeTheFilesNames() {
        assertEquals("=SUM(A1:A3)", englishFormula("=suma(A1:A3"))
        assertEquals("=IF(A1>1,\"suma(;\",AVERAGE(B1,B2))", englishFormula("=SI(A1>1;\"suma(;\";promedio(B1;B2))"))
        assertEquals("plain (text; here", englishFormula("plain (text; here"))
    }

    @Test
    fun tappedCellsGoIntoTheFormula() {
        assertEquals("=SUM(A1", addReference("=SUM(", "A1"))
        assertEquals("=SUM(B2", addReference("=SUM(A1", "B2"))
        assertEquals("=SUM(A1:B2", addReference("=SUM(A1:", "B2"))
        assertEquals("=A1+B2", addReference("=A1+", "B2"))
    }
}
