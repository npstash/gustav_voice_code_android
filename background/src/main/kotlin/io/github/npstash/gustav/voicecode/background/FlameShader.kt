package io.github.npstash.gustav.voicecode.background

import android.graphics.Color
import android.graphics.RuntimeShader

/** The height of the line of the flames above the bottom line, as a part of the height. */
internal const val FLAME_AXIS: Float = 0.20f

/** The largest part of the height that a flame reaches up and down from its line. It does not go below the bottom line. */
internal const val FLAME_MAX_HEIGHT: Float = FLAME_AXIS

/** The radius of the circle at rest, as a part of the shorter side. */
internal const val CIRCLE_RADIUS: Float = 0.28f

/** How much the full speech adds to the radius of the circle. */
internal const val CIRCLE_SPEECH_GROWTH: Float = 0.50f

/** The energy in the middle of the circle without speech. */
internal const val CIRCLE_IDLE_ENERGY: Float = 0.22f

/** The energy that the full speech adds in the middle of the circle. */
internal const val CIRCLE_SPEECH_ENERGY: Float = 0.58f

/** The part of a flame, from its edge to its line, in which the flame becomes opaque. */
internal const val FLAME_EDGE_WIDTH: Float = 0.30f

/**
 * The look of the flames: the colours of the edge, the middle and the core, each as red, green and blue from 0 to 1,
 * and the height of the line of the flames above the bottom line, as a part of the height.
 * A flame reaches up and down from its line by at most the height of the line.
 */
class FlameStyle(val edge: List<Float>, val middle: List<Float>, val core: List<Float>, val axis: Float) {
    companion object {
        val Default: FlameStyle = FlameStyle(edge = FLAME_EDGE_COLOR, middle = FLAME_MIDDLE_COLOR, core = FLAME_CORE_COLOR, axis = FLAME_AXIS)
    }
}

private fun float3(color: List<Float>): String = "float3(${color.joinToString()})"

/** The program for the default look of the flames. */
internal val FLAME_SHADER_SOURCE: String = flameShaderSource(style = FlameStyle.Default)

/**
 * The program that draws the circle and the flames. It brightens the base colour with the energy of the circle, up to `limit`.
 * The circle goes from `base` at its edge to the energy over `circle` in its middle.
 * It draws the flames in their own colours over the result. It uses two layers of noise and no blur pass.
 */
