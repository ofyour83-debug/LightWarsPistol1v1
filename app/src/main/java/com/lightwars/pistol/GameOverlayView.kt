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

    private var lockPulseStartTime = 0L
    private val lockPulseDurationMs = 700L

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

    var roundStatusBanner: String? = null
    var endBannerText: String? = null

    private val fireBtnCenter = PointF()
    private var fireBtnRadius = 72f

    private val aimBtnCenter = PointF()
    private var aimBtnRadius = 58f

    private val reloadBtnRect = RectF()
    private val lockBtnRect = RectF()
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
        lockPulseStartTime = System.currentTimeMillis()
        invalidate()
    }

    fun triggerGunFireEffect(endX: Float, endY: Float) {
        if (isManualLocked) return
        muzzleFlashAlpha = 255
        recoilKickY = if (isAiming) 46f else 68f
        recoilBack = if (isAiming) 0.09f else 0.14f
        recoilTilt = if (isAiming) 12f else 21f
        hudKickY = if (isAiming) 4f else 7f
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

        val elapsedLock = now - lockPulseStartTime
        if (lockPulseStartTime > 0L && elapsedLock in 0..lockPulseDurationMs && act.isGameRunning) {
            val progress = elapsedLock.toFloat() / lockPulseDurationMs.toFloat()
            val alpha = ((1f - progress) * 255f).toInt().coerceIn(0, 255)

            val tx = ((act.smoothLeft + act.smoothRight) / 2f) * w
            val ty = ((act.smoothTop + act.smoothBottom) / 2f) * h
            val baseR = max((act.smoothRight - act.smoothLeft) * w, (act.smoothBottom - act.smoothTop) * h) * 0.52f
            val animatedR = baseR * (1.28f - 0.28f * progress)

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 4.5f
            paint.color = Color.argb(alpha, 255, 65, 65)
            canvas.drawCircle(tx, ty, animatedR, paint)

            paint.style = Paint.Style.FILL
            paint.textSize = 22f
            paint.typeface = Typeface.DEFAULT_BOLD
            canvas.drawText("LOCKED", tx - 42f, ty - animatedR - 12f, paint)

            postInvalidateDelayed(16)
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
            reloadDropY = h * 0.24f * curve
            reloadTiltDeg = -28f * curve
            postInvalidateDelayed(16)
        }

        val bobY = if (act.isGameRunning && !act.isRespawning && !act.isReloading) {
            (sin(now / 240.0) * 3.5).toFloat()
        } else 0f

        val aimLiftY = if (isAiming) -h * 0.08f else 0f
        val baseScale = if (isAiming) 1.04f else 0.94f
        val gunH = h * (baseScale - recoilBack).coerceAtLeast(0.68f)
        val gunW = gunH * 1.38f
        val gunLeft = cx - gunW * 0.50f
        val gunTop = h - gunH + 16f - recoilKickY + bobY + aimLiftY + reloadDropY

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
                0f, gunTop + gunH * 0.84f,
                0f, gunTop + gunH,
                intArrayOf(Color.BLACK, Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(destRect, fadePaint)
            canvas.restore()

            if (muzzleFlashAlpha > 0 && !act.isReloading) {
                val muzzleX = gunLeft + gunW * 0.49f
                val muzzleY = gunTop + gunH * 0.13f
                val flashRadius = 46f * (muzzleFlashAlpha / 255f) + 14f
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
        canvas.drawRoundRect(RectF(leftBarX, barTop, leftBarX + barW, barBottom), 3f, 3f, paint)
        val myHpFrac = (act.myHealth / 100f).coerceIn(0f, 1f)
        paint.color = Color.argb(235, 255, 255, 255)
        canvas.drawRoundRect(
            RectF(leftBarX, barBottom - totalBarH * myHpFrac, leftBarX + barW, barBottom),
            3f, 3f, paint
        )
        paint.textSize = 20f
        paint.color = Color.argb(225, 255, 255, 255)
        canvas.drawText("${act.myHealth}", leftBarX - 10f, barTop - 14f, paint)

        val rightBarX = w - 42f
        val segCount = act.maxAmmo.coerceAtLeast(1)
        val segGap = 5f
        val segH = ((totalBarH - segGap * (segCount - 1)) / segCount).coerceAtLeast(4f)
        val ammoCount = if (act.isReloading) 0 else act.ammo.coerceIn(0, segCount)
        for (i in 0 until segCount) {
            val segBottom = barBottom - i * (segH + segGap)
            val segTop = segBottom - segH
            paint.color = if (i < ammoCount) {
                Color.argb(235, 255, 255, 255)
            } else {
                Color.argb(55, 255, 255, 255)
            }
            canvas.drawRect(rightBarX, segTop, rightBarX + 11f, segBottom, paint)
        }
        paint.textSize = 21f
        paint.color = if (act.isReloading) Color.YELLOW else Color.argb(230, 255, 255, 255)
        val ammoLabel = if (act.isReloading) "..." else "${act.ammo}"
        canvas.drawText(ammoLabel, rightBarX - 6f, barTop - 14f, paint)

        aimBtnRadius = min(w, h) * 0.082f
        aimBtnCenter.set(aimBtnRadius + 44f, h - aimBtnRadius - 40f)
        paint.style = Paint.Style.FILL
        paint.color = if (isAiming) Color.argb(95, 255, 255, 255) else Color.argb(35, 0, 0, 0)
        canvas.drawCircle(aimBtnCenter.x, aimBtnCenter.y, aimBtnRadius, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.5f
        paint.color = Color.argb(195, 255, 255, 255)
        canvas.drawCircle(aimBtnCenter.x, aimBtnCenter.y, aimBtnRadius, paint)
        paint.style = Paint.Style.FILL
        paint.textSize = 20f
        paint.color = Color.argb(230, 255, 255, 255)
        val aimTw = paint.measureText("AIM")
        canvas.drawText("AIM", aimBtnCenter.x - aimTw / 2f, aimBtnCenter.y + 7f, paint)

        fireBtnRadius = min(w, h) * 0.102f
        fireBtnCenter.set(w - fireBtnRadius - 44f, h - fireBtnRadius - 40f)
        paint.style = Paint.Style.FILL
        paint.color = when {
            isManualLocked -> Color.argb(95, 255, 70, 70)
            act.isReloading -> Color.argb(75, 255, 200, 50)
            else -> Color.argb(42, 0, 0, 0)
        }
        canvas.drawCircle(fireBtnCenter.x, fireBtnCenter.y, fireBtnRadius, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3f
        paint.color = if (isManualLocked) Color.argb(240, 255, 90, 90) else Color.argb(220, 255, 255, 255)
        canvas.drawCircle(fireBtnCenter.x, fireBtnCenter.y, fireBtnRadius, paint)
        paint.style = Paint.Style.FILL
        paint.textSize = 23f
        paint.color = Color.argb(240, 255, 255, 255)
        val fireLabel = when {
            isManualLocked -> "LOCKED"
            act.isReloading -> "RELOAD"
            else -> "FIRE"
        }
        val fireTw = paint.measureText(fireLabel)
        canvas.drawText(fireLabel, fireBtnCenter.x - fireTw / 2f, fireBtnCenter.y + 8f, paint)

        val rW = 104f
        val rH = 38f
        reloadBtnRect.set(
            fireBtnCenter.x - rW / 2f,
            fireBtnCenter.y - fireBtnRadius - rH - 16f,
            fireBtnCenter.x + rW / 2f,
            fireBtnCenter.y - fireBtnRadius - 16f
        )
        paint.style = Paint.Style.FILL
        paint.color = if (act.isReloading) Color.argb(120, 255, 190, 0) else Color.argb(55, 0, 0, 0)
        canvas.drawRoundRect(reloadBtnRect, 18f, 18f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = Color.argb(170, 255, 255, 255)
        canvas.drawRoundRect(reloadBtnRect, 18f, 18f, paint)
        paint.style = Paint.Style.FILL
        paint.textSize = 17f
        val relLabel = if (act.isReloading) "RELOADING" else "RELOAD"
        val relTw = paint.measureText(relLabel)
        canvas.drawText(relLabel, reloadBtnRect.centerX() - relTw / 2f, reloadBtnRect.centerY() + 6f, paint)

        lockBtnRect.set(
            aimBtnCenter.x - rW / 2f,
            aimBtnCenter.y - aimBtnRadius - rH - 16f,
            aimBtnCenter.x + rW / 2f,
            aimBtnCenter.y - aimBtnRadius - 16f
        )
        paint.style = Paint.Style.FILL
        paint.color = if (isManualLocked) Color.argb(120, 220, 50, 50) else Color.argb(55, 0, 0, 0)
        canvas.drawRoundRect(lockBtnRect, 18f, 18f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = Color.argb(190, 255, 255, 255)
        canvas.drawRoundRect(lockBtnRect, 18f, 18f, paint)
        paint.style = Paint.Style.FILL
        paint.textSize = 17f
        val lockLabel = if (isManualLocked) "UNLOCK" else "LOCK"
        val lockTw = paint.measureText(lockLabel)
        canvas.drawText(lockLabel, lockBtnRect.centerX() - lockTw / 2f, lockBtnRect.centerY() + 6f, paint)

        if (damageFlashAlpha > 0) {
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(damageFlashAlpha, 255, 0, 0)
            canvas.drawRect(0f, 0f, w, h, paint)
            damageFlashAlpha = (damageFlashAlpha - 22).coerceAtLeast(0)
            postInvalidateDelayed(16)
        }

        if (act.isRespawning && roundStatusBanner != null) {
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(175, 10, 15, 25)
            canvas.drawRect(0f, 0f, w, h, paint)

            paint.color = if (roundStatusBanner!!.contains("WON")) Color.GREEN else Color.RED
            paint.textSize = 52f
            val bannerW = paint.measureText(roundStatusBanner!!)
            canvas.drawText(roundStatusBanner!!, cx - bannerW / 2f, cy - 25f, paint)

            paint.color = Color.YELLOW
            paint.textSize = 36f
            val respText = "RESPAWNING IN ${act.respawnCountdown}..."
            val respW = paint.measureText(respText)
            canvas.drawText(respText, cx - respW / 2f, cy + 40f, paint)
        }

        endBannerText?.let { banner ->
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(225, 10, 15, 25)
            canvas.drawRect(0f, 0f, w, h, paint)

            paint.color = if (banner.contains("VICTORY")) Color.CYAN else Color.RED
            paint.textSize = 48f
            val bW = paint.measureText(banner)
            canvas.drawText(banner, cx - bW / 2f, cy - 30f, paint)

            rematchBtnRect.set(cx - 160f, cy + 25f, cx + 160f, cy + 115f)
            paint.color = Color.GREEN
            canvas.drawRoundRect(rematchBtnRect, 22f, 22f, paint)
            paint.color = Color.BLACK
            paint.textSize = 32f
            canvas.drawText("PLAY AGAIN", rematchBtnRect.centerX() - 95f, rematchBtnRect.centerY() + 10f, paint)
        }
    }

    private fun isInsideCircle(x: Float, y: Float, center: PointF, radius: Float): Boolean {
        val dx = x - center.x
        val dy = y - center.y
        return dx * dx + dy * dy <= radius * radius
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val act = context as? MainActivity ?: return false
        if (event.action == MotionEvent.ACTION_DOWN) {
            val x = event.x
            val y = event.y
            if (endBannerText != null && rematchBtnRect.contains(x, y)) {
                act.onRematchClicked()
                return true
            }
            if (lockBtnRect.contains(x, y)) {
                isManualLocked = !isManualLocked
                invalidate()
                return true
            }
            if (isInsideCircle(x, y, fireBtnCenter, fireBtnRadius)) {
                if (!isManualLocked) {
                    act.onFireClicked()
                }
                return true
            }
            if (isInsideCircle(x, y, aimBtnCenter, aimBtnRadius)) {
                isAiming = !isAiming
                invalidate()
                return true
            }
            if (reloadBtnRect.contains(x, y)) {
                act.onReloadClicked()
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
