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

    // Manual enemy mark (works before match start too; no auto-lock)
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
        // Manual marking only; no auto lock pulse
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
        recoilKickY = if (isAiming) 24f else 36f
        recoilBack = if (isAiming) 0.035f else 0.055f
        recoilTilt = if (isAiming) 9f else 15f
        hudKickY = if (isAiming) 3f else 5f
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

        // Manual enemy mark reticle (visible before & during match)
        val mx = markedNormX
        val my = markedNormY
        if (mx != null && my != null) {
            val tx = mx * w
            val ty = my * h
            val r = 32f

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3.5f
            paint.color = Color.argb(240, 255, 65, 65)
            canvas.drawCircle(tx, ty, r, paint)

            val diamond = Path().apply {
                moveTo(tx, ty - r - 10f)
                lineTo(tx + 9f, ty - r + 1f)
                lineTo(tx, ty - r + 12f)
                lineTo(tx - 9f, ty - r + 1f)
                close()
            }
            paint.style = Paint.Style.FILL
            canvas.drawPath(diamond, paint)

            paint.textSize = 17f
            paint.typeface = Typeface.DEFAULT_BOLD
            val tag = "MARKED"
            val tw = paint.measureText(tag)
            canvas.drawText(tag, tx - tw / 2f, ty + r + 20f, paint)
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
            reloadDropY = h * 0.16f * curve
            reloadTiltDeg = -24f * curve
            postInvalidateDelayed(16)
        }

        val bobY = if (act.isGameRunning && !act.isRespawning && !act.isReloading) {
            (sin(now / 240.0) * 2.5).toFloat()
        } else 0f

        // Munasib POV scale so camera/room stays clearly visible
        val aimLiftY = if (isAiming) -h * 0.03f else 0f
        val baseScale = if (isAiming) 0.45f else 0.38f
        val gunH = h * (baseScale - recoilBack).coerceAtLeast(0.28f)
        val gunW = gunH * 1.02f
        val gunLeft = cx - gunW * 0.50f
        val gunTop = h - gunH + 16f - recoilKickY + bobY + aimLiftY + reloadDropY

        pistolBitmap?.let { bmp ->
            canvas.save()
            val pivotX = gunLeft + gunW * 0.52f
            val pivotY = h - 6f
            canvas.rotate(-recoilTilt + reloadTiltDeg, pivotX, pivotY)

            val destRect = RectF(gunLeft, gunTop, gunLeft + gunW, gunTop + gunH)
            canvas.saveLayer(destRect, null)
            canvas.drawBitmap(bmp, null, destRect, null)

            val fadePaint = Paint(Paint.ANTI_ALIAS_FLAG)
            fadePaint.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            fadePaint.shader = LinearGradient(
                0f, gunTop + gunH * 0.92f,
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
                val flashRadius = 32f * (muzzleFlashAlpha / 255f) + 8f
                val grad = RadialGradient(
                    muzzleX, muzzleY, flashRadius,
                    intArrayOf(
                        Color.argb(muzzleFlashAlpha, 255, 252, 225),
                        Color.argb((muzzleFlashAlpha * 0.55f).toInt(), 255, 170, 50),
                        Color.TRANSPARENT
                    ),
                    floatArrayOf(0f, 0.55f, 1f),
