package com.hub.display

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.random.Random

/**
 * Full-Screen Vivid Weather Background Animation (30fps, pre-allocated paints/paths):
 * - CLEAR_NIGHT: Bright twinkling/sparkling stars
 * - PARTLY_CLOUDY_NIGHT: Twinkling stars with drifting clouds passing in front of them
 * - OVERCAST: Layered drifting clouds only (no stars)
 * - CLEAR_DAY: Diagonal sunbeams radiating from top-right to bottom-left + dust motes
 * - PARTLY_CLOUDY_DAY: Diagonal sunbeams partially occluded by drifting clouds in front
 * - RAIN: 2-layer slanted rain streaks across full screen + storm cloud top layer
 * - THUNDER: Heavy rain + periodic forked lightning flashes & sky illumination
 * - SNOW: Gentle swaying snowflakes
 * - FOG: Drifting layered horizontal mist bands
 */
class WeatherAnimationView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    enum class WeatherScene {
        CLEAR_DAY,
        PARTLY_CLOUDY_DAY,
        CLEAR_NIGHT,
        PARTLY_CLOUDY_NIGHT,
        OVERCAST,
        RAIN,
        THUNDER,
        SNOW,
        FOG
    }

    private var scene = WeatherScene.CLEAR_DAY
    private var isNightMode = false
    private var animPhase = 0f

    private data class Star(
        val x: Float,
        val y: Float,
        val size: Float,
        var phase: Float,
        val speed: Float,
        val isCross: Boolean
    )

    private data class Cloud(
        var x: Float,
        var y: Float,
        val scale: Float,
        val speedX: Float,
        val layer: Int // 0 = back, 1 = front
    )

    private data class PrecipParticle(
        var x: Float,
        var y: Float,
        var speedX: Float,
        var speedY: Float,
        val lengthOrRadius: Float,
        val strokeW: Float,
        val alpha: Int,
        var phase: Float = 0f
    )

    private data class FogBand(
        var x: Float,
        var y: Float,
        val bandW: Float,
        val bandH: Float,
        val speedX: Float,
        val alpha: Int
    )

    private val stars = mutableListOf<Star>()
    private val clouds = mutableListOf<Cloud>()
    private val precip = mutableListOf<PrecipParticle>()
    private val fogBands = mutableListOf<FogBand>()

    private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cloudCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val cloudRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val precipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val fogPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val beamPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val sunGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val skyFlashPaint = Paint().apply { style = Paint.Style.FILL }
    private val boltGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 10f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val boltCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val beamPath = Path()
    private val boltPath = Path()
    private val cloudRect = RectF()
    private val fogRect = RectF()

    private var lightningCooldown = 90
    private var lightningFrames = 0

    // Fixed beam fan angles & widths radiating from top-right (w * 1.05, -h * 0.08) toward bottom-left
    private val beamAnglesDeg = floatArrayOf(124f, 134f, 143f, 152f, 161f, 170f)
    private val beamSpreadsDeg = floatArrayOf(4.2f, 5.5f, 3.8f, 6.0f, 4.5f, 3.6f)

    fun setWeatherState(weatherCode: Int, isDay: Boolean, nightMode: Boolean) {
        isNightMode = nightMode
        scene = when (weatherCode) {
            0 -> if (isDay) WeatherScene.CLEAR_DAY else WeatherScene.CLEAR_NIGHT
            1, 2 -> if (isDay) WeatherScene.PARTLY_CLOUDY_DAY else WeatherScene.PARTLY_CLOUDY_NIGHT
            3 -> WeatherScene.OVERCAST
            45, 48 -> WeatherScene.FOG
            51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82 -> WeatherScene.RAIN
            71, 73, 75, 77, 85, 86 -> WeatherScene.SNOW
            95, 96, 99 -> WeatherScene.THUNDER
            else -> if (isDay) WeatherScene.CLEAR_DAY else WeatherScene.CLEAR_NIGHT
        }
        rebuildSunShader(width.toFloat(), height.toFloat())
        resetParticles()
        invalidate()
    }

    private fun rebuildSunShader(w: Float, h: Float) {
        if (w <= 0f || h <= 0f) return
        val startColor = if (isNightMode) Color.argb(95, 229, 57, 53) else Color.argb(120, 255, 224, 130)
        beamPaint.shader = LinearGradient(
            w, 0f, 0f, h,
            startColor, Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
        val glowCenter = if (isNightMode) Color.argb(120, 229, 57, 53) else Color.argb(140, 255, 230, 150)
        sunGlowPaint.shader = RadialGradient(
            w, 0f, maxOf(w, h) * 0.42f,
            glowCenter, Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
    }

    private fun resetParticles() {
        stars.clear()
        clouds.clear()
        precip.clear()
        fogBands.clear()
        lightningFrames = 0
        lightningCooldown = 75 + Random.nextInt(95)

        val w = if (width > 0) width.toFloat() else 800f
        val h = if (height > 0) height.toFloat() else 600f

        when (scene) {
            WeatherScene.CLEAR_NIGHT -> addStars(w, h, 65)
            WeatherScene.PARTLY_CLOUDY_NIGHT -> {
                addStars(w, h, 55)
                addClouds(w, h, 7, topOnly = false)
            }
            WeatherScene.OVERCAST -> addClouds(w, h, 14, topOnly = false)
            WeatherScene.CLEAR_DAY -> addSunDust(w, h, 16)
            WeatherScene.PARTLY_CLOUDY_DAY -> {
                addSunDust(w, h, 12)
                addClouds(w, h, 7, topOnly = false)
            }
            WeatherScene.RAIN -> {
                addClouds(w, h, 6, topOnly = true)
                addRain(w, h, 85)
            }
            WeatherScene.THUNDER -> {
                addClouds(w, h, 7, topOnly = true)
                addRain(w, h, 95)
            }
            WeatherScene.SNOW -> addSnow(w, h, 55)
            WeatherScene.FOG -> addFog(w, h, 14)
        }
    }

    private fun addStars(w: Float, h: Float, count: Int) {
        for (i in 0 until count) {
            val isCross = i < count / 3
            stars.add(
                Star(
                    x = Random.nextFloat() * w,
                    y = Random.nextFloat() * (h * 0.88f),
                    size = if (isCross) 4.5f + Random.nextFloat() * 4.5f else 2f + Random.nextFloat() * 2.8f,
                    phase = Random.nextFloat() * 6.283f,
                    speed = 0.045f + Random.nextFloat() * 0.085f,
                    isCross = isCross
                )
            )
        }
    }

    private fun addClouds(w: Float, h: Float, count: Int, topOnly: Boolean) {
        val maxY = if (topOnly) h * 0.25f else h * 0.78f
        for (i in 0 until count) {
            val layer = i % 2
            val baseScale = minOf(w, h) * (if (layer == 1) 0.14f else 0.10f)
            clouds.add(
                Cloud(
                    x = Random.nextFloat() * (w + baseScale * 3f) - baseScale * 1.5f,
                    y = (h * 0.08f) + Random.nextFloat() * maxY,
                    scale = baseScale * (0.85f + Random.nextFloat() * 0.55f),
                    speedX = (if (layer == 1) 0.7f else 0.4f) + Random.nextFloat() * 0.55f,
                    layer = layer
                )
            )
        }
    }

    private fun addSunDust(w: Float, h: Float, count: Int) {
        for (i in 0 until count) {
            precip.add(
                PrecipParticle(
                    x = Random.nextFloat() * w,
                    y = Random.nextFloat() * h,
                    speedX = -0.55f - Random.nextFloat() * 0.45f,
                    speedY = 0.35f + Random.nextFloat() * 0.45f,
                    lengthOrRadius = 2.5f + Random.nextFloat() * 3.5f,
                    strokeW = 0f,
                    alpha = 65 + Random.nextInt(100)
                )
            )
        }
    }

    private fun addRain(w: Float, h: Float, count: Int) {
        for (i in 0 until count) {
            val front = i % 3 == 0
            precip.add(
                PrecipParticle(
                    x = Random.nextFloat() * w,
                    y = Random.nextFloat() * h,
                    speedX = if (front) -4.2f else -2.8f,
                    speedY = if (front) 28f + Random.nextFloat() * 8f else 20f + Random.nextFloat() * 7f,
                    lengthOrRadius = if (front) 32f + Random.nextFloat() * 16f else 22f + Random.nextFloat() * 10f,
                    strokeW = if (front) 3.5f else 2.0f,
                    alpha = if (front) 185 + Random.nextInt(55) else 120 + Random.nextInt(50)
                )
            )
        }
    }

    private fun addSnow(w: Float, h: Float, count: Int) {
        for (i in 0 until count) {
            precip.add(
                PrecipParticle(
                    x = Random.nextFloat() * w,
                    y = Random.nextFloat() * h,
                    speedX = -0.8f + Random.nextFloat() * 1.6f,
                    speedY = 2.2f + Random.nextFloat() * 3.0f,
                    lengthOrRadius = 3.5f + Random.nextFloat() * 5.5f,
                    strokeW = 0f,
                    alpha = 150 + Random.nextInt(95),
                    phase = Random.nextFloat() * 6.283f
                )
            )
        }
    }

    private fun addFog(w: Float, h: Float, count: Int) {
        for (i in 0 until count) {
            val bw = w * (0.28f + Random.nextFloat() * 0.25f)
            fogBands.add(
                FogBand(
                    x = Random.nextFloat() * (w + bw) - bw * 0.5f,
                    y = Random.nextFloat() * h,
                    bandW = bw,
                    bandH = 38f + Random.nextFloat() * 55f,
                    speedX = 0.7f + Random.nextFloat() * 1.0f,
                    alpha = 45 + Random.nextInt(45)
                )
            )
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildSunShader(w.toFloat(), h.toFloat())
        resetParticles()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w == 0f || h == 0f) return

        animPhase += 0.04f
        if (animPhase > 62.83f) animPhase = 0f

        when (scene) {
            WeatherScene.CLEAR_NIGHT -> drawStars(canvas)
            WeatherScene.PARTLY_CLOUDY_NIGHT -> {
                drawStars(canvas)
                drawClouds(canvas, w, h, partlyCloudy = true)
            }
            WeatherScene.OVERCAST -> drawClouds(canvas, w, h, partlyCloudy = false)
            WeatherScene.CLEAR_DAY -> {
                drawSunbeams(canvas, w, h)
                drawSunDust(canvas, w, h)
            }
            WeatherScene.PARTLY_CLOUDY_DAY -> {
                drawSunbeams(canvas, w, h)
                drawSunDust(canvas, w, h)
                drawClouds(canvas, w, h, partlyCloudy = true)
            }
            WeatherScene.RAIN -> {
                drawClouds(canvas, w, h, partlyCloudy = false)
                drawRain(canvas, w, h)
            }
            WeatherScene.THUNDER -> {
                drawClouds(canvas, w, h, partlyCloudy = false)
                drawRain(canvas, w, h)
                drawLightning(canvas, w, h)
            }
            WeatherScene.SNOW -> drawSnow(canvas, w, h)
            WeatherScene.FOG -> drawFog(canvas, w, h)
        }

        postInvalidateDelayed(33)
    }

    private fun drawStars(canvas: Canvas) {
        starPaint.color = if (isNightMode) Color.parseColor("#FF5252") else Color.WHITE
        for (s in stars) {
            s.phase += s.speed
            val twinkle = (Math.sin(s.phase.toDouble()).toFloat() + 1f) / 2f
            val alpha = (15 + twinkle * 240).toInt().coerceIn(15, 255)
            starPaint.alpha = alpha

            if (s.isCross) {
                val arm = s.size * (0.7f + twinkle * 0.55f)
                starPaint.strokeWidth = 2f
                canvas.drawLine(s.x - arm, s.y, s.x + arm, s.y, starPaint)
                canvas.drawLine(s.x, s.y - arm, s.x, s.y + arm, starPaint)
                canvas.drawCircle(s.x, s.y, s.size * 0.28f, starPaint)
            } else {
                canvas.drawCircle(s.x, s.y, s.size * (0.65f + twinkle * 0.5f), starPaint)
            }
        }
    }

    private fun drawSunbeams(canvas: Canvas, w: Float, h: Float) {
        // Warm glow anchored at top-right corner
        canvas.drawCircle(w, 0f, maxOf(w, h) * 0.42f, sunGlowPaint)

        val originX = w * 1.05f
        val originY = -h * 0.08f
        val reach = Math.hypot(w.toDouble(), h.toDouble()).toFloat() * 1.35f

        for (i in beamAnglesDeg.indices) {
            val shimmer = 0.65f + 0.35f * Math.sin((animPhase * 0.9f + i * 1.1f).toDouble()).toFloat()
            beamPaint.alpha = (255 * shimmer).toInt().coerceIn(90, 255)

            val a1 = Math.toRadians((beamAnglesDeg[i] - beamSpreadsDeg[i]).toDouble())
            val a2 = Math.toRadians((beamAnglesDeg[i] + beamSpreadsDeg[i]).toDouble())

            beamPath.reset()
            beamPath.moveTo(originX, originY)
            beamPath.lineTo(originX + reach * Math.cos(a1).toFloat(), originY + reach * Math.sin(a1).toFloat())
            beamPath.lineTo(originX + reach * Math.cos(a2).toFloat(), originY + reach * Math.sin(a2).toFloat())
            beamPath.close()
            canvas.drawPath(beamPath, beamPaint)
        }
    }

    private fun drawSunDust(canvas: Canvas, w: Float, h: Float) {
        precipPaint.style = Paint.Style.FILL
        precipPaint.color = if (isNightMode) Color.parseColor("#E53935") else Color.parseColor("#FFE082")
        for (p in precip) {
            precipPaint.alpha = p.alpha
            canvas.drawCircle(p.x, p.y, p.lengthOrRadius, precipPaint)
            p.x += p.speedX
            p.y += p.speedY
            if (p.x < 0f || p.y > h) {
                if (Random.nextBoolean()) {
                    p.x = w
                    p.y = Random.nextFloat() * h * 0.8f
                } else {
                    p.x = Random.nextFloat() * w
                    p.y = 0f
                }
            }
        }
    }

    private fun drawClouds(canvas: Canvas, w: Float, h: Float, partlyCloudy: Boolean) {
        cloudCorePaint.color = if (isNightMode) Color.parseColor("#220505") else Color.parseColor("#141922")
        cloudCorePaint.alpha = if (partlyCloudy) 220 else 205

        cloudRimPaint.color = if (isNightMode) Color.parseColor("#7A1A1A") else Color.parseColor("#4E5D73")

        for (c in clouds) {
            val s = c.scale
            cloudRimPaint.alpha = if (c.layer == 1) 125 else 85

            // 1. Draw solid dark silhouette first so clouds occlude stars/sunbeams behind them
            drawCloudShape(canvas, c.x, c.y, s, cloudCorePaint)
            // 2. Draw soft luminous upper rim/body offset slightly upward for contrast on black
            drawCloudShape(canvas, c.x, c.y - s * 0.06f, s * 0.94f, cloudRimPaint)

            c.x += c.speedX
            if (c.x - s * 1.8f > w) {
                c.x = -s * 1.8f
                val maxY = if (scene == WeatherScene.RAIN || scene == WeatherScene.THUNDER) h * 0.25f else h * 0.78f
                c.y = (h * 0.08f) + Random.nextFloat() * maxY
            }
        }
    }

    private fun drawCloudShape(canvas: Canvas, cx: Float, cy: Float, s: Float, paint: Paint) {
        cloudRect.set(cx - s * 1.15f, cy - s * 0.05f, cx + s * 1.15f, cy + s * 0.55f)
        canvas.drawRoundRect(cloudRect, s * 0.30f, s * 0.30f, paint)
        canvas.drawCircle(cx - s * 0.65f, cy + s * 0.05f, s * 0.52f, paint)
        canvas.drawCircle(cx - s * 0.08f, cy - s * 0.22f, s * 0.70f, paint)
        canvas.drawCircle(cx + s * 0.62f, cy + s * 0.02f, s * 0.54f, paint)
    }

    private fun drawRain(canvas: Canvas, w: Float, h: Float) {
        precipPaint.style = Paint.Style.STROKE
        precipPaint.color = if (isNightMode) Color.parseColor("#E53935") else Color.parseColor("#B3E5FC")
        for (p in precip) {
            precipPaint.strokeWidth = p.strokeW
            precipPaint.alpha = p.alpha
            canvas.drawLine(p.x, p.y, p.x + p.speedX * 1.8f, p.y + p.lengthOrRadius, precipPaint)
            p.x += p.speedX
            p.y += p.speedY
            if (p.y > h) {
                p.y = -p.lengthOrRadius
                p.x = Random.nextFloat() * w
            }
            if (p.x < -20f) {
                p.x = w + 10f
            }
        }
    }

    private fun drawLightning(canvas: Canvas, w: Float, h: Float) {
        if (lightningFrames <= 0) {
            lightningCooldown--
            if (lightningCooldown <= 0) {
                buildBoltPath(w, h)
                lightningFrames = 10
                lightningCooldown = 75 + Random.nextInt(95)
            }
            return
        }

        // Double-flash envelope across 10 frames
        val intensity = when (lightningFrames) {
            10, 9 -> 0.85f
            8, 7 -> 0.20f
            6, 5 -> 1.00f
            4 -> 0.60f
            3 -> 0.35f
            2 -> 0.18f
            else -> 0.08f
        }

        // Brief ambient sky flash
        skyFlashPaint.color = if (isNightMode) Color.parseColor("#E53935") else Color.parseColor("#CFE8FF")
        skyFlashPaint.alpha = (75 * intensity).toInt()
        canvas.drawRect(0f, 0f, w, h, skyFlashPaint)

        // Bolt outer glow + sharp core
        boltGlowPaint.color = if (isNightMode) Color.parseColor("#E53935") else Color.parseColor("#80D8FF")
        boltGlowPaint.alpha = (130 * intensity).toInt()
        canvas.drawPath(boltPath, boltGlowPaint)

        boltCorePaint.color = if (isNightMode) Color.parseColor("#FF8A80") else Color.WHITE
        boltCorePaint.alpha = (255 * intensity).toInt()
        canvas.drawPath(boltPath, boltCorePaint)

        lightningFrames--
    }

    private fun buildBoltPath(w: Float, h: Float) {
        boltPath.reset()
        var bx = w * (0.15f + Random.nextFloat() * 0.70f)
        var by = 0f
        boltPath.moveTo(bx, by)

        val segments = 7
        val stepY = (h * 0.78f) / segments
        for (i in 1..segments) {
            val nextX = (bx + (Random.nextFloat() - 0.5f) * w * 0.14f).coerceIn(w * 0.08f, w * 0.92f)
            val nextY = i * stepY
            boltPath.lineTo(nextX, nextY)

            // Side fork branch on 2 intermediate joints
            if (i == 2 || i == 4) {
                val branchDir = if (Random.nextBoolean()) 1f else -1f
                val fx1 = nextX + branchDir * w * (0.04f + Random.nextFloat() * 0.05f)
                val fy1 = nextY + stepY * 0.7f
                val fx2 = fx1 + branchDir * w * (0.03f + Random.nextFloat() * 0.04f)
                val fy2 = fy1 + stepY * 0.8f
                boltPath.lineTo(fx1, fy1)
                boltPath.lineTo(fx2, fy2)
                boltPath.moveTo(nextX, nextY)
            }
            bx = nextX
            by = nextY
        }
    }

    private fun drawSnow(canvas: Canvas, w: Float, h: Float) {
        precipPaint.style = Paint.Style.FILL
        precipPaint.color = if (isNightMode) Color.parseColor("#E53935") else Color.WHITE
        for (p in precip) {
            p.phase += 0.05f
            precipPaint.alpha = p.alpha
            canvas.drawCircle(p.x, p.y, p.lengthOrRadius, precipPaint)
            p.x += p.speedX + Math.sin(p.phase.toDouble()).toFloat() * 0.6f
            p.y += p.speedY
            if (p.y > h) {
                p.y = -p.lengthOrRadius
                p.x = Random.nextFloat() * w
            }
            if (p.x < 0f) p.x = w
            if (p.x > w) p.x = 0f
        }
    }

    private fun drawFog(canvas: Canvas, w: Float, h: Float) {
        fogPaint.color = if (isNightMode) Color.parseColor("#4A0D0D") else Color.parseColor("#455A64")
        for (f in fogBands) {
            fogPaint.alpha = f.alpha
            fogRect.set(f.x - f.bandW / 2f, f.y - f.bandH / 2f, f.x + f.bandW / 2f, f.y + f.bandH / 2f)
            canvas.drawRoundRect(fogRect, f.bandH / 2f, f.bandH / 2f, fogPaint)
            f.x += f.speedX
            if (f.x - f.bandW / 2f > w) {
                f.x = -f.bandW / 2f
                f.y = Random.nextFloat() * h
            }
        }
    }
}
