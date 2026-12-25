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
        val scoreText = "${act.myRoundsWon} • 10 • ${act.enemyRoundsWon}"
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
        canvas.drawRoundRect(RectF(eBarLeft, eBarTop, eBarLeft + eFill, eBarTop + 6f), 3f, 3f, paint)

        // Left thin HP bar (reference-style)
        val leftBarX = 32f
        val barTop = h * 0.26f
        val barBottom = h * 0.62f
        val barW = 4f
        val totalBarH = barBottom - barTop
        paint.color = Color.argb(70, 255, 255, 255)
        canvas.drawRoundRect(RectF(leftBarX, barTop, leftBarX + barW, barBottom), 2f, 2f, paint)
        val myHpFrac = (act.myHealth / 100f).coerceIn(0f, 1f)
        paint.color = Color.argb(235, 255, 255, 255)
        canvas.drawRoundRect(
            RectF(leftBarX, barBottom - totalBarH * myHpFrac, leftBarX + barW, barBottom),
            2f, 2f, paint
        )
        paint.textSize = 17f
        paint.color = Color.argb(220, 255, 255, 255)
        canvas.drawText("${act.myHealth}", leftBarX - 10f, barTop - 12f, paint)

        // Right segmented ammo bar (reference-style)
        val rightBarX = w - 38f
        val segCount = act.maxAmmo.coerceAtLeast(1)
        val segGap = 4f
        val segH = ((totalBarH - segGap * (segCount - 1)) / segCount).coerceAtLeast(3f)
        val ammoCount = if (act.isReloading) 0 else act.ammo.coerceIn(0, segCount)
        for (i in 0 until segCount) {
            val segBottom = barBottom - i * (segH + segGap)
            val segTop = segBottom - segH
            paint.color = if (i < ammoCount) {
                Color.argb(230, 255, 255, 255)
            } else {
                Color.argb(45, 255, 255, 255)
            }
            canvas.drawRect(rightBarX, segTop, rightBarX + 8f, segBottom, paint)
        }
        paint.textSize = 17f
        paint.color = if (act.isReloading) Color.YELLOW else Color.argb(225, 255, 255, 255)
        val ammoLabel = if (act.isReloading) "..." else "${act.ammo}"
        canvas.drawText(ammoLabel, rightBarX - 6f, barTop - 12f, paint)

        // AIM button (bottom-left circle)
        aimBtnRadius = min(w, h) * 0.072f
        aimBtnCenter.set(aimBtnRadius + 40f, h - aimBtnRadius - 42f)
        paint.style = Paint.Style.FILL
        paint.color = if (isAiming) Color.argb(85, 255, 255, 255) else Color.argb(32, 0, 0, 0)
        canvas.drawCircle(aimBtnCenter.x, aimBtnCenter.y, aimBtnRadius, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = Color.argb(190, 255, 255, 255)
        canvas.drawCircle(aimBtnCenter.x, aimBtnCenter.y, aimBtnRadius, paint)
        paint.style = Paint.Style.FILL
        paint.textSize = 17f
        paint.color = Color.argb(235, 255, 255, 255)
        val aimTw = paint.measureText("AIM")
        canvas.drawText("AIM", aimBtnCenter.x - aimTw / 2f, aimBtnCenter.y + 6f, paint)

        // FIRE button (bottom-right circle)
        fireBtnRadius = min(w, h) * 0.092f
        fireBtnCenter.set(w - fireBtnRadius - 40f, h - fireBtnRadius - 42f)
        paint.style = Paint.Style.FILL
        paint.color = when {
            isManualLocked -> Color.argb(85, 255, 70, 70)
            act.isReloading -> Color.argb(65, 255, 200, 50)
            else -> Color.argb(36, 0, 0, 0)
        }
        canvas.drawCircle(fireBtnCenter.x, fireBtnCenter.y, fireBtnRadius, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.4f
        paint.color = if (isManualLocked) Color.argb(230, 255, 90, 90) else Color.argb(210, 255, 255, 255)
        canvas.drawCircle(fireBtnCenter.x, fireBtnCenter.y, fireBtnRadius, paint)
        paint.style = Paint.Style.FILL
        paint.textSize = 20f
        paint.color = Color.argb(240, 255, 255, 255)
        val fireLabel = when {
            isManualLocked -> "LOCKED"
            act.isReloading -> "RELOAD"
            else -> "FIRE"
        }
        val fireTw = paint.measureText(fireLabel)
        canvas.drawText(fireLabel, fireBtnCenter.x - fireTw / 2f, fireBtnCenter.y + 7f, paint)

        // RELOAD button
        val rW = 92f
        val rH = 34f
        reloadBtnRect.set(
            fireBtnCenter.x - rW / 2f,
            fireBtnCenter.y - fireBtnRadius - rH - 14f,
            fireBtnCenter.x + rW / 2f,
            fireBtnCenter.y - fireBtnRadius - 14f
        )
        paint.style = Paint.Style.FILL
        paint.color = if (act.isReloading) Color.argb(110, 255, 190, 0) else Color.argb(45, 0, 0, 0)
        canvas.drawRoundRect(reloadBtnRect, 16f, 16f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.6f
        paint.color = Color.argb(175, 255, 255, 255)
        canvas.drawRoundRect(reloadBtnRect, 16f, 16f, paint)
        paint.style = Paint.Style.FILL
        paint.textSize = 15f
        val relLabel = if (act.isReloading) "RELOADING" else "RELOAD"
        val relTw = paint.measureText(relLabel)
        canvas.drawText(relLabel, reloadBtnRect.centerX() - relTw / 2f, reloadBtnRect.centerY() + 5f, paint)

        // LOCK button
        lockBtnRect.set(
            aimBtnCenter.x - rW / 2f,
            aimBtnCenter.y - aimBtnRadius - rH - 14f,
            aimBtnCenter.x + rW / 2f,
            aimBtnCenter.y - aimBtnRadius - 14f
        )
        paint.style = Paint.Style.FILL
        paint.color = if (isManualLocked) Color.argb(110, 220, 50, 50) else Color.argb(45, 0, 0, 0)
        canvas.drawRoundRect(lockBtnRect, 16f, 16f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.6f
        paint.color = Color.argb(185, 255, 255, 255)
        canvas.drawRoundRect(lockBtnRect, 16f, 16f, paint)
        paint.style = Paint.Style.FILL
        paint.textSize = 15f
        val lockLabel = if (isManualLocked) "UNLOCK" else "LOCK"
        val lockTw = paint.measureText(lockLabel)
        canvas.drawText(lockLabel, lockBtnRect.centerX() - lockTw / 2f, lockBtnRect.centerY() + 5f, paint)

        // MARK toggle button (top-left, compact; shows TAP ENEMY only while picking)
        markBtnRect.set(24f, 18f, 126f, 50f)
        paint.style = Paint.Style.FILL
        paint.color = if (isManualMarkMode) Color.argb(185, 255, 170, 0) else Color.argb(55, 0, 0, 0)
        canvas.drawRoundRect(markBtnRect, 14f, 14f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.6f
        paint.color = Color.argb(200, 255, 255, 255)
        canvas.drawRoundRect(markBtnRect, 14f, 14f, paint)
        paint.style = Paint.Style.FILL
        paint.textSize = 14f
        val mLabel = if (isManualMarkMode) "TAP ENEMY" else "MARK"
        val mTw = paint.measureText(mLabel)
        canvas.drawText(mLabel, markBtnRect.centerX() - mTw / 2f, markBtnRect.centerY() + 5f, paint)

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
            paint.style = Paint.Style.FILL
            paint.color = Color.GREEN
            canvas.drawRoundRect(rematchBtnRect, 22f, 22f, paint)
            paint.color = Color.BLACK
            paint.textSize = 32f
            val pTw = paint.measureText("PLAY AGAIN")
            canvas.drawText("PLAY AGAIN", rematchBtnRect.centerX() - pTw / 2f, rematchBtnRect.centerY() + 10f, paint)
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
            val w = width.toFloat().coerceAtLeast(1f)
            val h = height.toFloat().coerceAtLeast(1f)

            if (endBannerText != null && rematchBtnRect.contains(x, y)) {
                resetForFullRematch()
                act.onRematchClicked()
                return true
            }
            if (markBtnRect.contains(x, y)) {
                isManualMarkMode = !isManualMarkMode
                invalidate()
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

            if (isManualMarkMode) {
                markedNormX = (x / w).coerceIn(0f, 1f)
                markedNormY = (y / h).coerceIn(0f, 1f)
                isTargetLockedToMark = true
                isManualMarkMode = false
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
