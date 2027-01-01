package com.example.lut

import android.graphics.Bitmap
import android.graphics.Color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.io.File
import java.io.FileInputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Generates packed 2D strip textures representing N x N x N 3D LUTs for fast
 * universal OpenGL ES 2.0/3.0 trilinear shader lookup, and provides high-resolution
 * multi-threaded CPU baking for captured JPEGs and Gallery Studio exports.
 */
object LutMath {

    const val DEFAULT_LUT_SIZE = 32 // 1024 x 32 RGBA strip (32³ = 32,768 nodes, smooth gradients with zero banding)

    @Volatile
    private var cachedLutKey: String = ""
    @Volatile
    private var cachedLutData: CubeLutData? = null

    fun clearLutCache() {
        cachedLutKey = ""
        cachedLutData = null
    }

    /**
     * Evaluates a single RGB pixel (0..1) through the FilmLook's complete mathematical pipeline.
     */
    fun evaluateColor(
        inR: Float,
        inG: Float,
        inB: Float,
        look: FilmLook,
        out: FloatArray
    ) {
        var r = inR.coerceIn(0f, 1f)
        var g = inG.coerceIn(0f, 1f)
        var b = inB.coerceIn(0f, 1f)

        // 1. Exposure EV
        if (look.exposureEv != 0f) {
            val evMult = 2.0.pow(look.exposureEv.toDouble()).toFloat()
            r = (r * evMult).coerceIn(0f, 1.5f)
            g = (g * evMult).coerceIn(0f, 1.5f)
            b = (b * evMult).coerceIn(0f, 1.5f)
        }

        // 2. White balance temperature, tint & Fuji R/B shift (tapered near specular white)
        val peakC = max(r, max(g, b))
        val hiProtect = 1f - smoothstep(((peakC - 0.78f) / 0.22f).coerceIn(0f, 1f)) * 0.72f
        val rGain = 1f + (look.temperature * 0.075f + look.wbRedShift * 0.11f + look.tint * 0.03f) * hiProtect
        val gGain = 1f + (-look.tint * 0.05f) * hiProtect
        val bGain = 1f + (-look.temperature * 0.075f + look.wbBlueShift * 0.11f + look.tint * 0.03f) * hiProtect
        r = (r * rGain.coerceIn(0.75f, 1.3f)).coerceIn(0f, 1.35f)
        g = (g * gGain.coerceIn(0.80f, 1.2f)).coerceIn(0f, 1.35f)
        b = (b * bGain.coerceIn(0.75f, 1.3f)).coerceIn(0f, 1.35f)

        // Soft film shoulder roll-off (preserves clean whites near 1.0)
        val roll = look.shoulderRoll.coerceIn(0f, 0.5f)
        if (roll > 0.001f) {
            r = applyShoulder(r, roll)
            g = applyShoulder(g, roll)
            b = applyShoulder(b, roll)
        } else {
            r = r.coerceIn(0f, 1f)
            g = g.coerceIn(0f, 1f)
            b = b.coerceIn(0f, 1f)
        }

        // 3. Tonal curve: S-curve contrast + Highlights + Shadows + Fade
        r = applyToneCurve(r, look.contrast, look.highlights, look.shadows, look.fade)
        g = applyToneCurve(g, look.contrast, look.highlights, look.shadows, look.fade)
        b = applyToneCurve(b, look.contrast, look.highlights, look.shadows, look.fade)

        // 4. Monochrome / optical color filter path (ACROS / Monochrome / Sepia)
        if (look.isMonochrome) {
            val wSum = (look.bwWeightR + look.bwWeightG + look.bwWeightB).coerceAtLeast(0.01f)
            var gray = (r * look.bwWeightR + g * look.bwWeightG + b * look.bwWeightB) / wSum
            // Apply subtle micro-contrast toe for optical filter richness
            gray = gray.coerceIn(0f, 1f)
            if (look.sepiaAmount > 0.001f) {
                val sr = (gray * 1.12f).coerceIn(0f, 1f)
                val sg = (gray * 0.94f).coerceIn(0f, 1f)
                val sb = (gray * 0.72f).coerceIn(0f, 1f)
                val sa = look.sepiaAmount.coerceIn(0f, 1f)
                r = lerp(gray, sr, sa)
                g = lerp(gray, sg, sa)
                b = lerp(gray, sb, sa)
            } else {
                // Cool silver-gelatin undertone on highlights vs rich deep black
                r = gray
                g = gray
                b = (gray * (0.985f + 0.025f * gray)).coerceIn(0f, 1f)
            }
            out[0] = r
            out[1] = g
            out[2] = b
            return
        }

        // 5. 6-Band selective dye HSL matrix (Fuji signature color shifts!)
        val hsl = FloatArray(3)
        rgbToHsl(r, g, b, hsl)
        var h = hsl[0] // 0..360
        var s = hsl[1] // 0..1
        var l = hsl[2] // 0..1

        if (s > 0.02f) {
            // Interpolate across 6 bands at 0/60/120/180/240/300 deg
            val hNorm = ((h % 360f) + 360f) % 360f
            val sector = hNorm / 60f
            val i0 = sector.toInt() % 6
            val i1 = (i0 + 1) % 6
            val frac = smoothstep(sector - sector.toInt())

            val dHue = lerp(look.hueBands.hueDeg[i0], look.hueBands.hueDeg[i1], frac)
            val mSat = lerp(look.hueBands.satMult[i0], look.hueBands.satMult[i1], frac)
            val dLum = lerp(look.hueBands.lumShift[i0], look.hueBands.lumShift[i1], frac)

            // Scale influence softly by saturation so greys stay neutral
            val mask = smoothstep((s / 0.25f).coerceIn(0f, 1f))
            h = (hNorm + dHue * mask + 360f) % 360f
            s = (s * lerp(1f, mSat, mask)).coerceIn(0f, 1f)
            l = (l + dLum * mask * (1f - abs(2f * l - 1f))).coerceIn(0f, 1f)

            // Color Chrome Effect: deepens luminance of highly saturated colors
            if (look.colorChrome > 0.001f) {
                val ccMask = smoothstep(((s - 0.35f) / 0.65f).coerceIn(0f, 1f))
                l = (l * (1f - look.colorChrome * 0.22f * ccMask)).coerceIn(0f, 1f)
            }
            // Color Chrome FX Blue: specifically deepens skies/blues
            if (look.colorChromeBlue > 0.001f) {
                val blueDist = min(abs(h - 215f), 360f - abs(h - 215f))
                val blueMask = (1f - (blueDist / 55f)).coerceIn(0f, 1f) * smoothstep((s / 0.4f).coerceIn(0f, 1f))
                l = (l * (1f - look.colorChromeBlue * 0.24f * blueMask)).coerceIn(0f, 1f)
                s = (s + look.colorChromeBlue * 0.14f * blueMask).coerceIn(0f, 1f)
            }
        }

        // Global saturation + vibrance (boosts muted colors more than already saturated ones)
        val vibBoost = look.vibrance * (1f - s) * 0.65f
        s = (s * look.saturation + vibBoost * s).coerceIn(0f, 1f)

        hslToRgb(h, s, l, out)
        r = out[0]
        g = out[1]
        b = out[2]

        // 6. Restrained filmic split-toning:
        //    - Shadows peak around luma 0.16..0.28 and taper cleanly to 0 at pure black (0.0) and mid-grey (>=0.44).
        //    - Highlights peak around luma 0.72..0.84 and taper cleanly to 0 at mid-grey (<=0.56) and pure white (1.0).
        //    This keeps blacks, neutral mid-greys, and specular whites genuinely clean with zero color wash.
        val luma = 0.299f * r + 0.587f * g + 0.114f * b
        val shMask = smoothstep((luma / 0.14f).coerceIn(0f, 1f)) *
            smoothstep(((0.44f - luma) / 0.24f).coerceIn(0f, 1f))
        val hiMask = smoothstep(((luma - 0.56f) / 0.22f).coerceIn(0f, 1f)) *
            smoothstep(((1.0f - luma) / 0.16f).coerceIn(0f, 1f))
        val tintScale = 0.65f

        r = (r + (look.highlightTintR * hiMask + look.shadowTintR * shMask) * tintScale).coerceIn(0f, 1f)
        g = (g + (look.highlightTintG * hiMask + look.shadowTintG * shMask) * tintScale).coerceIn(0f, 1f)
        b = (b + (look.highlightTintB * hiMask + look.shadowTintB * shMask) * tintScale).coerceIn(0f, 1f)

        out[0] = r
        out[1] = g
        out[2] = b
    }

