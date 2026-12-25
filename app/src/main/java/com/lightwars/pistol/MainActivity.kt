package com.example.lightwarsar // Apne project ka package name yahan rakhein

import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.View
import kotlin.math.hypot
import kotlin.random.Random

class GameOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    // Game State
    private var maxAmmo = 15
    private var currentAmmo = 15
    private var health = 100
    private var myScore = 0
    private var enemyScore = 0
    private var currentRound = 1
    private val totalRounds = 10

    // Aim & Recoil Animation State
    private var isAiming = false
    private var aimProgress = 0f // 0f = hipfire, 1f = aimed
    private var recoilOffset = 0f
    private var muzzleFlashAlpha = 0

    // Pistol Bitmap (Apne drawable folder mein pistol ki image 'pistol' naam se rakhein)
    private var pistolBitmap: Bitmap? = null

    // Button Coordinates
    private var aimBtnCenter = PointF()
    private var fireBtnCenter = PointF()
    private var reloadBtnRect = RectF()
    private var btnRadius = 110f

    // Paints
    private val hudPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 36f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val btnStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(200, 255, 255, 255)
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }
    private val btnFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(60, 0, 0, 0)
        style = Paint.Style.FILL
    }
    private val crosshairPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.GREEN
        strokeWidth = 4f
        style = Paint.Style.STROKE
    }
    private val flashPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        // Drawable se 'pistol' load karne ki koshish (agar naam alag ho toh yahan badal lein)
        val resId = context.resources.getIdentifier("pistol", "drawable", context.packageName)
        if (resId != 0) {
            pistolBitmap = BitmapFactory.decodeResource(resources, resId)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w == 0f || h == 0f) return

        // Smooth Animation Updates
        val targetAim = if (isAiming) 1f else 0f
        aimProgress += (targetAim - aimProgress) * 0.2f
        recoilOffset *= 0.78f
        if (muzzleFlashAlpha > 0) muzzleFlashAlpha = (muzzleFlashAlpha - 35).coerceAtLeast(0)

        // 1. Draw Crosshair (Center)
        drawCrosshair(canvas, w / 2f, h / 2f)

        // 2. Draw Pistol & Muzzle Flash
        drawPistol(canvas, w, h)

        // 3. Draw Top Round Pill & Health/Ammo Bars
        drawTopHUD(canvas, w, h)
        drawSideBars(canvas, w, h)

        // 4. Draw AIM, FIRE, RELOAD Buttons
        drawControls(canvas, w, h)

        // Continuous smooth refresh
        postInvalidateOnAnimation()
    }

    private fun drawCrosshair(canvas: Canvas, cx: Float, cy: Float) {
        val gap = if (isAiming) 10f else 22f + recoilOffset * 0.4f
        val len = 18f
        crosshairPaint.color = if (isAiming) Color.CYAN else Color.GREEN

        canvas.drawLine(cx - gap - len, cy, cx - gap, cy, crosshairPaint)
        canvas.drawLine(cx + gap, cy, cx + gap + len, cy, crosshairPaint)
        canvas.drawLine(cx, cy - gap - len, cx, cy - gap, crosshairPaint)
        canvas.drawLine(cx, cy + gap, cx, cy + gap + len, crosshairPaint)
        canvas.drawCircle(cx, cy, 3f, crosshairPaint)
    }

    private fun drawPistol(canvas: Canvas, w: Float, h: Float) {
        // Fixed Scale relative to screen height so it never looks tiny or oversized
        val targetHeight = h * (0.55f + aimProgress * 0.08f)
        val hipX = w * 0.62f
        val aimX = w * 0.50f
        val currentCenterX = hipX + (aimX - hipX) * aimProgress

        val baseBottomY = h + 30f + recoilOffset
        val muzzleY = baseBottomY - targetHeight * 0.78f

        // Muzzle Flash effect on fire
        if (muzzleFlashAlpha > 0) {
            flashPaint.shader = RadialGradient(
                currentCenterX, muzzleY, 140f,
                intArrayOf(
                    Color.argb(muzzleFlashAlpha, 255, 255, 220),
                    Color.argb(muzzleFlashAlpha / 2, 255, 160, 0),
                    Color.TRANSPARENT
                ),
                null, Shader.TileMode.CLAMP
            )
            canvas.drawCircle(currentCenterX, muzzleY, 140f, flashPaint)
        }

        val bmp = pistolBitmap
        if (bmp != null) {
            val aspect = bmp.width.toFloat() / bmp.height.toFloat()
            val targetWidth = targetHeight * aspect
            val left = currentCenterX - targetWidth / 2f
            val top = baseBottomY - targetHeight
            val destRect = RectF(left, top, left + targetWidth, baseBottomY)
            canvas.drawBitmap(bmp, null, destRect, null)
        } else {
            // Fallback sleek tactical pistol silhouette if drawable isn't named 'pistol'
            val gunPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(35, 38, 42) }
            val sightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.GREEN }
            val gunW = targetHeight * 0.24f
            val topY = baseBottomY - targetHeight * 0.75f
            canvas.drawRoundRect(
                currentCenterX - gunW / 2f, topY,
                currentCenterX + gunW / 2f, baseBottomY, 18f, 18f, gunPaint
            )
            // Glowing green iron sights
            canvas.drawCircle(currentCenterX - 18f, topY + 12f, 5f, sightPaint)
            canvas.drawCircle(currentCenterX + 18f, topY + 12f, 5f, sightPaint)
            canvas.drawCircle(currentCenterX, topY - 4f, 5f, sightPaint)
        }
    }

    private fun drawTopHUD(canvas: Canvas, w: Float, h: Float) {
        val pillW = 340f
        val pillH = 54f
        val left = (w - pillW) / 2f
        val top = 28f

        barPaint.color = Color.argb(150, 20, 20, 20)
        canvas.drawRoundRect(left, top, left + pillW, top + pillH, 27f, 27f, barPaint)

        hudPaint.textAlign = Paint.Align.CENTER
        hudPaint.textSize = 30f
        val roundText = "$myScore  •  $currentRound / $totalRounds ROUNDS  •  $enemyScore"
        canvas.drawText(roundText, w / 2f, top + 37f, hudPaint)
    }

    private fun drawSideBars(canvas: Canvas, w: Float, h: Float) {
        // Left: Health Bar
        val leftX = 65f
        val barTop = h * 0.24f
        val barBottom = h * 0.65f
        val barHeight = barBottom - barTop

        hudPaint.textAlign = Paint.Align.CENTER
        hudPaint.textSize = 30f
        canvas.drawText("$health", leftX, barTop - 18f, hudPaint)

        barPaint.color = Color.argb(90, 255, 255, 255)
        canvas.drawRect(leftX - 4f, barTop, leftX + 4f, barBottom, barPaint)

        barPaint.color = if (health > 30) Color.WHITE else Color.RED
        val filledH = barHeight * (health / 100f)
        canvas.drawRect(leftX - 5f, barBottom - filledH, leftX + 5f, barBottom, barPaint)

        // Right: Ammo Segments
        val rightX = w - 65f
        canvas.drawText("$currentAmmo", rightX, barTop - 18f, hudPaint)

        val segGap = 6f
        val segH = (barHeight - segGap * (maxAmmo - 1)) / maxAmmo
        for (i in 0 until maxAmmo) {
            val segBottom = barBottom - i * (segH + segGap)
            val segTop = segBottom - segH
            barPaint.color = if (i < currentAmmo) Color.WHITE else Color.argb(70, 255, 255, 255)
            canvas.drawRect(rightX - 8f, segTop, rightX + 8f, segBottom, barPaint)
        }
    }

    private fun drawControls(canvas: Canvas, w: Float, h: Float) {
        btnRadius = h * 0.11f

        // Left: AIM Button
        aimBtnCenter.set(w * 0.11f, h * 0.82f)
        btnFillPaint.color = if (isAiming) Color.argb(120, 0, 200, 255) else Color.argb(70, 0, 0, 0)
        canvas.drawCircle(aimBtnCenter.x, aimBtnCenter.y, btnRadius, btnFillPaint)
        canvas.drawCircle(aimBtnCenter.x, aimBtnCenter.y, btnRadius, btnStrokePaint)
        hudPaint.textSize = 30f
        canvas.drawText("AIM", aimBtnCenter.x, aimBtnCenter.y + 10f, hudPaint)

        // Right: FIRE Button
        fireBtnCenter.set(w * 0.89f, h * 0.82f)
        btnFillPaint.color = Color.argb(80, 255, 50, 50)
        canvas.drawCircle(fireBtnCenter.x, fireBtnCenter.y, btnRadius * 1.12f, btnFillPaint)
        canvas.drawCircle(fireBtnCenter.x, fireBtnCenter.y, btnRadius * 1.12f, btnStrokePaint)
        canvas.drawText("FIRE", fireBtnCenter.x, fireBtnCenter.y + 10f, hudPaint)

        // Above Fire: RELOAD Pill
        val relW = 140f
        val relH = 48f
        val relX = fireBtnCenter.x - relW / 2f
        val relY = fireBtnCenter.y - btnRadius * 1.12f - 70f
        reloadBtnRect.set(relX, relY, relX + relW, relY + relH)

        btnFillPaint.color = Color.argb(100, 0, 0, 0)
        canvas.drawRoundRect(reloadBtnRect, 24f, 24f, btnFillPaint)
        canvas.drawRoundRect(reloadBtnRect, 24f, 24f, btnStrokePaint)
        hudPaint.textSize = 24f
        canvas.drawText("RELOAD", reloadBtnRect.centerX(), reloadBtnRect.centerY() + 8f, hudPaint)
    }

    // Actions
    fun fireShot(): Boolean {
        if (currentAmmo <= 0) return false
        currentAmmo--
        recoilOffset = 65f + Random.nextFloat() * 15f
        muzzleFlashAlpha = 255
        return true
    }

    fun toggleAim() {
        isAiming = !isAiming
    }

    fun reloadAmmo() {
        currentAmmo = maxAmmo
    }

    // Touch Hit-Testing
    fun isFireButtonTouched(x: Float, y: Float): Boolean =
        hypot(x - fireBtnCenter.x, y - fireBtnCenter.y) <= btnRadius * 1.3f

    fun isAimButtonTouched(x: Float, y: Float): Boolean =
        hypot(x - aimBtnCenter.x, y - aimBtnCenter.y) <= btnRadius * 1.2f

    fun isReloadButtonTouched(x: Float, y: Float): Boolean =
        reloadBtnRect.contains(x, y)
}
