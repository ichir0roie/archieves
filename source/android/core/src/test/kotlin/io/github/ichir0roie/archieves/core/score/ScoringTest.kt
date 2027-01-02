package io.github.ichir0roie.archieves.core.score

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ScoringTest {
    @Serializable
    private data class Case(
        val x: Double,
        val y: Double,
        val arrowRatio: Double,
        val allIn: Boolean,
        val innerTen: Boolean,
        val score: Int,
    )

    @Test
    fun `Web と同じ帯になる`() {
        val file = File(System.getProperty("archieves.testdata"), "scoring.json")
        val cases = Json.decodeFromString<List<Case>>(file.readText())
        assertTrue(cases.isNotEmpty())
        for (case in cases) {
            val rules = ScoringRules(case.arrowRatio, case.allIn, case.innerTen)
            assertEquals(case.toString(), case.score, scoreAtPosition(case.x, case.y, rules))
        }
    }

    @Test
    fun `X は 10 点、外れと分からない帯は 0 点`() {
        assertEquals(10, scoreToInt(X_SCORE))
        assertEquals(10, scoreToInt(10))
        assertEquals(1, scoreToInt(1))
        assertEquals(0, scoreToInt(MISS_SCORE))
        assertEquals(0, scoreToInt(-3))
    }

    @Test
    fun `点数表には X と M を文字で出す`() {
        assertEquals("X", scoreToLabel(X_SCORE))
        assertEquals("10", scoreToLabel(10))
        assertEquals("1", scoreToLabel(1))
        assertEquals("M", scoreToLabel(MISS_SCORE))
        assertEquals("M", scoreToLabel(-3))
    }
}
