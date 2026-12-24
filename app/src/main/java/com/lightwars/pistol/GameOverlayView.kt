package com.lightwars.pistol

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import kotlin.math.max
import kotlin.math.sin

class GameOverlayView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pistolBitmap: Bitmap? = BitmapFactory.decodeResource(resources, R.drawable.image_a55cb443)

    private var lockPulseStartTime = 0L
    private val lockPulseDurationMs = 700L

    private var fireSparkAlpha = 0
    private var shotEndX = 0f
    private var shotEndY = 0f

    private var hitMarkerAlpha = 0
    private var hitPosX = 0f
    private var hitPosY = 0f
    private var lastHitWasHeadshot = false

    private var damageFlashAlpha = 0

    private var recoilY = 0f
    private var recoilX = 0f
    private var recoilAngle = 0f
    private var screenShakeY = 0f

    var roundStatusBanner: String? = null
    var endBannerText: String? = null

    private val fireBtnRect = RectF()
    private val reloadBtnRect = RectF()
    private val rematchBtnRect = RectF()

    fun triggerMatchStartLockPulse() {
        lockPulseStartTime = System.currentTimeMillis()
        invalidate()
    }

    fun triggerGunFireEffect(endX: Float, endY: Float) {
        fireSparkAlpha = 255
        shotEndX = endX
        shotEndY = endY
        recoilY = 85f
        recoilX = 38f
        recoilAngle = 18f
        screenShakeY = 14f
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
        damageFlashAlpha = 180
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

        if (screenShakeY > 0f) {
            canvas.save()
            canvas.translate(0f, -screenShakeY)
            screenShakeY = (screenShakeY - 3.5f).coerceAtLeast(0f)
        } else {
            canvas.save()
        }

        val elapsedLock = System.currentTimeMillis() - lockPulseStartTime
        if (lockPulseStartTime > 0L && elapsedLock in 0..lockPulseDurationMs && act.isGameRunning) {
            val progress = elapsedLock.toFloat() / lockPulseDurationMs.toFloat()
            val alpha = ((1f - progress) * 255f).toInt().coerceIn(0, 255)

            val tx = ((act.smoothLeft + act.smoothRight) / 2f) * w
            val ty = ((act.smoothTop + act.smoothBottom) / 2f) * h
            val baseR = max((act.smoothRight - act.smoothLeft) * w, (act.smoothBottom - act.smoothTop) * h) * 0.52f
            val animatedR = baseR * (1.28f - 0.28f * progress)

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 6f
            paint.color = Color.argb(alpha, 255, 35, 35)
            canvas.drawCircle(tx, ty, animatedR, paint)

            paint.style = Paint.Style.FILL
            paint.textSize = 26f
            paint.typeface = Typeface.DEFAULT_BOLD
            canvas.drawText("ENEMY LOCKED", tx - 92f, ty - animatedR - 14f, paint)

            postInvalidateDelayed(16)
        }

        if (hitMarkerAlpha > 0) {
            paint.color = if (lastHitWasHeadshot) Color.argb(hitMarkerAlpha, 255, 215, 0) else Color.argb(hitMarkerAlpha, 255, 50, 50)
            paint.strokeWidth = 6f
            canvas.drawLine(hitPosX - 26f, hitPosY - 26f, hitPosX + 26f, hitPosY + 26f, paint)
            canvas.drawLine(hitPosX + 26f, hitPosY - 26f, hitPosX - 26f, hitPosY + 26f, paint)
            paint.style = Paint.Style.FILL
            paint.textSize = 28f
            val dmgTag = if (lastHitWasHeadshot) "HEADSHOT -16" else "HIT -9"
            canvas.drawText(dmgTag, hitPosX - 75f, hitPosY - 45f, paint)
            hitMarkerAlpha = (hitMarkerAlpha - 22).coerceAtLeast(0)
            postInvalidateDelayed(16)
        }

        val bobY = if (act.isGameRunning && !act.isRespawning) (sin(System.currentTimeMillis() / 180.0) * 6.0).toFloat() else 0f
        val gunH = h * 0.90f
        val gunW = gunH * 1.18f
        val gunLeft = w - gunW + 30f + recoilX
        val gunTop = h - gunH + 35f + recoilY + bobY

        if (fireSparkAlpha > 0) {
            val muzzleX = gunLeft + gunW * 0.28f
            val muzzleY = gunTop + gunH * 0.24f

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 4f
            paint.color = Color.argb(fireSparkAlpha, 255, 240, 180)
            canvas.drawLine(muzzleX, muzzleY, shotEndX, shotEndY, paint)

            paint.strokeWidth = 6f
            paint.color = Color.argb(fireSparkAlpha, 255, 200, 90)
            canvas.drawLine(muzzleX - 42f, muzzleY, muzzleX + 42f, muzzleY, paint)
            canvas.drawLine(muzzleX, muzzleY - 42f, muzzleX, muzzleY + 42f, paint)
            canvas.drawLine(muzzleX - 24f, muzzleY - 24f, muzzleX + 24f, muzzleY + 24f, paint)
            canvas.drawLine(muzzleX + 24f, muzzleY - 24f, muzzleX - 24f, muzzleY + 24f, paint)

            fireSparkAlpha = (fireSparkAlpha - 55).coerceAtLeast(0)
        }

        if (recoilY > 0f || recoilX > 0f || recoilAngle > 0f) {
            recoilY = (recoilY - 9f).coerceAtLeast(0f)
            recoilX = (recoilX - 4f).coerceAtLeast(0f)
            recoilAngle = (recoilAngle - 2.0f).coerceAtLeast(0f)
            postInvalidateDelayed(16)
        }

        pistolBitmap?.let { bmp ->
            canvas.save()
            canvas.rotate(recoilAngle, gunLeft + gunW * 0.75f, gunTop + gunH * 0.85f)
            val destRect = RectF(gunLeft, gunTop, gunLeft + gunW, gunTop + gunH)
            canvas.drawBitmap(bmp, null, destRect, null)
            canvas.restore()
        }

        canvas.restore()

        paint.style = Paint.Style.FILL
        paint.color = Color.parseColor("#99000000")
        canvas.drawRect(30f, 16f, w - 30f, 96f, paint)

        paint.color = Color.GREEN
        canvas.drawRect(50f, 50f, 50f + (w * 0.31f) * (act.myHealth / 100f), 74f, paint)
        paint.color = Color.WHITE
        paint.textSize = 23f
        paint.typeface = Typeface.DEFAULT_BOLD
        canvas.drawText("YOU: ${act.myHealth} HP", 50f, 43f, paint)

        paint.color = Color.CYAN
        paint.textSize = 28f
        val scoreText = "${act.myRoundsWon}  |  15 ROUNDS  |  ${act.enemyRoundsWon}"
        val scoreW = paint.measureText(scoreText)
        canvas.drawText(scoreText, cx - scoreW / 2f, 64f, paint)

        paint.color = Color.RED
        val enemyBarW = (w * 0.31f) * (act.enemyHealth / 100f)
        canvas.drawRect(w - 50f - enemyBarW, 50f, w - 50f, 74f, paint)
        paint.color = Color.WHITE
        canvas.drawText("ENEMY: ${act.enemyHealth} HP", w - 50f - (w * 0.31f), 43f, paint)

        paint.color = Color.YELLOW
        paint.textSize = 28f
        val ammoLabel = if (act.isReloading) "RELOADING..." else "AMMO: ${act.ammo} / ${act.maxAmmo}"
        canvas.drawText(ammoLabel, 45f, h - 185f, paint)

        fireBtnRect.set(45f, h - 160f, 240f, h - 30f)
        paint.color = Color.argb(215, 220, 30, 30)
        canvas.drawRoundRect(fireBtnRect, 26f, 26f, paint)
        paint.color = Color.WHITE
        paint.textSize = 36f
        canvas.drawText("FIRE", fireBtnRect.centerX() - 42f, fireBtnRect.centerY() + 12f, paint)

        reloadBtnRect.set(265f, h - 135f, 420f, h - 40f)
        paint.color = Color.argb(200, 40, 140, 220)
        canvas.drawRoundRect(reloadBtnRect, 22f, 22f, paint)
        paint.color = Color.WHITE
        paint.textSize = 24f
        canvas.drawText("RELOAD", reloadBtnRect.centerX() - 48f, reloadBtnRect.centerY() + 8f, paint)

        if (damageFlashAlpha > 0) {
            paint.color = Color.argb(damageFlashAlpha, 255, 0, 0)
            canvas.drawRect(0f, 0f, w, h, paint)
            damageFlashAlpha = (damageFlashAlpha - 20).coerceAtLeast(0)
            postInvalidateDelayed(16)
        }

        if (act.isRespawning && roundStatusBanner != null) {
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

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val act = context as? MainActivity ?: return false
        if (event.action == MotionEvent.ACTION_DOWN) {
            val x = event.x
            val y = event.y
            if (endBannerText != null && rematchBtnRect.contains(x, y)) {
                act.onRematchClicked()
                return true
            }
            if (fireBtnRect.contains(x, y)) {
                act.onFireClicked()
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
