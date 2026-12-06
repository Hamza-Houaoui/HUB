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
 * - SNOW: Top winter clouds + 2-layer snowfall (glowing flakes + rotating 6-pointed crystals)
 * - FOG: Drifting layered horizontal mist bands
 * - WIND OVERLAY: Flowing curled wind gusts whenever windSpeed >= 18 km/h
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
    private var currentWindSpeed = 0.0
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

    private data class WindGust(
        var x: Float,
        var y: Float,
        val length: Float,
        val amp: Float,
        val speedX: Float,
        val strokeW: Float,
        var phase: Float,
        val hasSwirl: Boolean,
        val alpha: Int
    )

    private val stars = mutableListOf<Star>()
    private val clouds = mutableListOf<Cloud>()
    private val precip = mutableListOf<PrecipParticle>()
    private val fogBands = mutableListOf<FogBand>()
    private val windGusts = mutableListOf<WindGust>()

    private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cloudCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val cloudRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val precipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val fogPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val windPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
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
    private val windPath = Path()
    private val cloudRect = RectF()
    private val fogRect = RectF()

    private var lightningCooldown = 90
    private var lightningFrames = 0

    // Fixed beam fan angles & widths radiating from top-right (w * 1.05, -h * 0.08) toward bottom-left
    private val beamAnglesDeg = floatArrayOf(124f, 134f, 143f, 152f, 161f, 170f)
    private val beamSpreadsDeg = floatArrayOf(4.2f, 5.5f, 3.8f, 6.0f, 4.5f, 3.6f)

    fun setWeatherState(weatherCode: Int, isDay: Boolean, nightMode: Boolean, windSpeed: Double = 0.0) {
        isNightMode = nightMode
        currentWindSpeed = windSpeed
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
        windGusts.clear()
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
            WeatherScene.SNOW -> {
                addClouds(w, h, 5, topOnly = true)
                addSnow(w, h, 70)
            }
            WeatherScene.FOG -> addFog(w, h, 14)
        }

        if (currentWindSpeed >= 18.0) {
            addWindGusts(w, h)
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
            val isCrystal = i < 25
            precip.add(
                PrecipParticle(
                    x = Random.nextFloat() * w,
                    y = Random.nextFloat() * h,
                    speedX = -0.6f + Random.nextFloat() * 1.2f,
                    speedY = if (isCrystal) 2.6f + Random.nextFloat() * 2.2f else 1.6f + Random.nextFloat() * 2.0f,
                    lengthOrRadius = if (isCrystal) 6f + Random.nextFloat() * 5f else 2.5f + Random.nextFloat() * 2.5f,
                    strokeW = if (isCrystal) 1.6f else 0f,
                    alpha = if (isCrystal) 185 + Random.nextInt(70) else 115 + Random.nextInt(90),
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

    private fun addWindGusts(w: Float, h: Float) {
        val count = if (currentWindSpeed >= 30.0) 14 else 8
        val speedMult = (currentWindSpeed / 20.0).toFloat().coerceIn(0.8f, 2.2f)
        for (i in 0 until count) {
            val len = w * (0.14f + Random.nextFloat() * 0.14f)
            windGusts.add(
                WindGust(
                    x = Random.nextFloat() * (w + len) - len,
                    y = h * (0.08f + Random.nextFloat() * 0.80f),
                    length = len,
                    amp = 5f + Random.nextFloat() * 7f,
                    speedX = (7f + Random.nextFloat() * 5f) * speedMult,
                    strokeW = 2.2f + Random.nextFloat() * 1.6f,
                    phase = Random.nextFloat() * 6.283f,
                    hasSwirl = i % 2 == 0,
                    alpha = 95 + Random.nextInt(90)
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
            WeatherScene.SNOW -> {
                drawClouds(canvas, w, h, partlyCloudy = false)
                drawSnow(canvas, w, h)
            }
            WeatherScene.FOG -> drawFog(canvas, w, h)
        }

        if (windGusts.isNotEmpty()) {
            drawWindGusts(canvas, w, h)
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
        val windBoost = if (currentWindSpeed >= 18.0) {
            ((currentWindSpeed - 12.0) * 0.05).toFloat().coerceIn(0f, 2.0f)
        } else 0f

        for (c in clouds) {
            val s = c.scale
            cloudRimPaint.alpha = if (c.layer == 1) 125 else 85

            drawCloudShape(canvas, c.x, c.y, s, cloudCorePaint)
            drawCloudShape(canvas, c.x, c.y - s * 0.06f, s * 0.94f, cloudRimPaint)

            c.x += c.speedX + windBoost
            if (c.x - s * 1.8f > w) {
                c.x = -s * 1.8f
                val maxY = if (scene == WeatherScene.RAIN || scene == WeatherScene.THUNDER || scene == WeatherScene.SNOW) {
                    h * 0.25f
                } else h * 0.78f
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
        val windSlant = if (currentWindSpeed >= 18.0) {
            -((currentWindSpeed - 12.0) * 0.14).toFloat().coerceIn(0f, 5.5f)
        } else 0f

        for (p in precip) {
            val sx = p.speedX + windSlant
            precipPaint.strokeWidth = p.strokeW
            precipPaint.alpha = p.alpha
            canvas.drawLine(p.x, p.y, p.x + sx * 1.8f, p.y + p.lengthOrRadius, precipPaint)
            p.x += sx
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

        val intensity = when (lightningFrames) {
            10, 9 -> 0.85f
            8, 7 -> 0.20f
            6, 5 -> 1.00f
            4 -> 0.60f
            3 -> 0.35f
            2 -> 0.18f
            else -> 0.08f
        }

        skyFlashPaint.color = if (isNightMode) Color.parseColor("#E53935") else Color.parseColor("#CFE8FF")
        skyFlashPaint.alpha = (75 * intensity).toInt()
        canvas.drawRect(0f, 0f, w, h, skyFlashPaint)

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
        boltPath.moveTo(bx, 0f)

        val segments = 7
        val stepY = (h * 0.78f) / segments
        for (i in 1..segments) {
            val nextX = (bx + (Random.nextFloat() - 0.5f) * w * 0.14f).coerceIn(w * 0.08f, w * 0.92f)
            val nextY = i * stepY
            boltPath.lineTo(nextX, nextY)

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
        }
    }

    private fun drawSnow(canvas: Canvas, w: Float, h: Float) {
        val color = if (isNightMode) Color.parseColor("#E53935") else Color.WHITE
        precipPaint.color = color
        val windDrift = if (currentWindSpeed >= 18.0) {
            ((currentWindSpeed - 12.0) * 0.12).toFloat().coerceIn(0f, 5f)
        } else 0f

        for (p in precip) {
            p.phase += if (p.strokeW > 0f) 0.04f else 0.05f
            precipPaint.alpha = p.alpha

            if (p.strokeW == 0f) {
                // Background soft snow disc
                precipPaint.style = Paint.Style.FILL
                canvas.drawCircle(p.x, p.y, p.lengthOrRadius, precipPaint)
            } else {
                // Foreground rotating 6-pointed crystalline snowflake
                val r = p.lengthOrRadius
                precipPaint.style = Paint.Style.STROKE
                precipPaint.strokeWidth = p.strokeW
                for (k in 0 until 3) {
                    val angle = p.phase + (k * 1.0471976f) // 60 degrees in radians
                    val dx = Math.cos(angle.toDouble()).toFloat() * r
                    val dy = Math.sin(angle.toDouble()).toFloat() * r
                    canvas.drawLine(p.x - dx, p.y - dy, p.x + dx, p.y + dy, precipPaint)
                }
                precipPaint.style = Paint.Style.FILL
                canvas.drawCircle(p.x, p.y, r * 0.22f, precipPaint)
            }

            p.x += p.speedX + windDrift + Math.sin(p.phase.toDouble()).toFloat() * 0.6f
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

    private fun drawWindGusts(canvas: Canvas, w: Float, h: Float) {
        windPaint.color = if (isNightMode) Color.parseColor("#FF6E6E") else Color.parseColor("#E0F7FA")
        for (g in windGusts) {
            g.phase += 0.08f
            val centerX = g.x + g.length * 0.5f
            val edgeFade = minOf(centerX / (w * 0.2f), (w - centerX) / (w * 0.2f)).coerceIn(0.15f, 1f)
            windPaint.alpha = (g.alpha * edgeFade).toInt()
            windPaint.strokeWidth = g.strokeW

            val x0 = g.x
            val y0 = g.y + Math.sin(g.phase.toDouble()).toFloat() * g.amp
            val x1 = x0 + g.length * 0.35f
            val y1 = g.y - g.amp
            val x2 = x0 + g.length * 0.70f
            val y2 = g.y + g.amp * 0.8f
            val x3 = x0 + g.length
            val y3 = g.y

            windPath.reset()
            windPath.moveTo(x0, y0)
            windPath.cubicTo(x1, y1, x2, y2, x3, y3)

            if (g.hasSwirl) {
                val curlR = g.amp * 1.4f + 8f
                windPath.cubicTo(
                    x3 + curlR * 0.8f, y3 - curlR * 0.2f,
                    x3 + curlR * 0.6f, y3 - curlR * 1.35f,
                    x3 - curlR * 0.35f, y3 - curlR * 1.15f
                )
            }

            canvas.drawPath(windPath, windPaint)

            g.x += g.speedX
            if (g.x > w + 40f) {
                g.x = -g.length - 40f
                g.y = h * (0.08f + Random.nextFloat() * 0.80f)
            }
        }
    }
}
