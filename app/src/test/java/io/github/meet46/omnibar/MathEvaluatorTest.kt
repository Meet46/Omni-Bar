package io.github.meet46.omnibar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MathEvaluatorTest {

    private fun success(input: String): MathResult.Success {
        val result = MathEvaluator.evaluate(input)
        assertTrue("$input → $result", result is MathResult.Success)
        return result as MathResult.Success
    }

    private fun clip(input: String) = MathEvaluator.clipboardValue(success(input).value)

    @Test
    fun percentAddAndSubtract() {
        assertEquals("2183", clip("1850 + 18%"))
        assertEquals("2250", clip("2500 - 10%"))
    }

    @Test
    fun percentOfOtherOperation() {
        assertEquals("20", clip("200 * 10%"))
    }

    @Test
    fun gstAdd() {
        val result = success("1000 gst 18")
        assertEquals("1180", MathEvaluator.clipboardValue(result.value))
        assertEquals("180", MathEvaluator.clipboardValue(result.gstAmount!!))
        assertEquals("1180", clip("1000 + gst 18"))
    }

    @Test
    fun gstRemove() {
        val result = success("1000 - gst 18")
        assertEquals("847.46", MathEvaluator.clipboardValue(result.value))
        assertEquals("152.54", MathEvaluator.clipboardValue(result.gstAmount!!))
        assertEquals("= 847.46 · GST 152.54", MathEvaluator.preview(result))
    }

    @Test
    fun parenthesesAndDivision() {
        assertEquals("300", clip("(100 + 50) * 2"))
        assertEquals("3.33", clip("10 / 3"))
    }

    @Test
    fun normalizesCommasAndMultiplySigns() {
        assertEquals("2183", clip("1,850 + 18%"))
        assertEquals("15", clip("5 x 3"))
        assertEquals("15", clip("5×3"))
        assertEquals("2.5", clip("5 ÷ 2"))
    }

    @Test
    fun errors() {
        assertEquals(MathResult.Error(MathEvaluator.DIVIDE_BY_ZERO), MathEvaluator.evaluate("5 / 0"))
        assertTrue(MathEvaluator.evaluate("5 +") is MathResult.Error)
        assertTrue(MathEvaluator.evaluate("5 /") is MathResult.Error)
        assertTrue(MathEvaluator.evaluate("(2 + 3") is MathResult.Error)
        assertTrue(MathEvaluator.evaluate("1000 gst") is MathResult.Error)
    }

    @Test
    fun notMath() {
        assertEquals(MathResult.NotMath, MathEvaluator.evaluate("hello"))
        assertEquals(MathResult.NotMath, MathEvaluator.evaluate("482913"))
        assertEquals(MathResult.NotMath, MathEvaluator.evaluate("   "))
    }

    @Test
    fun previewUsesIndianGrouping() {
        assertEquals("= 2,183.00", MathEvaluator.preview(success("1850 + 18%")))
        assertEquals("= 1,00,000.00", MathEvaluator.preview(success("50000 * 2")))
        assertEquals("= 1,180.00 · GST 180.00", MathEvaluator.preview(success("1000 gst 18")))
        assertEquals("-1,234.50", MathEvaluator.formatIndian(-1234.5))
    }
}
