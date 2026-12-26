package com.lightwars.pistol

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

class GameOverlayView(
    context: Context,
    private val practiceMode: Boolean,
    private val listener: Listener
) : View(context) {
    interface Listener {
        fun onFire()
        fun onHit(damage: Int, headshot: Boolean)
        fun onReload()
        fun onAimChanged(isAiming: Boolean)
        fun onRoundLost()
        fun onRematch()
    }

    private val ui = Handler(Looper.getMainLooper())
    private val density = resources.displayMetrics.density
    private val maxAmmo = 15
    private var ammo = maxAmmo
    private var health = 100
    private var myScore = 0
    private var enemyScore = 0
    private var round = 1
    private var aiming = false
    private var locked = false
    private var reloading = false
    private var gameOver = false
    private var roundEnding = false
    private var targetLocked = false
    private var calibrationPhase = !practiceMode
    private var lockCenter = PointF()
    private val markRect = RectF()
    private var calibrationMessage = "PHYSICALLY AIM AT THE ENEMY"
    private var hitMarkerX = 0f
    private var hitMarkerY = 0f
    private var targetHead: RectF? = null
    private var targetBody: RectF? = null
    private var aimProgress = 0f
    private var recoil = 0f
    private var flashAlpha = 0
    private var damageFlash = 0
    private var hitMarkerUntil = 0L
    private var damagePopupUntil = 0L
    private var damagePopup = ""
    private var damagePopupHeadshot = false
    private var banner = ""
    private var networkMessage = ""
    private var networkGood = true
    private var droneHealth = 100
    private var droneRoundHits = 0
    private var reloadRunnable: Runnable? = null
    private var roundRunnable: Runnable? = null
    private var aimingPointerId = MotionEvent.INVALID_POINTER_ID
    private var aimCenter = PointF()
    private var fireCenter = PointF()
    private var aimRadius = 1f
    private var fireRadius = 1f
    private val lockRect = RectF()
    private val reloadRect = RectF()
    private val rematchRect = RectF()
    private var pistol: Bitmap? = null
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val dronePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        isClickable = true
        val options = BitmapFactory.Options().apply { inSampleSize = 2 }
        pistol = runCatching { BitmapFactory.decodeResource(resources, R.drawable.pistol_ads, options) }.getOrNull()
    }

    override fun onDetachedFromWindow() {
        reloadRunnable?.let(ui::removeCallbacks)
        roundRunnable?.let(ui::removeCallbacks)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return
        val w = width.toFloat()
        val h = height.toFloat()
        val now = android.os.SystemClock.elapsedRealtime()
        aimProgress += ((if (aiming || locked) 1f else 0f) - aimProgress) * 0.2f
        recoil *= 0.78f
        flashAlpha = max(0, flashAlpha - 34)
        damageFlash = max(0, damageFlash - 12)
        drawTarget(canvas, now)
        drawHitMarker(canvas)
        drawDamagePopup(canvas, w, h, now)
        drawPistol(canvas, w, h)
        drawHud(canvas, w, h)
        drawControls(canvas, w, h)
        drawFeedback(canvas, w, h, now)
        drawCalibration(canvas, w, h)
        postInvalidateOnAnimation()
    }

    private fun drawTarget(canvas: Canvas, now: Long) {
        if (practiceMode) {
            val cx = width / 2f + sin(now / 850.0).toFloat() * width * 0.16f
            val cy = height * 0.48f + sin(now / 530.0).toFloat() * height * 0.07f
            val radius = height * 0.055f
            dronePaint.color = Color.argb(30, 40, 240, 210)
            canvas.drawCircle(cx, cy, radius * 1.55f, dronePaint)
            dronePaint.color = Color.argb(220, 65, 245, 210)
            dronePaint.style = Paint.Style.STROKE
            dronePaint.strokeWidth = 3f * density
            canvas.drawCircle(cx, cy, radius, dronePaint)
            dronePaint.style = Paint.Style.FILL
            canvas.drawCircle(cx, cy, radius * 0.18f, dronePaint)
            dronePaint.color = Color.argb(180, 255, 255, 255)
            textPaint.textSize = 12f * density
            canvas.drawText("$droneHealth", cx, cy + radius + 18f * density, textPaint)
        }
        val target = targetBody ?: targetHead
        if (target != null && (locked || isNearCrosshair(target))) {
            linePaint.color = if (locked) Color.argb(210, 90, 245, 205) else Color.argb(145, 255, 255, 255)
            val head = targetHead
            if (head != null) drawCorners(canvas, head, 9f * density)
            targetBody?.let { drawCorners(canvas, it, 12f * density) }
        }
    }

    private fun isNearCrosshair(rect: RectF): Boolean {
        val cx = width / 2f
        val cy = height / 2f
        return rect.contains(cx, cy) || kotlin.math.hypot(rect.centerX() - cx, rect.centerY() - cy) < width * 0.13f
    }

    private fun drawCorners(canvas: Canvas, rect: RectF, size: Float) {
        val x = rect.left
        val y = rect.top
        val r = rect.right
        val b = rect.bottom
        canvas.drawLine(x, y + size, x, y, linePaint)
        canvas.drawLine(x, y, x + size, y, linePaint)
        canvas.drawLine(r - size, y, r, y, linePaint)
        canvas.drawLine(r, y, r, y + size, linePaint)
        canvas.drawLine(x, b - size, x, b, linePaint)
        canvas.drawLine(x, b, x + size, b, linePaint)
        canvas.drawLine(r - size, b, r, b, linePaint)
        canvas.drawLine(r, b - size, r, b, linePaint)
    }

    private fun drawHitMarker(canvas: Canvas) {
        if (hitMarkerUntil > android.os.SystemClock.elapsedRealtime()) {
            val cx = hitMarkerX
            val cy = hitMarkerY
            val arm = 11f * density
            linePaint.color = Color.WHITE
            linePaint.strokeWidth = 2.5f * density
            canvas.drawLine(cx - arm, cy - arm, cx - 3f * density, cy - 3f * density, linePaint)
            canvas.drawLine(cx + arm, cy + arm, cx + 3f * density, cy + 3f * density, linePaint)
            canvas.drawLine(cx + arm, cy - arm, cx + 3f * density, cy - 3f * density, linePaint)
            canvas.drawLine(cx - arm, cy + arm, cx - 3f * density, cy + 3f * density, linePaint)
        }
    }

    private fun drawDamagePopup(canvas: Canvas, w: Float, h: Float, now: Long) {
        if (damagePopup.isEmpty() || damagePopupUntil <= now) return
        val progress = ((damagePopupUntil - now) / 700f).coerceIn(0f, 1f)
        textPaint.textSize = (if (damagePopupHeadshot) 22f else 19f) * density
        textPaint.color = if (damagePopupHeadshot) Color.rgb(255, 195, 75) else Color.WHITE
        canvas.drawText(damagePopup, w / 2f, h / 2f - 26f * density - (1f - progress) * 18f * density, textPaint)
        textPaint.color = Color.WHITE
    }

    private fun drawPistol(canvas: Canvas, w: Float, h: Float) {
        val gunHeight = h * (0.48f + aimProgress * 0.06f)
        val centerX = w * (0.535f - aimProgress * 0.035f)
        val bottom = h + h * 0.04f - aimProgress * h * 0.035f - recoil
        val muzzleY = bottom - gunHeight * 0.82f
        if (flashAlpha > 0) {
            fillPaint.shader = RadialGradient(
                centerX, muzzleY, 120f * density,
                intArrayOf(Color.argb(flashAlpha, 255, 250, 210), Color.argb(flashAlpha / 2, 255, 140, 20), Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(centerX, muzzleY, 120f * density, fillPaint)
            fillPaint.shader = null
        }
        val bitmap = pistol
        if (bitmap != null) {
            val gunWidth = gunHeight * bitmap.width / bitmap.height
            canvas.save()
            canvas.rotate(-5f * (1f - aimProgress), centerX, bottom)
            canvas.drawBitmap(bitmap, null, RectF(centerX - gunWidth / 2f, bottom - gunHeight, centerX + gunWidth / 2f, bottom), bitmapPaint)
            canvas.restore()
        } else {
            fillPaint.color = Color.rgb(31, 37, 43)
            canvas.drawRoundRect(centerX - gunHeight * 0.11f, bottom - gunHeight * 0.78f, centerX + gunHeight * 0.11f, bottom, 13f, 13f, fillPaint)
            fillPaint.color = Color.rgb(87, 255, 183)
            canvas.drawCircle(centerX, bottom - gunHeight * 0.76f, 4f * density, fillPaint)
        }
        if (aiming || locked) {
            val sightCx = w / 2f
            val sightCy = h / 2f
            fillPaint.color = Color.rgb(75, 255, 150)
            canvas.drawCircle(sightCx - 7f * density, sightCy, 2.6f * density, fillPaint)
            canvas.drawCircle(sightCx + 7f * density, sightCy, 2.6f * density, fillPaint)
            canvas.drawCircle(sightCx, sightCy, 2.9f * density, fillPaint)
        }
    }

    private fun drawHud(canvas: Canvas, w: Float, h: Float) {
        val pillWidth = min(w * 0.46f, 330f * density)
        val left = (w - pillWidth) / 2f
        val top = 16f * density
        fillPaint.color = Color.argb(170, 14, 18, 23)
        canvas.drawRoundRect(left, top, left + pillWidth, top + 48f * density, 24f * density, 24f * density, fillPaint)
        textPaint.textSize = 18f * density
        textPaint.color = Color.WHITE
        canvas.drawText("$myScore  •  10 ROUNDS  •  $enemyScore", w / 2f, top + 31f * density, textPaint)
        fillPaint.color = Color.argb(65, 255, 255, 255)
        canvas.drawRect(left + 18f * density, top + 52f * density, left + pillWidth - 18f * density, top + 55f * density, fillPaint)
        fillPaint.color = Color.rgb(238, 63, 71)
        canvas.drawRect(left + 18f * density, top + 52f * density, left + (pillWidth - 36f * density) * (round.coerceAtMost(10) / 10f), top + 55f * density, fillPaint)
        val barTop = h * 0.25f
        val barBottom = h * 0.63f
        val healthX = w * 0.055f
        val ammoX = w * 0.945f
        textPaint.textSize = 17f * density
        canvas.drawText("$health HP", healthX, barTop - 10f * density, textPaint)
        fillPaint.color = Color.argb(90, 255, 255, 255)
        canvas.drawRect(healthX - 3f * density, barTop, healthX + 3f * density, barBottom, fillPaint)
        fillPaint.color = if (health > 30) Color.WHITE else Color.RED
        canvas.drawRect(healthX - 4f * density, barBottom - (barBottom - barTop) * (health / 100f), healthX + 4f * density, barBottom, fillPaint)
        textPaint.textSize = 17f * density
        canvas.drawText(if (reloading) "..." else "$ammo", ammoX, barTop - 10f * density, textPaint)
        val gap = 4f * density
        val segmentHeight = ((barBottom - barTop) - gap * (maxAmmo - 1)) / maxAmmo
        for (index in 0 until maxAmmo) {
            val bottom = barBottom - index * (segmentHeight + gap)
            fillPaint.color = if (index < ammo) Color.WHITE else Color.argb(65, 255, 255, 255)
            canvas.drawRect(ammoX - 7f * density, bottom - segmentHeight, ammoX + 7f * density, bottom, fillPaint)
        }
        if (!networkGood || networkMessage.isNotBlank()) {
            textPaint.textSize = 13f * density
            textPaint.color = if (networkGood) Color.WHITE else Color.rgb(255, 100, 100)
            canvas.drawText(networkMessage, w / 2f, h - 12f * density, textPaint)
            textPaint.color = Color.WHITE
        }
    }

    private fun drawControls(canvas: Canvas, w: Float, h: Float) {
        aimRadius = h * 0.105f
        fireRadius = h * 0.118f
        aimCenter.set(w * 0.105f, h * 0.83f)
        fireCenter.set(w * 0.895f, h * 0.83f)
        fillPaint.color = if (aiming || locked) Color.argb(125, 0, 190, 220) else Color.argb(72, 0, 0, 0)
        canvas.drawCircle(aimCenter.x, aimCenter.y, aimRadius, fillPaint)
        linePaint.color = Color.argb(190, 255, 255, 255)
        canvas.drawCircle(aimCenter.x, aimCenter.y, aimRadius, linePaint)
        textPaint.textSize = 19f * density
        canvas.drawText("AIM", aimCenter.x, aimCenter.y + 7f * density, textPaint)
        val pillW = 108f * density
        val pillH = 37f * density
        lockRect.set(aimCenter.x - pillW / 2f, aimCenter.y - aimRadius - 48f * density, aimCenter.x + pillW / 2f, aimCenter.y - aimRadius - 11f * density)
        fillPaint.color = if (locked) Color.argb(140, 0, 160, 120) else Color.argb(85, 0, 0, 0)
        canvas.drawRoundRect(lockRect, 18f * density, 18f * density, fillPaint)
        textPaint.textSize = 14f * density
        canvas.drawText(if (locked) "LOCKED" else "LOCK", lockRect.centerX(), lockRect.centerY() + 5f * density, textPaint)
        fillPaint.color = Color.argb(80, 240, 40, 40)
        canvas.drawCircle(fireCenter.x, fireCenter.y, fireRadius, fillPaint)
        linePaint.color = Color.argb(190, 255, 255, 255)
        canvas.drawCircle(fireCenter.x, fireCenter.y, fireRadius, linePaint)
        textPaint.textSize = 19f * density
        canvas.drawText("FIRE", fireCenter.x, fireCenter.y + 7f * density, textPaint)
        val reloadW = 118f * density
        reloadRect.set(fireCenter.x - reloadW / 2f, fireCenter.y - fireRadius - 48f * density, fireCenter.x + reloadW / 2f, fireCenter.y - fireRadius - 11f * density)
        fillPaint.color = Color.argb(85, 0, 0, 0)
        canvas.drawRoundRect(reloadRect, 18f * density, 18f * density, fillPaint)
        textPaint.textSize = 14f * density
        canvas.drawText(if (reloading) "RELOADING" else "RELOAD", reloadRect.centerX(), reloadRect.centerY() + 5f * density, textPaint)
        rematchRect.set(w / 2f - 90f * density, h * 0.62f, w / 2f + 90f * density, h * 0.62f + 46f * density)
    }

    private fun drawFeedback(canvas: Canvas, w: Float, h: Float, now: Long) {
        if (damageFlash > 0) {
            fillPaint.shader = RadialGradient(w / 2f, h / 2f, max(w, h) * 0.72f, intArrayOf(Color.TRANSPARENT, Color.argb(damageFlash, 255, 0, 0)), null, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, w, h, fillPaint)
            fillPaint.shader = null
        }
        if (flashAlpha > 0) {
            fillPaint.color = Color.argb((flashAlpha / 4).coerceAtMost(55), 255, 255, 255)
            canvas.drawRect(0f, 0f, w, h, fillPaint)
        }
        if (banner.isNotEmpty()) {
            fillPaint.color = Color.argb(205, 10, 14, 18)
            canvas.drawRoundRect(w * 0.28f, h * 0.36f, w * 0.72f, h * 0.53f, 14f * density, 14f * density, fillPaint)
            textPaint.textSize = 27f * density
            canvas.drawText(banner, w / 2f, h * 0.46f, textPaint)
        }
        if (gameOver) {
            fillPaint.color = Color.argb(230, 8, 12, 16)
            canvas.drawRect(0f, 0f, w, h, fillPaint)
            textPaint.textSize = 34f * density
            canvas.drawText(if (myScore >= enemyScore) "VICTORY" else "DEFEAT", w / 2f, h * 0.43f, textPaint)
            textPaint.textSize = 20f * density
            canvas.drawText("FINAL SCORE  $myScore  -  $enemyScore", w / 2f, h * 0.51f, textPaint)
            fillPaint.color = Color.argb(210, 35, 95, 85)
            canvas.drawRoundRect(rematchRect, 14f * density, 14f * density, fillPaint)
            textPaint.textSize = 18f * density
            canvas.drawText("PLAY AGAIN", rematchRect.centerX(), rematchRect.centerY() + 6f * density, textPaint)
        }
        if (hitMarkerUntil > now) invalidate()
    }

    private fun drawCalibration(canvas: Canvas, w: Float, h: Float) {
        if (!calibrationPhase) return
        linePaint.color = Color.argb(220, 80, 255, 190)
        linePaint.strokeWidth = 2f * density
        canvas.drawCircle(w / 2f, h / 2f, 10f * density, linePaint)
        fillPaint.color = Color.argb(220, 10, 14, 18)
        canvas.drawRoundRect(w * 0.20f, h * 0.10f, w * 0.80f, h * 0.29f, 16f * density, 16f * density, fillPaint)
        textPaint.textSize = 22f * density
        canvas.drawText("MARK & LOCK ENEMY", w / 2f, h * 0.17f, textPaint)
        textPaint.textSize = 14f * density
        canvas.drawText(calibrationMessage, w / 2f, h * 0.22f, textPaint)
        textPaint.textSize = 13f * density
        canvas.drawText("Place the opponent's head or torso under the reticle.", w / 2f, h * 0.265f, textPaint)
        markRect.set(w / 2f - 145f * density, h * 0.77f, w / 2f + 145f * density, h * 0.77f + 52f * density)
        fillPaint.color = Color.argb(230, 32, 150, 112)
        canvas.drawRoundRect(markRect, 14f * density, 14f * density, fillPaint)
        textPaint.textSize = 16f * density
        canvas.drawText("MARK & LOCK ENEMY", markRect.centerX(), markRect.centerY() + 6f * density, textPaint)
    }

    fun updateTargets(head: RectF?, body: RectF?) {
        targetHead = head?.let(::RectF)
        targetBody = body?.let(::RectF)
        invalidate()
    }

    fun markAndLockEnemy(): Boolean {
        if (!calibrationPhase || practiceMode) return false
        val cx = width / 2f
        val cy = height / 2f
        val candidate = if (targetHead?.contains(cx, cy) == true) targetHead
        else if (targetBody?.contains(cx, cy) == true) targetBody
        else null
        if (candidate == null) {
            calibrationMessage = "NO ENEMY AT SIGHT — AIM ONCE MORE"
            invalidate()
            return false
        }
        lockCenter.set(candidate.centerX(), candidate.centerY())
        targetLocked = true
        calibrationPhase = false
        calibrationMessage = "ENEMY LOCKED"
        invalidate()
        return true
    }

    fun setNetworkStatus(message: String, connected: Boolean) {
        networkGood = connected
        networkMessage = message
        invalidate()
    }

    fun fireShot(): Boolean {
        if (ammo <= 0 || reloading || gameOver || roundEnding || calibrationPhase) return false
        if (!practiceMode && !targetLocked) return false
        ammo--
        recoil = 48f * density + Random.nextFloat() * 12f * density
        flashAlpha = 255
        invalidate()
        return true
    }

    fun shootAtCrosshair() {
        if (gameOver || roundEnding || reloading) return
        val cx = if (aiming || locked) {
            width / 2f
        } else {
            width / 2f + Random.nextInt(-35, 36).toFloat()
        }
        val cy = if (aiming || locked) {
            height / 2f
        } else {
            height / 2f + Random.nextInt(-35, 36).toFloat()
        }
        val headHit = targetHead?.contains(cx, cy) == true
        val bodyHit = targetBody?.contains(cx, cy) == true
        val practiceTarget = droneBounds(android.os.SystemClock.elapsedRealtime())
        val practiceHit = practiceMode && practiceTarget.contains(cx, cy)
        if (headHit || bodyHit || practiceHit) {
            val practiceHeadshot = practiceHit && cy < practiceTarget.centerY()
            val headshot = headHit || practiceHeadshot
            val damage = if (headshot) (10..13).random() else (4..9).random()
            hitMarkerUntil = android.os.SystemClock.elapsedRealtime() + 240L
            hitMarkerX = cx
            hitMarkerY = cy
            damagePopup = "-$damage${if (headshot) " HEADSHOT" else ""}"
            damagePopupHeadshot = headshot
            damagePopupUntil = android.os.SystemClock.elapsedRealtime() + 700L
            if (practiceHit) {
                droneHealth = (droneHealth - damage).coerceAtLeast(0)
                droneRoundHits++
                if (droneHealth == 0) {
                    myScore++
                    roundWon()
                    droneHealth = 100
                }
            } else listener.onHit(damage, headshot)
        }
        invalidate()
    }

    private fun droneBounds(now: Long): RectF {
        val cx = width / 2f + sin(now / 850.0).toFloat() * width * 0.16f
        val cy = height * 0.48f + sin(now / 530.0).toFloat() * height * 0.07f
        val radius = height * 0.055f
        return RectF(cx - radius, cy - radius, cx + radius, cy + radius)
    }

    fun beginReload() {
        if (reloading || ammo == maxAmmo || gameOver || roundEnding) return
        reloading = true
        invalidate()
        reloadRunnable?.let(ui::removeCallbacks)
        val task = Runnable {
            reloading = false
            ammo = maxAmmo
            invalidate()
        }
        reloadRunnable = task
        ui.postDelayed(task, 1_000L)
    }

    fun receiveDamage(damage: Int, headshot: Boolean) {
        if (gameOver || roundEnding) return
        val actualDamage = damage.coerceIn(4, 13)
        health = (health - actualDamage).coerceAtLeast(0)
        damageFlash = 170
        damagePopup = "-$actualDamage${if (headshot) " HEADSHOT" else ""}"
        damagePopupHeadshot = headshot
        damagePopupUntil = android.os.SystemClock.elapsedRealtime() + 700L
        if (health == 0) roundLost()
        invalidate()
    }

    fun opponentRoundOver() {
        if (gameOver || roundEnding) return
        myScore++
        roundWon()
    }

    private fun roundWon() {
        showRoundResult("ROUND WON")
    }

    private fun roundLost() {
        enemyScore++
        listener.onRoundLost()
        showRoundResult("ROUND LOST")
    }

    private fun showRoundResult(result: String) {
        if (gameOver || roundEnding) return
        roundEnding = true
        banner = result
        roundRunnable?.let(ui::removeCallbacks)
        val task = Runnable {
            banner = ""
            if (round >= 10) {
                gameOver = true
            } else {
                round++
                health = 100
                ammo = maxAmmo
                droneHealth = 100
                droneRoundHits = 0
                roundEnding = false
            }
            invalidate()
        }
        roundRunnable = task
        ui.postDelayed(task, 3_000L)
        invalidate()
    }

    fun resetGame() {
        reloadRunnable?.let(ui::removeCallbacks)
        roundRunnable?.let(ui::removeCallbacks)
        reloadRunnable = null
        roundRunnable = null
        ammo = maxAmmo
        health = 100
        myScore = 0
        enemyScore = 0
        round = 1
        droneHealth = 100
        droneRoundHits = 0
        reloading = false
        gameOver = false
        roundEnding = false
        banner = ""
        targetLocked = false
        calibrationPhase = !practiceMode
        lockCenter.set(0f, 0f)
        calibrationMessage = "PHYSICALLY AIM AT THE ENEMY"
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (gameOver) {
            if (event.actionMasked == MotionEvent.ACTION_UP && rematchRect.contains(event.x, event.y)) {
                resetGame()
                listener.onRematch()
            }
            return true
        }
        if (calibrationPhase && event.actionMasked == MotionEvent.ACTION_UP) {
            if (markRect.contains(event.x, event.y)) {
                markAndLockEnemy()
            }
            return true
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val index = event.actionIndex
                val x = event.getX(index)
                val y = event.getY(index)
                when {
                    lockRect.contains(x, y) -> {
                        locked = !locked
                        listener.onAimChanged(aiming || locked)
                        invalidate()
                    }
                    reloadRect.contains(x, y) -> listener.onReload()
                    isInCircle(x, y, aimCenter, aimRadius * 1.25f) -> {
                        aimingPointerId = event.getPointerId(index)
                        aiming = true
                        listener.onAimChanged(true)
                        invalidate()
                    }
                    isInCircle(x, y, fireCenter, fireRadius * 1.25f) -> listener.onFire()
                }
                return true
            }
            MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP -> {
                val index = event.actionIndex
                if (event.getPointerId(index) == aimingPointerId) {
                    aimingPointerId = MotionEvent.INVALID_POINTER_ID
                    aiming = false
                    listener.onAimChanged(locked)
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                aimingPointerId = MotionEvent.INVALID_POINTER_ID
                aiming = false
                listener.onAimChanged(locked)
                invalidate()
                return true
            }
        }
        return true
    }

    private fun isInCircle(x: Float, y: Float, center: PointF, radius: Float): Boolean =
        kotlin.math.hypot(x - center.x, y - center.y) <= radius
}