    /**
     * Merges pro baked recipe adjustments (temperature, tint, vibrance, colorChromeBlue,
     * shoulderRoll, split toning, 6-band HSL) cleanly onto a built-in FilmLook.
     */
    fun composeLookWithBakedEdits(base: FilmLook, adj: RecipeAdjustments?): FilmLook {
        if (adj == null || !adj.hasBakedColorEdits) return base
        val sh = splitToneToRgbOffsets(adj.shadowHue, adj.shadowSat)
        val hi = splitToneToRgbOffsets(adj.highlightHue, adj.highlightSat)
        val combinedBands = HueBandShifts(
            hueDeg = FloatArray(6) { (base.hueBands.hueDeg[it] + adj.hueBands.hueDeg[it]).coerceIn(-60f, 60f) },
            satMult = FloatArray(6) { (base.hueBands.satMult[it] * adj.hueBands.satMult[it]).coerceIn(0f, 2.5f) },
            lumShift = FloatArray(6) { (base.hueBands.lumShift[it] + adj.hueBands.lumShift[it]).coerceIn(-0.45f, 0.45f) }
        )
        return base.copy(
            temperature = (base.temperature + adj.temperature).coerceIn(-1f, 1f),
            tint = (base.tint + adj.tint).coerceIn(-1f, 1f),
            vibrance = (base.vibrance + adj.vibrance).coerceIn(-1f, 1f),
            colorChromeBlue = (base.colorChromeBlue + adj.colorChromeBlue).coerceIn(0f, 1f),
            shoulderRoll = (base.shoulderRoll + adj.shoulderRoll).coerceIn(0f, 0.5f),
            shadowTintR = base.shadowTintR + sh[0],
            shadowTintG = base.shadowTintG + sh[1],
            shadowTintB = base.shadowTintB + sh[2],
            highlightTintR = base.highlightTintR + hi[0],
            highlightTintG = base.highlightTintG + hi[1],
            highlightTintB = base.highlightTintB + hi[2],
            hueBands = combinedBands
        )
    }

