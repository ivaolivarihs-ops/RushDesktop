package com.rush.flashcards.ui.components

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownInlineVisualTransformationTest {
    @Test
    fun `well formed bold and italic markers render as styled text without marker characters`() {
        val source = "**Bold** and *italic*"
        val transformed = MarkdownInlineVisualTransformation.filter(AnnotatedString(source))

        assertEquals("Bold and italic", transformed.text.text)
        assertTrue(transformed.text.spanStyles.any { it.item.fontWeight == FontWeight.Bold })
        assertTrue(transformed.text.spanStyles.any { it.item.fontStyle == FontStyle.Italic })
    }

    @Test
    fun `literal asterisks and unmatched markers remain visible`() {
        val source = "2 * 3, x*y*z, and *unfinished"
        val transformed = MarkdownInlineVisualTransformation.filter(AnnotatedString(source))

        assertEquals(source, transformed.text.text)
    }

    @Test
    fun `cursor offset mapping stays in range and monotonic when markers are hidden`() {
        val source = "**Bold** and *italic*"
        val transformed = MarkdownInlineVisualTransformation.filter(AnnotatedString(source))
        val mapping = transformed.offsetMapping

        var last = 0
        for (offset in 0..source.length) {
            val mapped = mapping.originalToTransformed(offset)
            assertTrue(mapped in 0..transformed.text.length)
            assertTrue(mapped >= last)
            last = mapped
        }

        last = 0
        for (offset in 0..transformed.text.length) {
            val mapped = mapping.transformedToOriginal(offset)
            assertTrue(mapped in 0..source.length)
            assertTrue(mapped >= last)
            last = mapped
        }
    }
}
