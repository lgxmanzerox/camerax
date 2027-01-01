package com.example

import com.example.lut.CubeLutExporter
import com.example.lut.CubeLutParser
import com.example.lut.HueBandShifts
import com.example.lut.LookCategory
import com.example.lut.LutCatalog
import com.example.lut.LutMath
import com.example.lut.RecipeAdjustments
import com.example.lut.splitToneToRgbOffsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.math.abs

class LutColorScienceTest {

    @Test
    fun builtInFiltersAreRemovedAndOnlyNeutralRemains() {
        assertTrue(LutCatalog.allBuiltInLooks.isEmpty())
        assertEquals(LookCategory.NEUTRAL, LutCatalog.defaultLook.category)
        assertTrue(LutCatalog.defaultLook.isNeutralBaseline)
    }

    @Test
    fun neutralBaselineIsExactIdentity() {
        val neutral = LutCatalog.neutralLook
        val out = FloatArray(3)
        for (v in listOf(0f, 0.25f, 0.5f, 0.75f, 1f)) {
            LutMath.evaluateColor(v, v, v, neutral, out)
            assertTrue("Expected identity at $v, got ${out.toList()}", abs(out[0] - v) < 0.005f)
            assertTrue("Expected identity at $v, got ${out.toList()}", abs(out[1] - v) < 0.005f)
            assertTrue("Expected identity at $v, got ${out.toList()}", abs(out[2] - v) < 0.005f)
        }
    }

    @Test
    fun hueBandsSerializeRoundTrip() {
        val src = HueBandShifts(
            hueDeg = floatArrayOf(12f, -5f, 20f, -15f, 8f, -3f),
            satMult = floatArrayOf(1.2f, 0.8f, 1.0f, 1.3f, 0.7f, 1.1f),
            lumShift = floatArrayOf(0.05f, -0.02f, 0.1f, -0.08f, 0f, 0.03f)
        )
        val raw = src.serialize()
        val parsed = HueBandShifts.deserialize(raw)
        for (i in 0..5) {
            assertEquals(src.hueDeg[i], parsed.hueDeg[i], 0.001f)
            assertEquals(src.satMult[i], parsed.satMult[i], 0.001f)
            assertEquals(src.lumShift[i], parsed.lumShift[i], 0.001f)
        }
    }

    @Test
    fun splitToneOffsetsAreLumaNeutral() {
        for (hue in listOf(0f, 40f, 120f, 210f, 290f)) {
            val rgb = splitToneToRgbOffsets(hue, 1f)
            val lumaDelta = 0.299f * rgb[0] + 0.587f * rgb[1] + 0.114f * rgb[2]
            assertTrue("Expected luma-neutral split tone at hue=$hue, got $lumaDelta", abs(lumaDelta) < 0.0005f)
        }
    }

    @Test
    fun cubeExporterRoundTripsWithParser() {
        val base = LutCatalog.neutralLook
        val adj = RecipeAdjustments(
            intensity = 0.85f,
            contrast = 0.12f,
            temperature = 0.15f,
            shadowHue = 200f,
            shadowSat = 0.35f,
            highlightHue = 40f,
            highlightSat = 0.25f
        )
        val exported = LutMath.buildExportCubeTable("Custom Test", base, adj, exportSize = 8)
        val bytesOut = ByteArrayOutputStream()
        CubeLutExporter.writeToStream(exported, bytesOut)
        val parsed = CubeLutParser.parse(ByteArrayInputStream(bytesOut.toByteArray()))
        assertEquals("Custom Test", parsed.title)
        assertEquals(8, parsed.size)
        assertEquals(exported.table.size, parsed.table.size)
        for (i in exported.table.indices) {
            assertEquals(exported.table[i], parsed.table[i], 0.0001f)
        }
    }
}
