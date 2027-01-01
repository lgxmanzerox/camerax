package com.example.lut

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import kotlin.math.roundToInt

/**
 * Standard Adobe / DaVinci Resolve / Blackmagic .cube 3D LUT parser.
 * Produces a flat RGB float array sized [size * size * size * 3] normalized to 0..1.
 */
data class CubeLutData(
    val title: String,
    val size: Int,
    val table: FloatArray // length = size^3 * 3, indexed [((b * size + g) * size + r) * 3]
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CubeLutData) return false
        return title == other.title && size == other.size && table.contentEquals(other.table)
    }

    override fun hashCode(): Int {
        var r = title.hashCode()
        r = 31 * r + size
        r = 31 * r + table.contentHashCode()
        return r
    }
}

object CubeLutParser {
    fun parse(inputStream: InputStream, fallbackTitle: String = "Custom LUT"): CubeLutData {
        var title = fallbackTitle
        var size = 0
        var domainMin = floatArrayOf(0f, 0f, 0f)
        var domainMax = floatArrayOf(1f, 1f, 1f)
        val rawValues = ArrayList<Float>(33 * 33 * 33 * 3)

        BufferedReader(InputStreamReader(inputStream)).use { reader ->
            var line: String?
            while (reader.readLine().also { line = it } != null) {
                val trimmed = line!!.trim()
                if (trimmed.isEmpty() || trimmed.startsWith("#")) continue

                val upper = trimmed.uppercase()
                when {
                    upper.startsWith("TITLE") -> {
                        title = trimmed.substringAfter(" ").trim().trim('"').ifEmpty { fallbackTitle }
                    }
                    upper.startsWith("LUT_3D_SIZE") -> {
                        size = trimmed.split(Regex("\\s+")).getOrNull(1)?.toIntOrNull() ?: 0
                    }
                    upper.startsWith("DOMAIN_MIN") -> {
                        val parts = trimmed.split(Regex("\\s+"))
                        if (parts.size >= 4) {
                            domainMin = floatArrayOf(
                                parts[1].toFloatOrNull() ?: 0f,
                                parts[2].toFloatOrNull() ?: 0f,
                                parts[3].toFloatOrNull() ?: 0f
                            )
                        }
                    }
                    upper.startsWith("DOMAIN_MAX") -> {
                        val parts = trimmed.split(Regex("\\s+"))
                        if (parts.size >= 4) {
                            domainMax = floatArrayOf(
                                parts[1].toFloatOrNull() ?: 1f,
                                parts[2].toFloatOrNull() ?: 1f,
                                parts[3].toFloatOrNull() ?: 1f
                            )
                        }
                    }
                    upper.startsWith("LUT_1D_SIZE") || upper.startsWith("LUT_3D_INPUT_RANGE") -> {
                        // Ignore optional headers
                    }
                    else -> {
                        val parts = trimmed.split(Regex("\\s+"))
                        if (parts.size >= 3) {
                            val r = parts[0].toFloatOrNull() ?: continue
                            val g = parts[1].toFloatOrNull() ?: continue
                            val b = parts[2].toFloatOrNull() ?: continue
                            rawValues.add(normalize(r, domainMin[0], domainMax[0]))
                            rawValues.add(normalize(g, domainMin[1], domainMax[1]))
                            rawValues.add(normalize(b, domainMin[2], domainMax[2]))
                        }
                    }
                }
            }
        }

        if (size <= 1) {
            // Infer cubic root if header was omitted
            val entries = rawValues.size / 3
            val inferred = Math.cbrt(entries.toDouble()).roundToInt()
            if (inferred >= 2 && inferred * inferred * inferred == entries) {
                size = inferred
            } else {
                throw IllegalArgumentException("ملف .cube غير صالح: لم يتم العثور على LUT_3D_SIZE")
            }
        }

        val expected = size * size * size * 3
        if (rawValues.size < expected) {
            throw IllegalArgumentException("ملف .cube غير مكتمل ($size³)")
        }

        val out = FloatArray(expected) { rawValues[it].coerceIn(0f, 1f) }
        return CubeLutData(title = title, size = size, table = out)
    }

    private fun normalize(v: Float, min: Float, max: Float): Float {
        val span = max - min
        if (span <= 1e-6f) return v.coerceIn(0f, 1f)
        return ((v - min) / span).coerceIn(0f, 1f)
    }
}

/**
 * Standard Adobe / DaVinci Resolve / Blackmagic .cube 3D LUT exporter.
 * Writes RGB floats in the canonical order: R fastest, G middle, B slowest.
 */
object CubeLutExporter {
    fun writeToStream(lut: CubeLutData, outputStream: java.io.OutputStream) {
        val writer = outputStream.bufferedWriter(Charsets.UTF_8)
        val cleanTitle = lut.title.replace("\"", "").replace("\n", " ").trim().ifEmpty { "CineLUT Recipe" }
        writer.appendLine("# Exported by CineLUT Recipe Studio (Rec.709 / sRGB)")
        writer.appendLine("TITLE \"$cleanTitle\"")
        writer.appendLine("LUT_3D_SIZE ${lut.size}")
        writer.appendLine("DOMAIN_MIN 0.0 0.0 0.0")
        writer.appendLine("DOMAIN_MAX 1.0 1.0 1.0")
        val t = lut.table
        val n3 = lut.size * lut.size * lut.size
        val locale = java.util.Locale.US
        for (i in 0 until n3) {
            val base = i * 3
            val r = t[base].coerceIn(0f, 1f)
            val g = t[base + 1].coerceIn(0f, 1f)
            val b = t[base + 2].coerceIn(0f, 1f)
            writer.appendLine("%.6f %.6f %.6f".format(locale, r, g, b))
        }
        writer.flush()
    }
}