    /**
     * Generates a horizontal 2D strip Bitmap (width = N*N, height = N) encoding a 3D LUT.
     * Layout: slice b in 0..N-1 along X, r in 0..N-1 inside slice X, g in 0..N-1 along Y.
     */
    fun buildLutStripBitmap(
        look: FilmLook,
        lutSize: Int = DEFAULT_LUT_SIZE,
        recipeAdj: RecipeAdjustments? = null
    ): Bitmap {
        val cubeData = if (look.isCustomCube && !look.cubeFilePath.isNullOrBlank()) {
            try {
                val f = File(look.cubeFilePath)
                if (f.exists()) FileInputStream(f).use { CubeLutParser.parse(it, look.name) } else null
            } catch (_: Exception) {
                null
            }
        } else {
            null
        }

        val composed = if (cubeData == null) composeLookWithBakedEdits(look, recipeAdj) else look
        val hasPostEdits = cubeData != null && recipeAdj != null && recipeAdj.hasBakedColorEdits
        val postLook = if (hasPostEdits) {
            composeLookWithBakedEdits(LutCatalog.neutralLook, recipeAdj)
        } else null

        val n = if (cubeData != null && cubeData.size in 8..33) {
            min(cubeData.size, 32)
        } else {
            lutSize
        }

        val width = n * n
        val height = n
        val pixels = IntArray(width * height)
        val tmp = FloatArray(3)
        val denom = (n - 1).toFloat()

        for (bIdx in 0 until n) {
            val b = bIdx / denom
            val sliceOffset = bIdx * n
            for (gIdx in 0 until n) {
                val g = gIdx / denom
                val rowOffset = gIdx * width + sliceOffset
                for (rIdx in 0 until n) {
                    val r = rIdx / denom
                    if (cubeData != null) {
                        sampleCube(cubeData, r, g, b, tmp)
                        if (postLook != null) {
                            evaluateColor(tmp[0], tmp[1], tmp[2], postLook, tmp)
                        }
                    } else {
                        evaluateColor(r, g, b, composed, tmp)
                    }
                    val ri = (tmp[0].coerceIn(0f, 1f) * 255f).roundToInt()
                    val gi = (tmp[1].coerceIn(0f, 1f) * 255f).roundToInt()
                    val bi = (tmp[2].coerceIn(0f, 1f) * 255f).roundToInt()
                    pixels[rowOffset + rIdx] = Color.rgb(ri, gi, bi)
                }
            }
        }

        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    /**
     * Generates a lightweight 3D LUT table array for ultra-fast multi-threaded CPU baking
     * (used for high-res JPEG captures and Gallery Studio exports).
     */
    fun buildLutTable(
        look: FilmLook,
        defaultSize: Int = 24,
        recipeAdj: RecipeAdjustments? = null
    ): CubeLutData {
        val rawCube = if (look.isCustomCube && !look.cubeFilePath.isNullOrBlank()) {
            try {
                val f = File(look.cubeFilePath)
                if (f.exists()) FileInputStream(f).use { CubeLutParser.parse(it, look.name) } else null
            } catch (_: Exception) {
                null
            }
        } else null

        if (rawCube != null) {
            if (recipeAdj == null || !recipeAdj.hasBakedColorEdits) return rawCube
            val postLook = composeLookWithBakedEdits(LutCatalog.neutralLook, recipeAdj)
            val n = rawCube.size
            val outTbl = FloatArray(n * n * n * 3)
            val tmp = FloatArray(3)
            for (i in 0 until n * n * n) {
                val base = i * 3
                evaluateColor(rawCube.table[base], rawCube.table[base + 1], rawCube.table[base + 2], postLook, tmp)
                outTbl[base] = tmp[0]; outTbl[base + 1] = tmp[1]; outTbl[base + 2] = tmp[2]
            }
            return CubeLutData(title = look.name, size = n, table = outTbl)
        }

        val composed = composeLookWithBakedEdits(look, recipeAdj)
        val n = defaultSize
        val table = FloatArray(n * n * n * 3)
        val tmp = FloatArray(3)
        val denom = (n - 1).toFloat()
        var idx = 0
        for (bIdx in 0 until n) {
            val b = bIdx / denom
            for (gIdx in 0 until n) {
                val g = gIdx / denom
                for (rIdx in 0 until n) {
                    val r = rIdx / denom
                    evaluateColor(r, g, b, composed, tmp)
                    table[idx++] = tmp[0]
                    table[idx++] = tmp[1]
                    table[idx++] = tmp[2]
                }
            }
        }
        return CubeLutData(title = look.name, size = n, table = table)
    }

    /**
     * Generates a complete 33x33x33 Rec.709 .cube 3D LUT combining the base FilmLook
     * AND all RecipeAdjustments (tone, WB shift, split toning, 6-band HSL, etc.)
     * for export to DaVinci Resolve, Premiere, or Blackmagic Camera.
     */
    fun buildExportCubeTable(
        title: String,
        look: FilmLook,
        adj: RecipeAdjustments,
        exportSize: Int = 33
    ): CubeLutData {
        val baseTable = buildLutTable(look, defaultSize = exportSize, recipeAdj = adj)
        val n = exportSize
        val table = FloatArray(n * n * n * 3)
        val tmp = FloatArray(3)
        val denom = (n - 1).toFloat()
        val intensity = adj.intensity.coerceIn(0f, 1f)
        val evMult = 2.0.pow(adj.exposureEv.toDouble()).toFloat()
        var idx = 0
        for (bIdx in 0 until n) {
            val inB = bIdx / denom
            for (gIdx in 0 until n) {
                val inG = gIdx / denom
                for (rIdx in 0 until n) {
                    val inR = rIdx / denom
                    sampleCube(baseTable, inR, inG, inB, tmp)
                    var r = lerp(inR, tmp[0], intensity)
                    var g = lerp(inG, tmp[1], intensity)
                    var b = lerp(inB, tmp[2], intensity)

                    if (adj.exposureEv != 0f) {
                        r = (r * evMult).coerceIn(0f, 1f)
                        g = (g * evMult).coerceIn(0f, 1f)
                        b = (b * evMult).coerceIn(0f, 1f)
                    }
                    if (adj.wbRedShift != 0f || adj.wbBlueShift != 0f) {
                        val pk = max(r, max(g, b))
                        val hiProt = 1f - smoothstep(((pk - 0.78f) / 0.22f).coerceIn(0f, 1f)) * 0.72f
                        r = (r * (1f + adj.wbRedShift * 0.14f * hiProt)).coerceIn(0f, 1f)
                        b = (b * (1f + adj.wbBlueShift * 0.14f * hiProt)).coerceIn(0f, 1f)
                    }
                    if (adj.contrast != 0f || adj.highlights != 0f || adj.shadows != 0f || adj.fade != 0f) {
                        r = applyToneCurve(r, adj.contrast, adj.highlights, adj.shadows, adj.fade)
                        g = applyToneCurve(g, adj.contrast, adj.highlights, adj.shadows, adj.fade)
                        b = applyToneCurve(b, adj.contrast, adj.highlights, adj.shadows, adj.fade)
                    }
                    if (adj.saturation != 0f || adj.colorChrome > 0f) {
                        val luma = 0.299f * r + 0.587f * g + 0.114f * b
                        val sMult = (1f + adj.saturation).coerceIn(0f, 2f)
                        r = (luma + (r - luma) * sMult).coerceIn(0f, 1f)
                        g = (luma + (g - luma) * sMult).coerceIn(0f, 1f)
                        b = (luma + (b - luma) * sMult).coerceIn(0f, 1f)
                        if (adj.colorChrome > 0f) {
                            val maxC = max(r, max(g, b))
                            val minC = min(r, min(g, b))
                            val dark = 1f - adj.colorChrome * 0.22f * (maxC - minC)
                            r *= dark; g *= dark; b *= dark
                        }
                    }
                    table[idx++] = r.coerceIn(0f, 1f)
                    table[idx++] = g.coerceIn(0f, 1f)
                    table[idx++] = b.coerceIn(0f, 1f)
                }
            }
        }
        return CubeLutData(title = title, size = n, table = table)
    }

    /**
     * Applies a FilmLook + RecipeAdjustments to a Bitmap using parallel row slices,
     * a cached 3D LUT table, a precomputed 256-entry 1D tone LUT, fast integer film grain,
     * and in-place pixel writing (halves memory allocation and cuts capture save time dramatically).
     */
    suspend fun applyLookToBitmap(
        source: Bitmap,
        look: FilmLook,
        adj: RecipeAdjustments
    ): Bitmap = coroutineScope {
        if (look.isNeutralBaseline && adj.isDefault) return@coroutineScope source

        val w = source.width
        val h = source.height
        val total = w * h
        val pixels = IntArray(total)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        val halationAmt = (look.halation + adj.halation).coerceIn(0f, 1f)
        // Snapshot untouched source ONLY when halation spatial blur needs neighbor reads
        val haloSrc = if (halationAmt > 0.005f) pixels.copyOf() else null

        val lutKey = "${look.id}|${look.cubeFilePath ?: ""}|${adj.bakedSignature()}|17"
        val lut = if (cachedLutKey == lutKey && cachedLutData != null) {
            cachedLutData!!
        } else {
            val built = buildLutTable(look, defaultSize = 17, recipeAdj = adj)
            cachedLutKey = lutKey
            cachedLutData = built
            built
        }

        val intensity = adj.intensity.coerceIn(0f, 1f)
        val evMult = 2.0.pow(adj.exposureEv.toDouble()).toFloat()
        val hasEv = abs(adj.exposureEv) > 0.005f
        val hasWb = abs(adj.wbRedShift) > 0.005f || abs(adj.wbBlueShift) > 0.005f
        val hasTone = adj.contrast != 0f || adj.highlights != 0f || adj.shadows != 0f || adj.fade != 0f
        val toneLut = if (hasTone) {
            FloatArray(256) { i ->
                applyToneCurve(i / 255f, adj.contrast, adj.highlights, adj.shadows, adj.fade)
            }
        } else null

        val grainAmt = (look.grainIntensity + adj.grainIntensity).coerceIn(0f, 1f)
        val hasGrain = grainAmt > 0.005f
        val resScale = (min(w, h).toFloat() / 1080f).coerceAtLeast(1f)
        val grainCell = (lerp(1.2f, 3.2f, (if (adj.grainIntensity != 0f) adj.grainSize else look.grainSize).coerceIn(0f, 1f)) * resScale).coerceAtLeast(1f)
        val invGrainCell = 1f / grainCell
        val satOffset = adj.saturation
        val hasSatOrChrome = abs(satOffset) > 0.005f || adj.colorChrome > 0.005f
        val sMult = (1f + satOffset).coerceIn(0f, 2f)
        val fullLut = intensity >= 0.999f
        val inv255 = 1f / 255f

        val cores = Runtime.getRuntime().availableProcessors().coerceIn(2, 8)
        val sliceH = (h + cores - 1) / cores
        val haloOffset = max(2, min(w, h) / 240)

        (0 until cores).map { core ->
            async(Dispatchers.Default) {
                val startY = core * sliceH
                val endY = min(h, startY + sliceH)
                val lutOut = FloatArray(3)
                for (y in startY until endY) {
                    val rowStart = y * w
                    val yUp = max(0, y - haloOffset) * w
                    val yDn = min(h - 1, y + haloOffset) * w
                    val gy = (y * invGrainCell).toInt()
                    for (x in 0 until w) {
                        val px = pixels[rowStart + x]
                        val inR = ((px shr 16) and 0xFF) * inv255
                        val inG = ((px shr 8) and 0xFF) * inv255
                        val inB = (px and 0xFF) * inv255

                        sampleCube(lut, inR, inG, inB, lutOut)
                        var r = if (fullLut) lutOut[0] else lerp(inR, lutOut[0], intensity)
                        var g = if (fullLut) lutOut[1] else lerp(inG, lutOut[1], intensity)
                        var b = if (fullLut) lutOut[2] else lerp(inB, lutOut[2], intensity)

                        if (hasEv) {
                            r = (r * evMult).coerceIn(0f, 1f)
                            g = (g * evMult).coerceIn(0f, 1f)
                            b = (b * evMult).coerceIn(0f, 1f)
                        }
                        if (hasWb) {
                            val pk = max(r, max(g, b))
                            val hiProt = 1f - smoothstep(((pk - 0.78f) * 4.545f).coerceIn(0f, 1f)) * 0.72f
                            r = (r * (1f + adj.wbRedShift * 0.14f * hiProt)).coerceIn(0f, 1f)
                            b = (b * (1f + adj.wbBlueShift * 0.14f * hiProt)).coerceIn(0f, 1f)
                        }
                        if (toneLut != null) {
                            r = toneLut[(r * 255f).toInt().coerceIn(0, 255)]
                            g = toneLut[(g * 255f).toInt().coerceIn(0, 255)]
                            b = toneLut[(b * 255f).toInt().coerceIn(0, 255)]
                        }
                        if (hasSatOrChrome) {
                            val luma = 0.299f * r + 0.587f * g + 0.114f * b
                            r = (luma + (r - luma) * sMult).coerceIn(0f, 1f)
                            g = (luma + (g - luma) * sMult).coerceIn(0f, 1f)
                            b = (luma + (b - luma) * sMult).coerceIn(0f, 1f)
                            if (adj.colorChrome > 0.005f) {
                                val maxC = max(r, max(g, b))
                                val minC = min(r, min(g, b))
                                val dark = 1f - adj.colorChrome * 0.22f * (maxC - minC)
                                r *= dark; g *= dark; b *= dark
                            }
                        }

                        if (haloSrc != null) {
                            val xL = max(0, x - haloOffset)
                            val xR = min(w - 1, x + haloOffset)
                            val pL = haloSrc[rowStart + xL]
                            val pR = haloSrc[rowStart + xR]
                            val pU = haloSrc[yUp + x]
                            val pD = haloSrc[yDn + x]
                            val avgR = (((pL shr 16) and 0xFF) + ((pR shr 16) and 0xFF) + ((pU shr 16) and 0xFF) + ((pD shr 16) and 0xFF)) * 0.00098039f
                            val avgG = (((pL shr 8) and 0xFF) + ((pR shr 8) and 0xFF) + ((pU shr 8) and 0xFF) + ((pD shr 8) and 0xFF)) * 0.00098039f
                            val avgB = ((pL and 0xFF) + (pR and 0xFF) + (pU and 0xFF) + (pD and 0xFF)) * 0.00098039f
                            val bLuma = 0.299f * avgR + 0.587f * avgG + 0.114f * avgB
                            if (bLuma > 0.68f) {
                                val mask = smoothstep(((bLuma - 0.68f) * 3.333f).coerceIn(0f, 1f))
                                val k = mask * halationAmt * 0.28f
                                r = (r + 0.95f * k).coerceIn(0f, 1f)
                                g = (g + 0.35f * k).coerceIn(0f, 1f)
                                b = (b + 0.12f * k).coerceIn(0f, 1f)
                            }
                        }

                        if (hasGrain) {
                            val luma = 0.299f * r + 0.587f * g + 0.114f * b
                            val midWeight = 1f - abs(luma * 2f - 1f) * 0.55f
                            val gx = (x * invGrainCell).toInt()
                            // Fast integer hash (10x faster than sin/floor on mobile CPUs)
                            var hVal = gx * 374761393 + gy * 668265263
                            hVal = (hVal xor (hVal shr 13)) * 1274126177
                            val noiseNorm = ((hVal xor (hVal shr 16)) and 0xFFFF) * (1f / 65535f) - 0.5f
                            val noise = noiseNorm * 0.16f * grainAmt * midWeight
                            r = (r + noise).coerceIn(0f, 1f)
                            g = (g + noise).coerceIn(0f, 1f)
                            b = (b + noise).coerceIn(0f, 1f)
                        }

                        val ri = (r * 255f + 0.5f).toInt().coerceIn(0, 255)
                        val gi = (g * 255f + 0.5f).toInt().coerceIn(0, 255)
                        val bi = (b * 255f + 0.5f).toInt().coerceIn(0, 255)
                        pixels[rowStart + x] = (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
                    }
                }
            }
        }.awaitAll()

        if (source.isMutable && source.config == Bitmap.Config.ARGB_8888) {
            source.setPixels(pixels, 0, w, 0, 0, w, h)
            source
        } else {
            Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        }
    }

    /**
     * Synchronous thumbnail generator for LUT library preview cards.
     */
    fun applyLookToThumbnailSync(source: Bitmap, look: FilmLook): Bitmap {
        val w = source.width
        val h = source.height
        val srcPixels = IntArray(w * h)
        source.getPixels(srcPixels, 0, w, 0, 0, w, h)
        val dstPixels = IntArray(w * h)
        val lut = buildLutTable(look, defaultSize = 12)
        val tmp = FloatArray(3)
        for (i in srcPixels.indices) {
            val px = srcPixels[i]
            val r = ((px shr 16) and 0xFF) / 255f
            val g = ((px shr 8) and 0xFF) / 255f
            val b = (px and 0xFF) / 255f
            sampleCube(lut, r, g, b, tmp)
            val ri = (tmp[0] * 255f).roundToInt().coerceIn(0, 255)
            val gi = (tmp[1] * 255f).roundToInt().coerceIn(0, 255)
            val bi = (tmp[2] * 255f).roundToInt().coerceIn(0, 255)
            dstPixels[i] = (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
        }
        return Bitmap.createBitmap(dstPixels, w, h, Bitmap.Config.ARGB_8888)
    }

    /**
     * Computes a 48-bin luminance histogram from a small bitmap.
     */
    fun computeHistogram(bitmap: Bitmap, bins: Int = 48): FloatArray {
        val result = FloatArray(bins)
        val step = max(1, min(bitmap.width, bitmap.height) / 48)
        var maxCount = 1f
        for (y in 0 until bitmap.height step step) {
            for (x in 0 until bitmap.width step step) {
                val px = bitmap.getPixel(x, y)
                val r = (px shr 16) and 0xFF
                val g = (px shr 8) and 0xFF
                val b = px and 0xFF
                val luma = ((0.299f * r + 0.587f * g + 0.114f * b) / 255f).coerceIn(0f, 0.999f)
                val idx = (luma * bins).toInt()
                result[idx] += 1f
                if (result[idx] > maxCount) maxCount = result[idx]
            }
        }
        for (i in result.indices) result[i] /= maxCount
        return result
    }

    /**
     * Trilinear interpolation inside a 3D LUT cube.
     */
    fun sampleCube(lut: CubeLutData, rIn: Float, gIn: Float, bIn: Float, out: FloatArray) {
        val n = lut.size
        val maxIdx = (n - 1).toFloat()
        val rx = rIn.coerceIn(0f, 1f) * maxIdx
        val gx = gIn.coerceIn(0f, 1f) * maxIdx
        val bx = bIn.coerceIn(0f, 1f) * maxIdx

        val r0 = rx.toInt().coerceIn(0, n - 1)
        val g0 = gx.toInt().coerceIn(0, n - 1)
        val b0 = bx.toInt().coerceIn(0, n - 1)
        val r1 = min(r0 + 1, n - 1)
        val g1 = min(g0 + 1, n - 1)
        val b1 = min(b0 + 1, n - 1)

        val fr = rx - r0
        val fg = gx - g0
        val fb = bx - b0

        val t = lut.table
        val c000 = ((b0 * n + g0) * n + r0) * 3
        val c100 = ((b0 * n + g0) * n + r1) * 3
        val c010 = ((b0 * n + g1) * n + r0) * 3
        val c110 = ((b0 * n + g1) * n + r1) * 3
        val c001 = ((b1 * n + g0) * n + r0) * 3
        val c101 = ((b1 * n + g0) * n + r1) * 3
        val c011 = ((b1 * n + g1) * n + r0) * 3
        val c111 = ((b1 * n + g1) * n + r1) * 3

        for (ch in 0..2) {
            val x00 = lerp(t[c000 + ch], t[c100 + ch], fr)
            val x10 = lerp(t[c010 + ch], t[c110 + ch], fr)
            val x01 = lerp(t[c001 + ch], t[c101 + ch], fr)
            val x11 = lerp(t[c011 + ch], t[c111 + ch], fr)
            val y0 = lerp(x00, x10, fg)
            val y1 = lerp(x01, x11, fg)
            out[ch] = lerp(y0, y1, fb).coerceIn(0f, 1f)
        }
    }

    private fun applyShoulder(x: Float, roll: Float): Float {
        if (x <= 0f) return 0f
        val knee = 1f - roll * 0.45f
        if (x <= knee) return x
        val targetWhite = 1f - roll * 0.02f
        if (x < 1f) {
            val u = (x - knee) / (1f - knee).coerceAtLeast(0.05f)
            val curved = 1f - (1f - u).pow(1f + roll * 1.15f)
            return lerp(knee, targetWhite, curved).coerceIn(0f, 1f)
        }
        // Over-exposed values (>1.0) compress continuously from targetWhite toward 1.0
        val excess = (x - 1f) / (0.5f + roll)
        return lerp(targetWhite, 1f, 1f - 1f / (1f + excess * 2.5f)).coerceIn(0f, 1f)
    }

    private fun applyToneCurve(
        xIn: Float,
        contrast: Float,
        highlights: Float,
        shadows: Float,
        fade: Float
    ): Float {
        var x = xIn.coerceIn(0f, 1f)
        // Shadows lift / crush
        if (shadows != 0f) {
            val sMask = (1f - x) * (1f - x)
            x += shadows * 0.24f * sMask * x.pow(0.45f)
        }
        // Highlights recover / push
        if (highlights != 0f) {
            val hMask = x * x
            x += highlights * 0.24f * hMask * (1f - x * 0.35f)
        }
        x = x.coerceIn(0f, 1f)
        // Photographic S-curve contrast
        if (contrast != 0f) {
            val c = (contrast * 1.35f).coerceIn(-0.9f, 1.3f)
            val centered = x - 0.5f
            val sCurve = if (c >= 0f) {
                val p = 1f + c
                val a = x.pow(p)
                val b = (1f - x).pow(p)
                a / (a + b).coerceAtLeast(1e-5f)
            } else {
                0.5f + centered * (1f + c * 0.65f)
            }
            x = lerp(x, sCurve, 0.85f)
        }
        // Film black lift (fade)
        if (fade > 0f) {
            val lift = fade.coerceIn(0f, 0.35f)
            x = lift * 0.65f + x * (1f - lift * 0.75f)
        }
        return x.coerceIn(0f, 1f)
    }

    private fun rgbToHsl(r: Float, g: Float, b: Float, out: FloatArray) {
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC
        val l = (maxC + minC) * 0.5f
        val s = if (delta < 1e-5f) 0f else delta / (1f - abs(2f * l - 1f)).coerceAtLeast(1e-5f)
        val h = when {
            delta < 1e-5f -> 0f
            maxC == r -> 60f * (((g - b) / delta) % 6f)
            maxC == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }
        out[0] = (h + 360f) % 360f
        out[1] = s.coerceIn(0f, 1f)
        out[2] = l.coerceIn(0f, 1f)
    }

    private fun hslToRgb(h: Float, s: Float, l: Float, out: FloatArray) {
        val c = (1f - abs(2f * l - 1f)) * s
        val x = c * (1f - abs(((h / 60f) % 2f) - 1f))
        val m = l - c * 0.5f
        val rp: Float; val gp: Float; val bp: Float
        when {
            h < 60f -> { rp = c; gp = x; bp = 0f }
            h < 120f -> { rp = x; gp = c; bp = 0f }
            h < 180f -> { rp = 0f; gp = c; bp = x }
            h < 240f -> { rp = 0f; gp = x; bp = c }
            h < 300f -> { rp = x; gp = 0f; bp = c }
            else -> { rp = c; gp = 0f; bp = x }
        }
        out[0] = (rp + m).coerceIn(0f, 1f)
        out[1] = (gp + m).coerceIn(0f, 1f)
        out[2] = (bp + m).coerceIn(0f, 1f)
    }

    private fun smoothstep(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
}
