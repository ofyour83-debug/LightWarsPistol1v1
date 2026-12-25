package com.lightwars.pistol

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class GameOverlayView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pistolBitmap: Bitmap? = loadPistolBitmap()

    private var muzzleFlashAlpha = 0

    private var hitMarkerAlpha = 0
    private var hitPosX = 0f
    private var hitPosY = 0f
    private var lastHitWasHeadshot = false

    private var damageFlashAlpha = 0

    private var recoilKickY = 0f
    private var recoilBack = 0f
    private var recoilTilt = 0f
    private var hudKickY = 0f

    private var reloadStartTime = 0L
    private var reloadDurationMs = 1250L
    private var isReloadAnimActive = false

    private var isAiming = false
    var isManualLocked = false

    // Manual enemy mark state (no auto-lock)
    var isManualMarkMode = false
    var markedNormX: Float? = null
    var markedNormY: Float? = null

    var roundStatusBanner: String? = null
    var endBannerText: String? = null

    private val fireBtnCenter = PointF()
    private var fireBtnRadius = 72f

    private val aimBtnCenter = PointF()
    private var aimBtnRadius = 58f

    private val reloadBtnRect = RectF()
    private val lockBtnRect = RectF()
    private val markBtnRect = RectF()
    private val clearMarkBtnRect = RectF()
    private val rematchBtnRect = RectF()

    private fun loadPistolBitmap(): Bitmap? {
        val resId = resources.getIdentifier("pistol_ads", "drawable", context.packageName)
        val raw = if (resId != 0) {
            BitmapFactory.decodeResource(resources, resId)
        } else {
            @Suppress("DEPRECATION")
            val fallbackId = resources.getIdentifier("image_a55cb443", "drawable", context.packageName)
            if (fallbackId != 0) BitmapFactory.decodeResource(resources, fallbackId) else null
        } ?: return null

        return removeGreenScreenIfPresent(raw)
    }

    private fun removeGreenScreenIfPresent(src: Bitmap): Bitmap {
        val argb = src.copy(Bitmap.Config.ARGB_8888, true)
        val w = argb.width
        val h = argb.height
        val pixels = IntArray(w * h)
        argb.getPixels(pixels, 0, w, 0, 0, w, h)

        var greenCount = 0
        val sampleStep = max(1, (w * h) / 2000)
        var sampled = 0
        for (i in pixels.indices step sampleStep) {
            val c = pixels[i]
            val r = Color.red(c)
            val g = Color.green(c)
            val b = Color.blue(c)
            sampled++
            if (g - r > 45 && g - b > 45 && g > 90) greenCount++
        }

        if (sampled == 0 || greenCount.toFloat() / sampled < 0.08f) {
            return argb
        }

        for (i in pixels.indices) {
            val c = pixels[i]
            val r = Color.red(c)
            val g = Color.green(c)
            val b = Color.blue(c)
            val diff = g - max(r, b)
            if (diff > 55 && g > 85) {
                pixels[i] = Color.TRANSPARENT
            } else if (diff > 20 && g > 70) {
                val alpha = ((1f - (diff - 20f) / 35f) * 255f).toInt().coerceIn(0, 255)
                pixels[i] = Color.argb(alpha, r, min(g, max(r, b)), b)
            }
        }
        argb.setPixels(pixels, 0, w, 0, 0, w, h)
        return argb
    }

    fun triggerMatchStartLockPulse() {
        // Intentional no-op: enemy marking is strictly manual
        invalidate()
    }

    fun clearManualMark() {
        markedNormX = null
        markedNormY = null
        invalidate()
    }

    fun triggerGunFireEffect(endX: Float, endY: Float) {
        if (isManualLocked) return
        muzzleFlashAlpha = 255
        recoilKickY = if (isAiming) 32f else 48f
        recoilBack = if (isAiming) 0.05f else 0.08f
        recoilTilt = if (isAiming) 10f else 17f
        hudKickY = if (isAiming) 4f else 6f
        invalidate()
    }

    fun triggerReloadAnimation(durationMs: Long = 1250L) {
        reloadStartTime = System.currentTimeMillis()
        reloadDurationMs = durationMs.coerceAtLeast(300L)
        isReloadAnimActive = true
        invalidate()
    }

    fun triggerHitMarker(x: Float, y: Float, isHeadshot: Boolean) {
        hitMarkerAlpha = 255
        hitPosX = x
        hitPosY = y
        lastHitWasHeadshot = isHeadshot
        invalidate()
    }

    fun triggerDamageFlash() {
        damageFlashAlpha = 165
        invalidate()
    }

    fun showEndResult(text: String) {
        endBannerText = text
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val act = context as? MainActivity ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h / 2f

        val now = System.currentTimeMillis()
        if (act.isReloading && !isReloadAnimActive) {
            triggerReloadAnimation(1250L)
        } else if (!act.isReloading) {
            isReloadAnimActive = false
        }

        // Manual enemy marker reticle (only when user marks)
        val mx = markedNormX
        val my = markedNormY
        if (mx != null && my != null) {
            val tx = mx * w
            val ty = my * h
            val r = 34f

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3.5f
            paint.color = Color.argb(235, 255, 65, 65)
            canvas.drawCircle(tx, ty, r, paint)

            val path = Path().apply {
                moveTo(tx, ty - r - 10f)
                lineTo(tx + 9f, ty - r + 1f)
                lineTo(tx, ty - r + 12f)
                lineTo(tx - 9f, ty - r + 1f)
                close()
            }
            paint.style = Paint.Style.FILL
            canvas.drawPath(path, paint)

            paint.textSize = 18f
            paint.typeface = Typeface.DEFAULT_BOLD
            val tag = "MARKED"
            val tw = paint.measureText(tag)
            canvas.drawText(tag, tx - tw / 2f, ty + r + 22f, paint)
        }

        if (hitMarkerAlpha > 0) {
            paint.style = Paint.Style.STROKE
            paint.color = if (lastHitWasHeadshot) {
                Color.argb(hitMarkerAlpha, 255, 215, 0)
            } else {
                Color.argb(hitMarkerAlpha, 255, 255, 255)
            }
            paint.strokeWidth = 4f
            canvas.drawLine(hitPosX - 20f, hitPosY - 20f, hitPosX + 20f, hitPosY + 20f, paint)
            canvas.drawLine(hitPosX + 20f, hitPosY - 20f, hitPosX - 20f, hitPosY + 20f, paint)

            paint.style = Paint.Style.FILL
            paint.textSize = 22f
            paint.typeface = Typeface.DEFAULT_BOLD
            val dmgTag = if (lastHitWasHeadshot) "-11" else "-6"
            canvas.drawText(dmgTag, hitPosX + 26f, hitPosY - 12f, paint)
            hitMarkerAlpha = (hitMarkerAlpha - 24).coerceAtLeast(0)
            postInvalidateDelayed(16)
        }

        var reloadDropY = 0f
        var reloadTiltDeg = 0f
        var reloadProgress = 0f
        if (isReloadAnimActive && act.isReloading) {
            reloadProgress = ((now - reloadStartTime).toFloat() / reloadDurationMs.toFloat()).coerceIn(0f, 1f)
            val curve = when {
                reloadProgress < 0.25f -> reloadProgress / 0.25f
                reloadProgress < 0.72f -> 1f
                else -> 1f - ((reloadProgress - 0.72f) / 0.28f)
            }.coerceIn(0f, 1f)
            reloadDropY = h * 0.20f * curve
            reloadTiltDeg = -26f * curve
            postInvalidateDelayed(16)
        }

        val bobY = if (act.isGameRunning && !act.isRespawning && !act.isReloading) {
            (sin(now / 240.0) * 3.0).toFloat()
        } else 0f

        val aimLiftY = if (isAiming) -h * 0.04f else 0f
        val baseScale = if (isAiming) 0.62f else 0.54f
        val gunH = h * (baseScale - recoilBack).coerceAtLeast(0.40f)
        val gunW = gunH * 1.05f
        val gunLeft = cx - gunW * 0.50f
        val gunTop = h - gunH + 24f - recoilKickY + bobY + aimLiftY + reloadDropY

        pistolBitmap?.let { bmp ->
            canvas.save()
            val pivotX = gunLeft + gunW * 0.52f
            val pivotY = h - 8f
            canvas.rotate(-recoilTilt + reloadTiltDeg, pivotX, pivotY)

            val destRect = RectF(gunLeft, gunTop, gunLeft + gunW, gunTop + gunH)
            canvas.saveLayer(destRect, null)
            canvas.drawBitmap(bmp, null, destRect, null)

            val fadePaint = Paint(Paint.ANTI_ALIAS_FLAG)
            fadePaint.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            fadePaint.shader = LinearGradient(
                0f, gunTop + gunH * 0.90f,
                0f, gunTop + gunH,
                intArrayOf(Color.BLACK, Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(destRect, fadePaint)
            canvas.restore()

            if (muzzleFlashAlpha > 0 && !act.isReloading) {
                val muzzleX = gunLeft + gunW * 0.49f
                val muzzleY = gunTop + gunH * 0.14f
                val flashRadius = 38f * (muzzleFlashAlpha / 255f) + 10f
                val grad = RadialGradient(
                    muzzleX, muzzleY, flashRadius,
                    intArrayOf(
                        Color.argb(muzzleFlashAlpha, 255, 252, 225),
                        Color.argb((muzzleFlashAlpha * 0.55f).toInt(), 255, 170, 50),
                        Color.TRANSPARENT
                    ),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP
                )
                paint.style = Paint.Style.FILL
                paint.shader = grad
                canvas.drawCircle(muzzleX, muzzleY, flashRadius, paint)
                paint.shader = null
                muzzleFlashAlpha = (muzzleFlashAlpha - 85).coerceAtLeast(0)
            }
            canvas.restore()
        }

        if (isReloadAnimActive && act.isReloading) {
            val pBarW = 220f
            val pBarH = 10f
            val pLeft = cx - pBarW / 2f
            val pTop = cy + 95f
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(130, 0, 0, 0)
            canvas.drawRoundRect(RectF(pLeft, pTop, pLeft + pBarW, pTop + pBarH), 6f, 6f, paint)
            paint.color = Color.argb(240, 255, 215, 0)
            canvas.drawRoundRect(RectF(pLeft, pTop, pLeft + pBarW * reloadProgress, pTop + pBarH), 6f, 6f, paint)

            paint.textSize = 20f
            val label = "RELOADING..."
            val lw = paint.measureText(label)
            canvas.drawText(label, cx - lw / 2f, pTop - 10f, paint)
        }

        if (recoilKickY > 0f || recoilBack > 0f || recoilTilt > 0f || muzzleFlashAlpha > 0 || hudKickY > 0f) {
            recoilKickY = (recoilKickY - 10.5f).coerceAtLeast(0f)
            recoilBack = (recoilBack - 0.022f).coerceAtLeast(0f)
            recoilTilt = (recoilTilt - 3.8f).coerceAtLeast(0f)
            hudKickY = (hudKickY - 1.5f).coerceAtLeast(0f)
            postInvalidateDelayed(16)
        }

        val scoreText = "${act.myRoundsWon}  •  10 ROUNDS  •  ${act.enemyRoundsWon}"
        paint.textSize = 21f
        paint.typeface = Typeface.DEFAULT_BOLD
        val scoreW = paint.measureText(scoreText)
        val pillRect = RectF(cx - scoreW / 2f - 22f, 16f - hudKickY, cx + scoreW / 2f + 22f, 52f - hudKickY)
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(72, 0, 0, 0)
        canvas.drawRoundRect(pillRect, 18f, 18f, paint)
        paint.color = Color.argb(230, 255, 255, 255)
        canvas.drawText(scoreText, cx - scoreW / 2f, 41f - hudKickY, paint)

        val eBarTotalW = w * 0.24f
        val eBarLeft = cx - eBarTotalW / 2f
        val eBarTop = 60f - hudKickY
        paint.color = Color.argb(70, 0, 0, 0)
        canvas.drawRoundRect(RectF(eBarLeft, eBarTop, eBarLeft + eBarTotalW, eBarTop + 7f), 4f, 4f, paint)
        paint.color = Color.argb(215, 255, 70, 70)
        val eFill = eBarTotalW * (act.enemyHealth / 100f).coerceIn(0f, 1f)
        canvas.drawRoundRect(RectF(eBarLeft, eBarTop, eBarLeft + eFill, eBarTop + 7f), 4f, 4f, paint)

        val leftBarX = 34f
        val barTop = h * 0.22f
        val barBottom = h * 0.63f
        val barW = 5f
        val totalBarH = barBottom - barTop
        paint.color = Color.argb(75, 255, 255, 255)
        canvas.drawRoundRect(RectF(leftBarX, barTop, leftBarX + barW, barBottom), 3