internal fun flameShaderSource(style: FlameStyle): String = """
    uniform float2 size;
    uniform float3 motion;
    uniform float bands[$BAND_COUNT];
    uniform float3 base;
    uniform float3 circle;
    uniform float limit;

    float hash(float2 p) {
        return fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453);
    }

    float noise(float2 p) {
        float2 i = floor(p);
        float2 f = fract(p);
        float2 u = f * f * (3.0 - 2.0 * f);
        return mix(
            mix(hash(i), hash(i + float2(1.0, 0.0)), u.x),
            mix(hash(i + float2(0.0, 1.0)), hash(i + float2(1.0, 1.0)), u.x),
            u.y);
    }

    half4 main(float2 xy) {
        float time = motion.x;
        float speech = motion.y;
        float pulse = motion.z;
        float2 uv = xy / size;
        float y = 1.0 - uv.y;
        float heat = 0.0;
        float cover = 0.0;

        // The flames. The lower half is the mirror picture of the upper half. Only the points near their line pay for them.
        float d = abs(y - ${style.axis});
        if (d < ${style.axis}) {
            float2 q = float2(uv.x * 26.0, d * size.y / size.x * 13.0);
            float n1 = noise(q - float2(0.0, time * 2.2));
            float n2 = noise(q * 2.3 + float2(time * 0.4, -time * 3.7));
            float flicker = 0.65 * n1 + 0.35 * n2;
            float p = (uv.x + (n1 - 0.5) * 0.03 * d / ${style.axis}) * $BAND_COUNT.0 - 0.5;
            float pc = clamp(p, 0.0, ${BAND_COUNT - 1}.0);
            float e = 0.0;
            for (int i = 0; i < $BAND_COUNT; i++) {
                float t = clamp(1.0 - abs(pc - float(i)), 0.0, 1.0);
                e += bands[i] * t * t * (3.0 - 2.0 * t);
            }
            e = clamp(e, 0.0, 1.0);
            float jet = 0.75 + 0.25 * cos(6.2832 * p);
            float h = ${style.axis} * e * jet * (0.55 + 0.45 * flicker);
            float v = clamp(1.0 - d / max(h, 0.0001), 0.0, 1.0);
            float present = smoothstep(0.0, 0.04, e);
            heat = v * sqrt(v) * (0.35 + 0.65 * e) * present;
            // A quiet flame is smaller and not more transparent. Thus the base colour shows only through the soft edge.
            cover = smoothstep(0.0, $FLAME_EDGE_WIDTH, v) * present;
        }

        // The circle. Its edge is a smooth fall of the energy.
        float2 c = (xy - 0.5 * size) / min(size.x, size.y);
        float r = $CIRCLE_RADIUS * (1.0 + $CIRCLE_SPEECH_GROWTH * speech) * (1.0 + (0.05 + 0.07 * speech) * pulse);
        float glow = ($CIRCLE_IDLE_ENERGY + $CIRCLE_SPEECH_ENERGY * speech) * (1.0 + 0.25 * pulse);
        float inside = exp(-dot(c, c) / (r * r));
        float energy = clamp(glow * inside, 0.0, 1.0);

        float3 rgb = circle;
        float top = max(rgb.r, max(rgb.g, rgb.b));
        float3 tone = top > 0.001 ? rgb / top : float3(1.0);
        // The glow comes near to its limit smoothly. Thus white text stays readable and the circle gets no hard step.
        float room = max(limit - top, 0.0);
        float knee = $GLOW_KNEE * room;
        float soft = room - knee;
        float wanted = energy * ($GLOW_GAIN * top + $GLOW_LIFT);
        // A program on some devices gives a wrong result for exp of a large negative value. Thus the value has a limit.
        float over = min((wanted - knee) / max(soft, 0.0001), 30.0);
        float added = wanted <= knee ? wanted : knee + soft * (1.0 - exp(-over));
        float3 color = mix(base, circle, inside) + added * tone;

        // The colour of a flame goes from red at its edge to yellow in its core. It does not use the base colour.
        float3 fire = mix(${float3(color = style.edge)}, ${float3(color = style.middle)}, smoothstep(0.0, $FLAME_MIDDLE_HEAT, heat));
        fire = mix(fire, ${float3(color = style.core)}, smoothstep($FLAME_MIDDLE_HEAT, $FLAME_CORE_HEAT, heat));
        color = mix(color, fire, cover);
        // A small noise hides the steps of a slow gradient on a dark colour.
        color += (hash(xy) - 0.5) / 255.0;
        return half4(half3(clamp(color, 0.0, 1.0)), 1.0);
    }
""".trimIndent()

/** Compiles the program. Gives null if the device does not accept it. */
internal fun compileFlameShader(source: String): RuntimeShader? =
    try {
        RuntimeShader(source)
    } catch (_: RuntimeException) {
        null
    }

/**
 * Gives the values of one picture to the program. It keeps its arrays, thus a picture makes no new object.
 * Each value goes to the program as an array, because the JVM runtime of the tests accepts only this form.
 */
internal class FlameUniforms {
    private val size: FloatArray = FloatArray(size = 2)
    private val motionValues: FloatArray = FloatArray(size = 3)
    private val base: FloatArray = FloatArray(size = 3)
    private val circle: FloatArray = FloatArray(size = 3)
    private val limit: FloatArray = FloatArray(size = 1)
    private var limitColor: Int = 0
    private var hasLimit: Boolean = false

    fun apply(shader: RuntimeShader, width: Float, height: Float, argb: Int, motion: FlameMotion, circleArgb: Int = argb) {
        size[0] = width
        size[1] = height
        motionValues[0] = motion.time
        motionValues[1] = motion.speech
        motionValues[2] = motion.pulse
        base[0] = Color.red(argb) / 255f
        base[1] = Color.green(argb) / 255f
        base[2] = Color.blue(argb) / 255f
        circle[0] = Color.red(circleArgb) / 255f
        circle[1] = Color.green(circleArgb) / 255f
        circle[2] = Color.blue(circleArgb) / 255f
        shader.setFloatUniform("size", size)
        shader.setFloatUniform("motion", motionValues)
        // The base colour changes only during a fade. Thus most pictures use the limit of the picture before.
        if (!hasLimit || limitColor != circleArgb) {
            limit[0] = glowLimit(red = circle[0], green = circle[1], blue = circle[2])
            limitColor = circleArgb
            hasLimit = true
        }
        shader.setFloatUniform("base", base)
        shader.setFloatUniform("circle", circle)
        shader.setFloatUniform("limit", limit)
        shader.setFloatUniform("bands", motion.bands)
    }
}
