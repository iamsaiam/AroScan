package com.aroet.aroscan
import com.aroet.aroscan.core.scanning.FormulaCalculator
import org.junit.Assert.*
import org.junit.Test
class FormulaCalculatorTest {
    @Test fun respectsPrecedenceBracketsAndPowers() {
        assertEquals(14.0, FormulaCalculator.evaluate("2 + 3 × 4"), 0.0001)
        assertEquals(20.0, FormulaCalculator.evaluate("(2+3)*4"), 0.0001)
        assertEquals(512.0, FormulaCalculator.evaluate("2^3^2"), 0.0001)
        assertEquals(-4.0, FormulaCalculator.evaluate("-2^2"), 0.0001)
        assertEquals(0.25, FormulaCalculator.evaluate("2^-2"), 0.0001)
    }
    @Test fun rejectsUnreviewedAndInvalidExpressions() {
        listOf("text 12", "4/0", "(2+3", "2+3junk", "").forEach {
            assertTrue(it, runCatching { FormulaCalculator.evaluate(it) }.isFailure)
        }
    }
}
