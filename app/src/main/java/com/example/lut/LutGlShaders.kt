package com.example.lut

/**
 * Universal OpenGL ES 2.0 shaders for real-time 3D LUT trilinear interpolation,
 * recipe adjustments, film grain, halation, Sobel focus peaking, zebras, and
 * before/after split comparison.
 *
 * Works seamlessly on both Mali-G68 (Redmi Note 12 Pro 5G) and software GL renderers.
 */
object LutGlShaders {

    const val VERTEX_SHADER = """
        attribute vec4 aPosition;
        attribute vec2 aTexCoord;
        uniform mat4 uTexMatrix;
        uniform mat4 uMvpMatrix;
        varying vec2 vTexCoord;
        varying vec2 vScreenCoord;
        void main() {
            gl_Position = uMvpMatrix * aPosition;
            vTexCoord = (uTexMatrix * vec4(aTexCoord, 0.0, 1.0)).xy;
            vScreenCoord = aTexCoord;
        }
    """

    private fun fragmentShaderBody(isExternalOes: Boolean): String {
        val extHeader = if (isExternalOes) {
            "#extension GL_OES_EGL_image_external : require\n"
        } else {
            ""
        }
        val samplerType = if (isExternalOes) "samplerExternalOES" else "sampler2D"

        return """
            $extHeader
            precision highp float;

            varying vec2 vTexCoord;
            varying vec2 vScreenCoord;

            uniform $samplerType uSourceTex;
            uniform sampler2D uLutTex;
            uniform float uLutSize;

            uniform float uIntensity;
            uniform float uExposureEv;
            uniform float uContrast;
            uniform float uHighlights;
            uniform float uShadows;
            uniform float uSaturation;
            uniform float uColorChrome;
            uniform float uWbRed;
            uniform float uWbBlue;
            uniform float uFade;
            uniform float uGrain;
            uniform float uGrainSize;
            uniform float uHalation;
            uniform float uTime;

            // Tools & compare
            uniform float uSplitPos;       // -1 = off, 0..1 = divider X
            uniform float uFocusPeaking;   // 0 or 1
            uniform vec3  uPeakingColor;
            uniform float uShowZebras;     // 0 or 1
            uniform float uShowFalseColor; // 0 or 1
            uniform vec2  uTexelSize;

            vec3 sample3DLut(vec3 color) {
                float size = max(uLutSize, 2.0);
                float maxIdx = size - 1.0;
                float sliceCount = size;
                float width = size * size;

                float blueCoord = clamp(color.b, 0.0, 1.0) * maxIdx;
                float slice0 = floor(blueCoord);
                float slice1 = min(slice0 + 1.0, maxIdx);
                float bFrac = blueCoord - slice0;

                float rCoord = 0.5 + clamp(color.r, 0.0, 1.0) * maxIdx;
                float gCoord = (0.5 + clamp(color.g, 0.0, 1.0) * maxIdx) / size;

                vec2 uv0 = vec2((slice0 * size + rCoord) / width, gCoord);
                vec2 uv1 = vec2((slice1 * size + rCoord) / width, gCoord);

                vec3 c0 = texture2D(uLutTex, uv0).rgb;
                vec3 c1 = texture2D(uLutTex, uv1).rgb;
                return mix(c0, c1, bFrac);
            }

            float rand(vec2 co) {
                return fract(sin(dot(co, vec2(12.9898, 78.233))) * 43758.5453);
            }

            vec3 applyTone(vec3 c) {
                // Shadows & highlights
                vec3 inv = 1.0 - c;
                vec3 sMask = inv * inv;
                c += uShadows * 0.24 * sMask * pow(max(c, vec3(0.0001)), vec3(0.45));
                vec3 hMask = c * c;
                c += uHighlights * 0.24 * hMask * (1.0 - c * 0.35);
                c = clamp(c, 0.0, 1.0);

                // Contrast S-curve
                if (abs(uContrast) > 0.002) {
                    float amt = clamp(uContrast * 1.35, -0.9, 1.3);
                    if (amt >= 0.0) {
                        float p = 1.0 + amt;
                        vec3 a = pow(max(c, vec3(0.0001)), vec3(p));
                        vec3 b = pow(max(1.0 - c, vec3(0.0001)), vec3(p));
                        c = mix(c, a / max(a + b, vec3(0.0001)), 0.85);
                    } else {
                        c = mix(c, 0.5 + (c - 0.5) * (1.0 + amt * 0.65), 0.85);
                    }
                }
                // Film fade black lift
                if (uFade > 0.002) {
                    float lift = clamp(uFade, 0.0, 0.35);
                    c = lift * 0.65 + c * (1.0 - lift * 0.75);
                }
                return clamp(c, 0.0, 1.0);
            }

            void main() {
                vec3 raw = texture2D(uSourceTex, vTexCoord).rgb;
                vec3 color = raw;

                bool showOriginal = (uSplitPos >= 0.0 && vScreenCoord.x < uSplitPos);

                if (!showOriginal) {
                    // 3D LUT trilinear lookup
                    vec3 lutColor = sample3DLut(raw);
                    color = mix(raw, lutColor, clamp(uIntensity, 0.0, 1.0));

                    // Live exposure EV
                    if (abs(uExposureEv) > 0.005) {
                        color = clamp(color * pow(2.0, uExposureEv), 0.0, 1.0);
                    }

                    // Fuji-style WB shift (softly tapered near pure white highlights)
                    float pk = max(color.r, max(color.g, color.b));
                    float hiProt = 1.0 - smoothstep(0.78, 1.0, pk) * 0.72;
                    color.r = clamp(color.r * (1.0 + uWbRed * 0.14 * hiProt), 0.0, 1.0);
                    color.b = clamp(color.b * (1.0 + uWbBlue * 0.14 * hiProt), 0.0, 1.0);

                    // Tone curve
                    if (abs(uContrast) > 0.002 || abs(uHighlights) > 0.002 ||
                        abs(uShadows) > 0.002 || uFade > 0.002) {
                        color = applyTone(color);
                    }

                    // Saturation & Color Chrome Effect
                    float luma = dot(color, vec3(0.299, 0.587, 0.114));
                    if (abs(uSaturation) > 0.002) {
                        color = clamp(mix(vec3(luma), color, clamp(1.0 + uSaturation, 0.0, 2.0)), 0.0, 1.0);
                    }
                    if (uColorChrome > 0.002) {
                        float mx = max(color.r, max(color.g, color.b));
                        float mn = min(color.r, min(color.g, color.b));
                        color *= (1.0 - uColorChrome * 0.22 * (mx - mn));
                    }

                    // Subtle film halation on bright highlights
                    if (uHalation > 0.005) {
                        vec2 o = uTexelSize * 3.0;
                        vec3 blur = (
                            texture2D(uSourceTex, vTexCoord + vec2(o.x, 0.0)).rgb +
                            texture2D(uSourceTex, vTexCoord - vec2(o.x, 0.0)).rgb +
                            texture2D(uSourceTex, vTexCoord + vec2(0.0, o.y)).rgb +
                            texture2D(uSourceTex, vTexCoord - vec2(0.0, o.y)).rgb
                        ) * 0.25;
                        float bLuma = dot(blur, vec3(0.299, 0.587, 0.114));
                        float mask = smoothstep(0.68, 0.98, bLuma);
                        color = clamp(color + vec3(0.95, 0.35, 0.12) * mask * uHalation * 0.28, 0.0, 1.0);
                    }

                    // Organic luminance-weighted film grain
                    if (uGrain > 0.005) {
                        float cell = mix(1.2, 3.2, clamp(uGrainSize, 0.0, 1.0));
                        vec2 gCoord = floor(gl_FragCoord.xy / cell) + fract(uTime * 17.31);
                        float n = rand(gCoord) - 0.5;
                        float weight = 1.0 - abs(luma * 2.0 - 1.0) * 0.55;
                        color = clamp(color + n * uGrain * 0.16 * weight, 0.0, 1.0);
                    }
                }

                // Focus peaking (Sobel edge detection)
                if (uFocusPeaking > 0.5) {
                    vec2 t = uTexelSize * 1.4;
                    float tl = dot(texture2D(uSourceTex, vTexCoord + vec2(-t.x,  t.y)).rgb, vec3(0.299, 0.587, 0.114));
                    float tc = dot(texture2D(uSourceTex, vTexCoord + vec2( 0.0,  t.y)).rgb, vec3(0.299, 0.587, 0.114));
                    float tr = dot(texture2D(uSourceTex, vTexCoord + vec2( t.x,  t.y)).rgb, vec3(0.299, 0.587, 0.114));
                    float ml = dot(texture2D(uSourceTex, vTexCoord + vec2(-t.x,  0.0)).rgb, vec3(0.299, 0.587, 0.114));
                    float mr = dot(texture2D(uSourceTex, vTexCoord + vec2( t.x,  0.0)).rgb, vec3(0.299, 0.587, 0.114));
                    float bl = dot(texture2D(uSourceTex, vTexCoord + vec2(-t.x, -t.y)).rgb, vec3(0.299, 0.587, 0.114));
                    float bc = dot(texture2D(uSourceTex, vTexCoord + vec2( 0.0, -t.y)).rgb, vec3(0.299, 0.587, 0.114));
                    float br = dot(texture2D(uSourceTex, vTexCoord + vec2( t.x, -t.y)).rgb, vec3(0.299, 0.587, 0.114));
                    float gx = -tl - 2.0 * ml - bl + tr + 2.0 * mr + br;
                    float gy = -tl - 2.0 * tc - tr + bl + 2.0 * bc + br;
                    float edge = length(vec2(gx, gy));
                    if (edge > 0.24) {
                        color = mix(color, uPeakingColor, smoothstep(0.24, 0.52, edge) * 0.92);
                    }
                }

                // Zebra highlight warning (> 93% exposure; skipped if False Color is active)
                if (uShowZebras > 0.5 && uShowFalseColor < 0.5) {
                    float rawLuma = dot(raw, vec3(0.299, 0.587, 0.114));
                    if (rawLuma > 0.93) {
                        float stripe = sin((gl_FragCoord.x + gl_FragCoord.y) * 0.45 + uTime * 8.0);
                        if (stripe > 0.2) {
                            color = mix(color, vec3(1.0, 0.22, 0.22), 0.55);
                        }
                    }
                }

                // Cinema False Color IRE exposure monitor (never baked into video/snapshots)
                if (uShowFalseColor > 0.5) {
                    float ire = dot(raw, vec3(0.299, 0.587, 0.114));
                    vec3 fc = vec3(ire);
                    if (ire < 0.05) {
                        fc = vec3(0.42, 0.10, 0.65);        // Crushed blacks (purple)
                    } else if (ire < 0.18) {
                        fc = vec3(0.08, 0.32, 0.90);        // Deep shadows (blue)
                    } else if (ire >= 0.40 && ire <= 0.48) {
                        fc = vec3(0.18, 0.85, 0.32);        // Middle gray ~18% (green)
                    } else if (ire >= 0.56 && ire <= 0.66) {
                        fc = vec3(0.98, 0.55, 0.68);        // Key skin tone (pink)
                    } else if (ire > 0.82 && ire <= 0.93) {
                        fc = vec3(0.98, 0.84, 0.12);        // Hot highlights (yellow)
                    } else if (ire > 0.93) {
                        fc = vec3(0.98, 0.16, 0.16);        // Clipping (red)
                    }
                    color = mix(vec3(ire * 0.72), fc, 0.85);
                }

                // Crisp split-compare divider line
                if (uSplitPos >= 0.0 && abs(vScreenCoord.x - uSplitPos) < 0.0028) {
                    color = vec3(1.0, 0.63, 0.11);
                }

                gl_FragColor = vec4(color, 1.0);
            }
        """.trimIndent()
    }

    val FRAGMENT_SHADER_OES: String = fragmentShaderBody(isExternalOes = true)
    val FRAGMENT_SHADER_2D: String = fragmentShaderBody(isExternalOes = false)
}
