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

    // Hidden sticky manual enemy mark across rounds/respawns until full rematch reset
    var isManualMarkMode = false
    var isTargetLockedToMark = false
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
        invalidate()
    }

    fun clearManualMark() {
        markedNormX = null
        markedNormY = null
        isTargetLockedToMark = false
        isManualMarkMode = false
        invalidate()
    }

    fun resetForFullRematch() {
        endBannerText = null
        roundStatusBanner = null
        clearManualMark()
    }

    fun triggerGunFireEffect(endX: Float, endY: Float) {
        if (isManualLocked) return
        muzzleFlashAlpha = 255
        recoilKickY = if (isAiming) 18f else 28f
        recoilBack = if (isAiming) 0.025f else 0.04f
        recoilTilt = if (isAiming) 7f else 12f
        hudKickY = if (isAiming) 2.5f else 4f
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

        // Manual mark stays hidden on screen; only hit marker shows on shot
        if (hitMarkerAlpha > 0) {
            paint.style = Paint.Style.STROKE
            paint.color = if (lastHitWasHeadshot) {
                Color.argb(hitMarkerAlpha, 255, 215, 0)
            } else {
                Color.argb(hitMarkerAlpha, 255, 255, 255)
            }
            paint.strokeWidth = 3.5f
            canvas.drawLine(hitPosX - 18f, hitPosY - 18f, hitPosX + 18f, hitPosY + 18f, paint)
            canvas.drawLine(hitPosX + 18f, hitPosY - 18f, hitPosX - 18f, hitPosY + 18f, paint)

            paint.style = Paint.Style.FILL
            paint.textSize = 20f
            paint.typeface = Typeface.DEFAULT_BOLD
            val dmgTag = if (lastHitWasHeadshot) "-11" else "-6"
            canvas.drawText(dmgTag, hitPosX + 24f, hitPosY - 10f, paint)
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
            reloadDropY = h * 0.14f * curve
            reloadTiltDeg = -22f * curve
            postInvalidateDelayed(16)
        }

        val bobY = if (act.isGameRunning && !act.isRespawning && !act.isReloading) {
            (sin(now / 260.0) * 2.0).toFloat()
        } else 0f

        // Real-life PUBG POV scale: compact, centered, leaves room & sights open
        val aimLiftY = if (isAiming) -h * 0.045f else 0f
        val baseScale = if (isAiming) 0.36f else 0.30f
        val gunH = h * (baseScale - recoilBack).coerceAtLeast(0.22f)
        val gunW = gunH * 0.92f
        val gunLeft = cx - gunW * 0.48f
        val gunTop = h - gunH + 22f - recoilKickY + bobY + aimLiftY + reloadDropY

        pistolBitmap?.let { bmp ->
            canvas.save()
            val pivotX = gunLeft + gunW * 0.50f
            val pivotY = h - 4f
            canvas.rotate(-recoilTilt + reloadTiltDeg, pivotX, pivotY)

            val destRect = RectF(gunLeft, gunTop, gunLeft + gunW, gunTop + gunH)
            canvas.saveLayer(destRect, null)
            canvas.drawBitmap(bmp, null, destRect, null)

            val fadePaint = Paint(Paint.ANTI_ALIAS_FLAG)
            fadePaint.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            fadePaint.shader = LinearGradient(
                0f, gunTop + gunH * 0.88f,
                0f, gunTop + gunH,
                intArrayOf(Color.BLACK, Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(destRect, fadePaint)
            canvas.restore()

            if (muzzleFlashAlpha > 0 && !act.isReloading) {
                val muzzleX = gunLeft + gunW * 0.50f
                val muzzleY = gunTop + gunH * 0.16f
                val flashRadius = 26f * (muzzleFlashAlpha / 255f) + 6f
                val grad = RadialGradient(
                    muzzleX, muzzleY, flashRadius,
                    intArrayOf(
                        Color.argb(muzzleFlashAlpha, 255, 252, 225),
                        Color.argb((muzzleFlashAlpha * 0.5f).toInt(), 255, 175, 55),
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
            val pBarW = 190f
            val pBarH = 8f
            val pLeft = cx - pBarW / 2f
            val pTop = cy + 88f
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(110, 0, 0, 0)
            canvas.drawRoundRect(RectF(pLeft, pTop, pLeft + pBarW, pTop + pBarH), 5f, 5f, paint)
            paint.color = Color.argb(235, 255, 215, 0)
            canvas.drawRoundRect(RectF(pLeft, pTop, pLeft + pBarW * reloadProgress, pTop + pBarH), 5f, 5f, paint)

            paint.textSize = 18f
            val label = "RELOADING..."
            val lw = paint.measureText(label)
            canvas.drawText(label, cx - lw / 2f, pTop - 10f, paint)
        }

        if (recoilKickY > 0f || recoilBack > 0f || recoilTilt > 0f || muzzleFlashAlpha > 0 || hudKickY > 0f) {
            recoilKickY = (recoilKickY - 10f).coerceAtLeast(0f)
            recoilBack = (recoilBack - 0.02f).coerceAtLeast(0f)
            recoilTilt = (recoilTilt - 3.6f).coerceAtLeast(0f)
            hudKickY = (hudKickY - 1.4f).coerceAtLeast(0f)
            postInvalidateDelayed(16)
        }

        // Top score & enemy HP bar (compact pill)
        val scoreText = "${act.myRoundsWon} • 10 •${act.enemyRoundsWon}"
        paint.textSize = 18f
        paint.typeface = Typeface.DEFAULT_BOLD
        val scoreW = paint.measureText(scoreText)
        val pillRect = RectF(cx - scoreW / 2f - 18f, 16f - hudKickY, cx + scoreW / 2f + 18f, 46f - hudKickY)
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(60, 0, 0, 0)
        canvas.drawRoundRect(pillRect, 16f, 16f, paint)
        paint.color = Color.argb(225, 255, 255, 255)
        canvas.drawText(scoreText, cx - scoreW / 2f, 37f - hudKickY, paint)

        val eBarTotalW = w * 0.22f
        val eBarLeft = cx - eBarTotalW / 2f
        val eBarTop = 53f - hudKickY
        paint.color = Color.argb(60, 0, 0, 0)
        canvas.drawRoundRect(RectF(eBarLeft, eBarTop, eBarLeft + eBarTotalW, eBarTop + 6f), 3f, 3f, paint)
        paint.color = Color.argb(210, 255, 70, 70)
        val eFill = eBarTotalW * (act.enemyHealth / 100f).coerceIn(0f, 1f)
        canvas.drawRoundRect(RectF(eBarLeft, eBarTop, eBarLeft + eFill, eBarTop + 
