package com.mosta.coveringletter.pdf

import org.apache.pdfbox.Loader
import org.apache.pdfbox.cos.COSNumber
import org.apache.pdfbox.contentstream.operator.Operator
import org.apache.pdfbox.pdfparser.PDFStreamParser
import org.apache.pdfbox.text.PDFTextStripper
import org.apache.pdfbox.text.TextPosition
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ResumePdfGeneratorTests {
	private val generator = ResumePdfGenerator()

	@Test
	fun `creates readable formatted PDF with headings bullets and Unicode`() {
		val pdf = generator.create(
			"""
				Alex Morgan
				Senior Software Engineer

				## PROFESSIONAL SUMMARY
				Built reliable systems for Málaga customers.

				EXPERIENCE
				- Improved deployment time by 40%.
				- Led customer workshops and delivery.

				Education
				BSc Computer Science
			""".trimIndent()
		)

		Loader.loadPDF(pdf).use { document ->
			val text = PDFTextStripper().getText(document)
			assertEquals(1, document.numberOfPages)
			assertTrue(text.contains("Alex Morgan"))
			assertTrue(text.contains("PROFESSIONAL SUMMARY"))
			assertTrue(text.contains("Málaga"))
			assertTrue(text.contains("Improved deployment time by 40%"))
			assertTrue(text.contains("BSc Computer Science"))
			assertTrue(!text.contains("##"))
		}
	}

	@Test
	fun `aligns bullet marker vertically with the first line of bullet text`() {
		val pdf = generator.create("Alex Morgan\n\nEXPERIENCE\n- Delivered measurable results for customers.")

		Loader.loadPDF(pdf).use { document ->
			val tokens = PDFStreamParser(document.getPage(0)).parse()
			val marker = tokens.mapIndexedNotNull { index, token ->
				if (token !is Operator || token.name != "re") return@mapIndexedNotNull null
				val x = (tokens[index - 4] as COSNumber).floatValue()
				val y = (tokens[index - 3] as COSNumber).floatValue()
				val width = (tokens[index - 2] as COSNumber).floatValue()
				val height = (tokens[index - 1] as COSNumber).floatValue()
				if (x > 52f && width == 3f && height == 3f) y + height / 2 else null
			}.first()
			val bulletTextBaseline = tokens.mapIndexedNotNull { index, token ->
				if (token !is Operator || token.name != "Td") return@mapIndexedNotNull null
				val x = (tokens[index - 2] as COSNumber).floatValue()
				val y = (tokens[index - 1] as COSNumber).floatValue()
				y.takeIf { x > 62f }
			}.first()

			assertTrue(
				marker - bulletTextBaseline in 2f..4f,
				"Expected the bullet marker to sit on the text's visual center line; marker center=$marker, text baseline=$bulletTextBaseline"
			)
		}
	}

	@Test
	fun `draws a horizontal divider between experience entries only`() {
		val pdf = generator.create(
			"""
				Alex Morgan

				EXPERIENCE
				Senior Engineer at Acme
				- Improved deployment time by 40%.

				Staff Engineer at Globex
				- Led customer workshops.

				EDUCATION
				BSc Computer Science
			""".trimIndent()
		)

		Loader.loadPDF(pdf).use { document ->
			val parser = PDFStreamParser(document.getPage(0))
			val horizontalRuleCount = parser.parse().filterIsInstance<Operator>().count { it.name == "S" }

			assertEquals(3, horizontalRuleCount)
		}
	}

	@Test
	fun `places section and experience rules in text free gaps`() {
		val pdf = generator.create(
			"""
				Alex Morgan

				EXPERIENCE
				Senior Engineer at Acme
				- Improved deployment time by 40%.

				Staff Engineer at Globex
				- Led customer workshops and delivery.

				EDUCATION
				BSc Computer Science
			""".trimIndent()
		)

		Loader.loadPDF(pdf).use { document ->
			val page = document.getPage(0)
			val rulePositions = horizontalRulePositionsFromTop(page)
			val textBounds = mutableListOf<TextBounds>()
			val stripper = object : PDFTextStripper() {
				override fun processTextPosition(text: TextPosition) {
					textBounds.add(TextBounds(text.unicode, text.yDirAdj, text.yDirAdj + text.heightDir))
					super.processTextPosition(text)
				}
			}
			stripper.getText(document)

			assertEquals(3, rulePositions.size)
			rulePositions.forEach { ruleY ->
				val nearestTextGap = textBounds.minOf { bounds ->
					when {
						ruleY < bounds.top -> bounds.top - ruleY
						ruleY > bounds.bottom -> ruleY - bounds.bottom
						else -> 0f
					}
				}
				assertTrue(
					nearestTextGap >= 6f,
					"Expected horizontal rule at y=$ruleY to have at least 6 points of clearance from text; found $nearestTextGap near ${textBounds.minBy { bounds -> if (ruleY < bounds.top) bounds.top - ruleY else if (ruleY > bounds.bottom) ruleY - bounds.bottom else 0f }}"
				)
			}
		}
	}

	@Test
	fun `creates additional pages rather than dropping longer resume content`() {
		val resume = buildString {
			appendLine("Alex Morgan")
			appendLine()
			appendLine("EXPERIENCE")
			(1..160).forEach { appendLine("- Delivered measurable project outcome number $it for customers.") }
		}

		val pdf = generator.create(resume)

		Loader.loadPDF(pdf).use { document ->
			assertTrue(document.numberOfPages > 1)
			val text = PDFTextStripper().getText(document)
			assertTrue(text.contains("outcome number 1"))
			assertTrue(text.contains("outcome number 160"))
		}
	}

	private fun horizontalRulePositionsFromTop(page: org.apache.pdfbox.pdmodel.PDPage): List<Float> {
		val tokens = PDFStreamParser(page).parse()
		val positions = mutableListOf<Float>()
		var moveToY: Float? = null
		var lineToY: Float? = null
		tokens.forEachIndexed { index, token ->
			if (token !is Operator) return@forEachIndexed
			when (token.name) {
				"m" -> moveToY = (tokens[index - 1] as COSNumber).floatValue()
				"l" -> lineToY = (tokens[index - 1] as COSNumber).floatValue()
				"S" -> moveToY?.takeIf { it == lineToY }?.let { positions.add(page.mediaBox.height - it) }
			}
		}
		return positions
	}

	private data class TextBounds(val text: String, val top: Float, val bottom: Float)
}