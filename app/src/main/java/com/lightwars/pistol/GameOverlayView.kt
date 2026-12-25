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
    private val lockBtnRect = RectF()
    private val rematchBtnRect = RectF()

    var onFireClicked: (() -> Unit)? = null
    var onReloadClicked: (() -> Unit)? = null
    var onLockClicked: (() -> Unit)? = null
    var onRematchClicked: (() -> Unit)? = null
    var onDragAim: ((dx: Float, dy: Float) -> Unit)? = null

    private var aimPointerId = -1
    private var lastAimX = 0f
    private var lastAimY = 0f

    var ammoCount = 12
    var maxAmmo = 12
    var isReloading = false
    var playerHealth = 100
    var enemyHealth = 100
    var playerScore = 0
    var enemyScore = 0
    var roundNumber = 1
    var isAimLocked = false
    var isMatchOver = false

    fun triggerShotEffect(endX: Float, endY: Float) {
        shotEndX = endX
        shotEndY = endY
        fireSparkAlpha = 255
        recoilY = -36f
        recoilX = 16f
        recoilAngle = -14f
        screenShakeY = 12f
        invalidate()
    }

    fun triggerHitMarker(x: Float, y: Float, headshot: Boolean) {
        hitPosX = x
        hitPosY = y
        lastHitWasHeadshot = headshot
        hitMarkerAlpha = 255
        invalidate()
    }

    fun triggerDamageFlash() {
        damageFlashAlpha = 180
        screenShakeY = 18f
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        canvas.save()
        if (screenShakeY > 0.5f) {
            canvas.translate(0f, sin(screenShakeY * 2f) * screenShakeY * 0.4f)
            screenShakeY *= 0.78f
        }

        val cx = w / 2f
        val cy = h / 2f

        if (fireSparkAlpha > 0) {
            paint.color = Color.argb(fireSparkAlpha, 255, 210, 60)
            paint.strokeWidth = 6f
            canvas.drawLine(w * 0.68f + recoilX, h * 0.65f + recoilY, shotEndX, shotEndY, paint)
            canvas.drawCircle(w * 0.68f + recoilX, h * 0.65f + recoilY, 34f, paint)
            fireSparkAlpha = max(0, fireSparkAlpha - 35)
        }

        pistolBitmap?.let { bmp ->
            val gunW = w * 0.34f
            val gunH = gunW * (bmp.height.toFloat() / bmp.width.toFloat())
            val gunLeft = w * 0.56f + recoilX
            val gunTop = h - gunH * 0.92f + recoilY
            canvas.save()
            canvas.rotate(recoilAngle, gunLeft + gunW * 0.5f, gunTop + gunH * 0.7f)
            val dst = RectF(gunLeft, gunTop, gunLeft + gunW, gunTop + gunH)
            canvas.drawBitmap(bmp, null, dst, paint)
            canvas.restore()
        }
        recoilX *= 0.80f
        recoilY *= 0.80f
        recoilAngle *= 0.80f

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 4f
        paint.color = if (isAimLocked) Color.GREEN else Color.WHITE
        canvas.drawCircle(cx, cy, 24f, paint)
        canvas.drawLine(cx - 38f, cy, cx - 12f, cy, paint)
        canvas.drawLine(cx + 12f, cy, cx + 38f, cy, paint)
        canvas.drawLine(cx, cy - 38f, cx, cy - 12f, paint)
        canvas.drawLine(cx, cy + 12f, cx, cy + 38f, paint)

        if (hitMarkerAlpha > 0) {
            paint.color = if (lastHitWasHeadshot) Color.argb(hitMarkerAlpha, 255, 40, 40) else Color.argb(hitMarkerAlpha, 255, 255, 255)
            paint.strokeWidth = 6f
            canvas.drawLine(hitPosX - 22f, hitPosY - 22f, hitPosX - 8f, hitPosY - 8f, paint)
            canvas.drawLine(hitPosX + 8f, hitPosY - 8f, hitPosX + 22f, hitPosY - 22f, paint)
            canvas.drawLine(hitPosX - 22f, hitPosY + 22f, hitPosX - 8f, hitPosY + 8f, paint)
            canvas.drawLine(hitPosX + 8f, hitPosY + 8f, hitPosX + 22f, hitPosY + 22f, paint)
            hitMarkerAlpha = max(0, hitMarkerAlpha - 22)
        }

        paint.style = Paint.Style.FILL
        paint.color = Color.argb(150, 15, 20, 30)
        canvas.drawRoundRect(RectF(24f, 24f, 340f, 110f), 16f, 16f, paint)
        canvas.drawRoundRect(RectF(w - 340f, 24f, w - 24f, 110f), 16f, 16f, paint)

        paint.color = Color.WHITE
        paint.textSize = 30f
        paint.textAlign = Paint.Align.LEFT
        canvas.drawText("YOU HP: " + playerHealth, 44f, 62f, paint)
        paint.color = Color.rgb(80, 230, 120)
        canvas.drawRect(44f, 76f, 44f + (270f * (playerHealth / 100f)), 94f, paint)

        paint.color = Color.WHITE
        paint.textAlign = Paint.Align.RIGHT
        canvas.drawText("BOT HP: " + enemyHealth, w - 44f, 62f, paint)
        paint.color = Color.rgb(240, 75, 75)
        canvas.drawRect(w - 44f - (270f * (enemyHealth / 100f)), 76f, w - 44f, 94f, paint)

        paint.color = Color.WHITE
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = 36f
        canvas.drawText("R" + roundNumber + "  |  " + playerScore + " - " + enemyScore, cx, 68f, paint)

        paint.textAlign = Paint.Align.LEFT
        paint.textSize = 34f
        val ammoLabel = if (isReloading) "RELOADING..." else "AMMO: " + ammoCount + " / " + maxAmmo
        canvas.drawText(ammoLabel, 36f, h - 42f, paint)

        val btnRadius = 74f
        fireBtnRect.set(w - 210f, h - 210f, w - 210f + btnRadius * 2, h - 210f + btnRadius * 2)
        reloadBtnRect.set(w - 370f, h - 165f, w - 250f, h - 45f)
        lockBtnRect.set(w - 200f, h - 350f, w - 80f, h - 230f)

        paint.color = Color.argb(200, 220, 45, 45)
        canvas.drawOval(fireBtnRect, paint)
        paint.color = Color.WHITE
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = 30f
        canvas.drawText("FIRE", fireBtnRect.centerX(), fireBtnRect.centerY() + 10f, paint)

        paint.color = Color.argb(190, 45, 110, 210)
        canvas.drawOval(reloadBtnRect, paint)
        paint.color = Color.WHITE
        paint.textSize = 24f
        canvas.drawText("RELOAD", reloadBtnRect.centerX(), reloadBtnRect.centerY() + 8f, paint)

        paint.color = if (isAimLocked) Color.argb(210, 40, 180, 90) else Color.argb(180, 70, 75, 90)
        canvas.drawOval(lockBtnRect, paint)
        paint.color = Color.WHITE
        paint.textSize = 22f
        canvas.drawText(if (isAimLocked) "LOCKED" else "LOCK", lockBtnRect.centerX(), lockBtnRect.centerY() + 8f, paint)

        roundStatusBanner?.let { banner ->
            paint.color = Color.argb(180, 0, 0, 0)
            canvas.drawRoundRect(RectF(cx - 260f, cy - 150f, cx + 260f, cy - 70f), 20f, 20f, paint)
            paint.color = Color.YELLOW
            paint.textSize = 38f
            canvas.drawText(banner, cx, cy - 98f, paint)
        }

        endBannerText?.let { endText ->
            paint.color = Color.argb(215, 10, 12, 20)
            canvas.drawRoundRect(RectF(cx - 320f, cy - 130f, cx + 320f, cy + 130f), 28f, 28f, paint)
            paint.color = Color.WHITE
            paint.textSize = 48f
            canvas.drawText(endText, cx, cy - 25f, paint)

            rematchBtnRect.set(cx - 150f, cy + 20f, cx + 150f, cy + 95f)
            paint.color = Color.rgb(45, 175, 95)
            canvas.drawRoundRect(rematchBtnRect, 18f, 18f, paint)
            paint.color = Color.WHITE
            paint.textSize = 32f
            canvas.drawText("PLAY AGAIN", rematchBtnRect.centerX(), rematchBtnRect.centerY() + 11f, paint)
        }

        if (damageFlashAlpha > 0) {
            paint.color = Color.argb(damageFlashAlpha, 230, 20, 20)
            canvas.drawRect(0f, 0f, w, h, paint)
            damageFlashAlpha = max(0, damageFlashAlpha - 18)
        }

        canvas.restore()
        if (fireSparkAlpha > 0 || hitMarkerAlpha > 0 || damageFlashAlpha > 0 || screenShakeY > 0.5f || recoilY < -0.5f) {
            postInvalidateOnAnimation()
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val actionIndex = event.actionIndex
        val pointerId = event.getPointerId(actionIndex)
        val x = event.getX(actionIndex)
        val y = event.getY(actionIndex)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (isMatchOver && rematchBtnRect.contains(x, y)) {
                    onRematchClicked?.invoke()
                    return true
                }
                if (fireBtnRect.contains(x, y)) {
                    onFireClicked?.invoke()
                    return true
                }
                if (reloadBtnRect.contains(x, y)) {
                    onReloadClicked?.invoke()
                    return true
                }
                if (lockBtnRect.contains(x, y)) {
                    onLockClicked?.invoke()
                    return true
                }
                if (aimPointerId == -1) {
                    aimPointerId = pointerId
                    lastAimX = x
                    lastAimY = y
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (aimPointerId != -1) {
                    val idx = event.findPointerIndex(aimPointerId)
                    if (idx != -1) {
                        val curX = event.getX(idx)
                        val curY = event.getY(idx)
                        onDragAim?.invoke(curX - lastAimX, curY - lastAimY)
                        lastAimX = curX
                        lastAimY = curY
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                if (pointerId == aimPointerId) {
                    aimPointerId = -1
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
