package com.example

import com.example.lut.LookCategory
import com.example.lut.LutCatalog
import com.example.lut.LutMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class LutColorScienceTest {

    @Test
    fun allBuiltInLooksHaveUniqueIds() {
        val ids = LutCatalog.allBuiltInLooks.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertEquals(31, ids.size)
    }

    @Test
    fun colorLooksKeepBlackMidGreyAndWhiteClean() {
        val out = FloatArray(3)
        val colorLooks = LutCatalog.allBuiltInLooks.filter { !it.isMonochrome }

        for (look in colorLooks) {
            // 1. Pure black stays neutral (faded cinema stocks allow < 0.02 subtle shadow toe)
            LutMath.evaluateColor(0f, 0f, 0f, look, out)
            val blkSpread = max(out[0], max(out[1], out[2])) - min(out[0], min(out[1], out[2]))
            val maxBlkSpread = if (look.fade > 0f) 0.02f else 0.005f
            assertTrue("${look.id} tinted black: ${out.toList()}", blkSpread < maxBlkSpread)

            // 2. Neutral mid-grey stays genuinely neutral (no color wash; Day-for-Night allows subtle moonlight cool)
            LutMath.evaluateColor(0.5f, 0.5f, 0.5f, look, out)
            val midSpread = max(out[0], max(out[1], out[2])) - min(out[0], min(out[1], out[2]))
            val maxMidSpread = if (look.id == "cine_day_night") 0.06f else 0.03f
            assertTrue("${look.id} washed mid-grey: ${out.toList()} (spread=$midSpread)", midSpread < maxMidSpread)

            // 3. Pure white stays crisp & neutral (never muddy grey or yellow/blue cast)
            LutMath.evaluateColor(1f, 1f, 1f, look, out)
            val whtMin = min(out[0], min(out[1], out[2]))
            val whtSpread = max(out[0], max(out[1], out[2])) - whtMin
            val maxWhtSpread = if (look.id == "cine_day_night") 0.04f else 0.025f
            assertTrue("${look.id} tinted white: ${out.toList()} (spread=$whtSpread)", whtSpread < maxWhtSpread)
            if (look.exposureEv >= 0f) {
                assertTrue("${look.id} crushed white: ${out.toList()}", whtMin >= 0.90f)
            }
        }
    }

    @Test
    fun bmdRec709IsNearlyIdentity() {
        val neutral = LutCatalog.findById("cine_rec709")!!
        val out = FloatArray(3)
        for (v in listOf(0f, 0.25f, 0.5f, 0.75f, 1f)) {
            LutMath.evaluateColor(v, v, v, neutral, out)
            assertTrue("Expected near-identity at $v, got ${out.toList()}", abs(out[0] - v) < 0.02f)
            assertTrue("Expected near-identity at $v, got ${out.toList()}", abs(out[1] - v) < 0.02f)
            assertTrue("Expected near-identity at $v, got ${out.toList()}", abs(out[2] - v) < 0.02f)
        }
    }

    @Test
    fun classicChromeDiffersFromVelviaOnColorSwatch() {
        val cc = LutCatalog.findById("fuji_classic_chrome")!!
        val vlv = LutCatalog.findById("fuji_velvia")!!
        val ccOut = FloatArray(3)
        val vlvOut = FloatArray(3)

        // Saturated sky-blue swatch
        LutMath.evaluateColor(0.20f, 0.50f, 0.85f, cc, ccOut)
        LutMath.evaluateColor(0.20f, 0.50f, 0.85f, vlv, vlvOut)

        val ccSat = max(ccOut[0], max(ccOut[1], ccOut[2])) - min(ccOut[0], min(ccOut[1], ccOut[2]))
        val vlvSat = max(vlvOut[0], max(vlvOut[1], vlvOut[2])) - min(vlvOut[0], min(vlvOut[1], vlvOut[2]))
        assertTrue("Expected Velvia ($vlvSat) more saturated than Classic Chrome ($ccSat)", vlvSat > ccSat + 0.12f)
        assertTrue(cc.category == LookCategory.FUJI_COLOR)
    }

    @Test
    fun hueBandsSerializeRoundTrip() {
        val src = com.example.lut.HueBandShifts(
            hueDeg = floatArrayOf(12f, -5f, 20f, -15f, 8f, -3f),
            satMult = floatArrayOf(1.2f, 0.8f, 1.0f, 1.3f, 0.7f, 1.1f),
            lumShift = floatArrayOf(0.05f, -0.02f, 0.1f, -0.08f, 0f, 0.03f)
        )
        val raw = src.serialize()
        val parsed = com.example.lut.HueBandShifts.deserialize(raw)
        for (i in 0..5) {
            assertEquals(src.hueDeg[i], parsed.hueDeg[i], 0.001f)
            assertEquals(src.satMult[i], parsed.satMult[i], 0.001f)
            assertEquals(src.lumShift[i], parsed.lumShift[i], 0.001f)
        }
    }

    @Test
    fun splitToneOffsetsAreLumaNeutral() {
        for (hue in listOf(0f, 40f, 120f, 210f, 290f)) {
            val rgb = com.example.lut.splitToneToRgbOffsets(hue, 1f)
            val lumaDelta = 0.299f * rgb[0] + 0.587f * rgb[1] + 0.114f * rgb[2]
            assertTrue("Expected luma-neutral split tone at hue=$hue, got $lumaDelta", abs(lumaDelta) < 0.0005f)
        }
    }

    @Test
    fun cubeExporterRoundTripsWithParser() {
        val look = LutCatalog.findById("fuji_classic_chrome")!!
        val adj = com.example.lut.RecipeAdjustments(
            intensity = 0.85f,
            contrast = 0.12f,
            temperature = 0.15f,
            shadowHue = 200f,
            shadowSat = 0.35f,
            highlightHue = 40f,
            highlightSat = 0.25f
        )
        val exported = LutMath.buildExportCubeTable("CC Test", look, adj, exportSize = 8)
        val bytesOut = java.io.ByteArrayOutputStream()
        com.example.lut.CubeLutExporter.writeToStream(exported, bytesOut)
        val parsed = com.example.lut.CubeLutParser.parse(java.io.ByteArrayInputStream(bytesOut.toByteArray()))
        assertEquals("CC Test", parsed.title)
        assertEquals(8, parsed.size)
        assertEquals(exported.table.size, parsed.table.size)
        for (i in exported.table.indices) {
            assertEquals(exported.table[i], parsed.table[i], 0.0001f)
        }
    }
}
