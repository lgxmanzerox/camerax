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

        // 2. White balance temperature, tint & Fuji R/B shift
        val rGain = (1f + look.temperature * 0.14f + look.wbRedShift * 0.16f + look.tint * 0.05f).coerceIn(0.6f, 1.5f)
        val gGain = (1f - look.tint * 0.10f).coerceIn(0.7f, 1.3f)
        val bGain = (1f - look.temperature * 0.14f + look.wbBlueShift * 0.16f + look.tint * 0.05f).coerceIn(0.6f, 1.5f)
        r = (r * rGain).coerceIn(0f, 1.3f)
        g = (g * gGain).coerceIn(0f, 1.3f)
        b = (b * bGain).coerceIn(0f, 1.3f)

        // Soft film shoulder roll-off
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

        // 6. Split Toning (highlight & shadow dye casts)
        val luma = 0.299f * r + 0.587f * g + 0.114f * b
        val hiMask = smoothstep(((luma - 0.35f) / 0.65f).coerceIn(0f, 1f))
        val shMask = smoothstep(((0.65f - luma) / 0.65f).coerceIn(0f, 1f))

        r = (r + look.highlightTintR * hiMask + look.shadowTintR * shMask).coerceIn(0f, 1f)
        g = (g + look.highlightTintG * hiMask + look.shadowTintG * shMask).coerceIn(0f, 1f)
        b = (b + look.highlightTintB * hiMask + look.shadowTintB * shMask).coerceIn(0f, 1f)

        out[0] = r
        out[1] = g
        out[2] = b
    }

    /**
     * Generates a horizontal 2D strip Bitmap (width = N*N, height = N) encoding a 3D LUT.
     * Layout: slice b in 0..N-1 along X, r in 0..N-1 inside slice X, g in 0..N-1 along Y.
     */
    fun buildLutStripBitmap(
        look: FilmLook,
        lutSize: Int = DEFAULT_LUT_SIZE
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
                    } else {
                        evaluateColor(r, g, b, look, tmp)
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
    fun buildLutTable(look: FilmLook, defaultSize: Int = 24): CubeLutData {
        if (look.isCustomCube && !look.cubeFilePath.isNullOrBlank()) {
            try {
                val f = File(look.cubeFilePath)
                if (f.exists()) {
                    return FileInputStream(f).use { CubeLutParser.parse(it, look.name) }
                }
            } catch (_: Exception) {
                // Fall back to neutral identity
            }
        }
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
                    evaluateColor(r, g, b, look, tmp)
                    table[idx++] = tmp[0]
                    table[idx++] = tmp[1]
                    table[idx++] = tmp[2]
                }
            }
        }
        return CubeLutData(title = look.name, size = n, table = table)
    }

    /**
     * Applies a FilmLook + RecipeAdjustments to a Bitmap using parallel row slices.
     */
    suspend fun applyLookToBitmap(
        source: Bitmap,
        look: FilmLook,
        adj: RecipeAdjustments
    ): Bitmap = coroutineScope {
        val w = source.width
        val h = source.height
        val srcPixels = IntArray(w * h)
        source.getPixels(srcPixels, 0, w, 0, 0, w, h)
        val dstPixels = IntArray(w * h)

        val lut = buildLutTable(look, defaultSize = 20)
        val intensity = adj.intensity.coerceIn(0f, 1f)
        val evMult = 2.0.pow(adj.exposureEv.toDouble()).toFloat()
        val rShift = (1f + adj.wbRedShift * 0.16f).coerceIn(0.65f, 1.45f)
        val bShift = (1f + adj.wbBlueShift * 0.16f).coerceIn(0.65f, 1.45f)
        val grainAmt = (look.grainIntensity + adj.grainIntensity).coerceIn(0f, 1f)
        val resScale = (min(w, h).toFloat() / 1080f).coerceAtLeast(1f)
        val grainCell = lerp(1.2f, 3.2f, (if (adj.grainIntensity != 0f) adj.grainSize else look.grainSize).coerceIn(0f, 1f)) * resScale
        val halationAmt = (look.halation + adj.halation).coerceIn(0f, 1f)
        val satOffset = adj.saturation

        val cores = Runtime.getRuntime().availableProcessors().coerceIn(2, 6)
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
                    for (x in 0 until w) {
                        val px = srcPixels[rowStart + x]
                        val inR = ((px shr 16) and 0xFF) / 255f
                        val inG = ((px shr 8) and 0xFF) / 255f
                        val inB = (px and 0xFF) / 255f

                        sampleCube(lut, inR, inG, inB, lutOut)
                        var r = lerp(inR, lutOut[0], intensity)
                        var g = lerp(inG, lutOut[1], intensity)
                        var b = lerp(inB, lutOut[2], intensity)

                        // Apply live recipe adjustments
                        if (adj.exposureEv != 0f) {
                            r = (r * evMult).coerceIn(0f, 1f)
                            g = (g * evMult).coerceIn(0f, 1f)
                            b = (b * evMult).coerceIn(0f, 1f)
                        }
                        if (adj.wbRedShift != 0f || adj.wbBlueShift != 0f) {
                            r = (r * rShift).coerceIn(0f, 1f)
                            b = (b * bShift).coerceIn(0f, 1f)
                        }
                        if (adj.contrast != 0f || adj.highlights != 0f || adj.shadows != 0f || adj.fade != 0f) {
                            r = applyToneCurve(r, adj.contrast, adj.highlights, adj.shadows, adj.fade)
                            g = applyToneCurve(g, adj.contrast, adj.highlights, adj.shadows, adj.fade)
                            b = applyToneCurve(b, adj.contrast, adj.highlights, adj.shadows, adj.fade)
                        }
                        if (satOffset != 0f || adj.colorChrome > 0f) {
                            val luma = 0.299f * r + 0.587f * g + 0.114f * b
                            val sMult = (1f + satOffset).coerceIn(0f, 2f)
                            r = (luma + (r - luma) * sMult).coerceIn(0f, 1f)
                            g = (luma + (g - luma) * sMult).coerceIn(0f, 1f)
                            b = (luma + (b - luma) * sMult).coerceIn(0f, 1f)
                            if (adj.colorChrome > 0f) {
                                val maxC = max(r, max(g, b))
                                val minC = min(r, min(g, b))
                                val satEst = (maxC - minC)
                                val dark = 1f - adj.colorChrome * 0.22f * satEst
                                r *= dark; g *= dark; b *= dark
                            }
                        }

                        // Matching warm film Halation highlight glow (same threshold & tint as GL shader)
                        if (halationAmt > 0.005f) {
                            val xL = max(0, x - haloOffset)
                            val xR = min(w - 1, x + haloOffset)
                            val pL = srcPixels[rowStart + xL]
                            val pR = srcPixels[rowStart + xR]
                            val pU = srcPixels[yUp + x]
                            val pD = srcPixels[yDn + x]
                            val avgR = (((pL shr 16) and 0xFF) + ((pR shr 16) and 0xFF) + ((pU shr 16) and 0xFF) + ((pD shr 16) and 0xFF)) / 1020f
                            val avgG = (((pL shr 8) and 0xFF) + ((pR shr 8) and 0xFF) + ((pU shr 8) and 0xFF) + ((pD shr 8) and 0xFF)) / 1020f
                            val avgB = ((pL and 0xFF) + (pR and 0xFF) + (pU and 0xFF) + (pD and 0xFF)) / 1020f
                            val bLuma = 0.299f * avgR + 0.587f * avgG + 0.114f * avgB
                            val mask = smoothstep(((bLuma - 0.68f) / 0.30f).coerceIn(0f, 1f))
                            if (mask > 0.001f) {
                                val k = mask * halationAmt * 0.28f
                                r = (r + 0.95f * k).coerceIn(0f, 1f)
                                g = (g + 0.35f * k).coerceIn(0f, 1f)
                                b = (b + 0.12f * k).coerceIn(0f, 1f)
                            }
                        }

                        // Matching organic luminance-weighted film grain
                        if (grainAmt > 0.005f) {
                            val luma = 0.299f * r + 0.587f * g + 0.114f * b
                            val midWeight = 1f - abs(luma * 2f - 1f) * 0.55f
                            val gx = (x / grainCell).toInt()
                            val gy = (y / grainCell).toInt()
                            val hash = sin((gx * 12.9898 + gy * 78.233)) * 43758.5453
                            val noise = ((hash - kotlin.math.floor(hash)).toFloat() - 0.5f) * 0.16f * grainAmt * midWeight
                            r = (r + noise).coerceIn(0f, 1f)
                            g = (g + noise).coerceIn(0f, 1f)
                            b = (b + noise).coerceIn(0f, 1f)
                        }

                        val ri = (r * 255f).roundToInt().coerceIn(0, 255)
                        val gi = (g * 255f).roundToInt().coerceIn(0, 255)
                        val bi = (b * 255f).roundToInt().coerceIn(0, 255)
                        dstPixels[rowStart + x] = (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
                    }
                }
            }
        }.awaitAll()

        Bitmap.createBitmap(dstPixels, w, h, Bitmap.Config.ARGB_8888)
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
        val knee = 1f - roll * 0.55f
        if (x <= knee) return x
        val excess = (x - knee) / (1.5f - knee).coerceAtLeast(0.1f)
        val compressed = knee + (1f - knee) * (1f - 1f / (1f + excess * 1.4f))
        return compressed.coerceIn(0f, 1f)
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
