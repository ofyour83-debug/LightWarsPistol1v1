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

    // Aim, Tilt & Recoil Animation State
    private var isAiming = false
    private var aimProgress = 0f // 0f = hipfire, 1f = ADS center
    private var recoilOffset = 0f
    private var recoilKickAngle = 0f
    private var muzzleFlashAlpha = 0

    // Pistol Bitmap ('pistol.png' in res/drawable)
    private var pistolBitmap: Bitmap? = null

    // Button Coordinates
    private var aimBtnCenter = PointF()
    private var fireBtnCenter = PointF()
    private var reloadBtnRect = RectF()
    private var lockBtnRect = RectF()
    private var aimBtnRadius = 105f
    private var fireBtnRadius = 118f

    // Paints
    private val hudPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 32f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val btnStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(190, 255, 255, 255)
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
    }
    private val btnFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(55, 0, 0, 0)
        style = Paint.Style.FILL
    }
    private val crosshairPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(230, 255, 255, 255)
        strokeWidth = 3.5f
        style = Paint.Style.STROKE
    }
    private val flashPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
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

        // Smooth Animation Interpolation
        val targetAim = if (isAiming) 1f else 0f
        aimProgress += (targetAim - aimProgress) * 0.22f
        recoilOffset *= 0.75f
        recoilKickAngle *= 0.75f
        if (muzzleFlashAlpha > 0) {
            muzzleFlashAlpha = (muzzleFlashAlpha - 40).coerceAtLeast(0)
        }

        // 1. Center Crosshair
        drawCrosshair(canvas, w / 2f, h / 2f)

        // 2. Light Wars AR Angle Pistol & Muzzle Flash
        drawPistol(canvas, w, h)

        // 3. Top Round Pill & Side Bars
        drawTopHUD(canvas, w)
        drawSideBars(canvas, w, h)

        // 4. Exact Proportions AIM, LOCK, FIRE, RELOAD Buttons
        drawControls(canvas, w, h)

        postInvalidateOnAnimation()
    }

    private fun drawCrosshair(canvas: Canvas, cx: Float, cy: Float) {
        val gap = (16f - aimProgress * 7f) + recoilOffset * 0.35f
        val len = 14f
        crosshairPaint.color = if (isAiming) Color.argb(240, 120, 255, 180) else Color.argb(220, 255, 255, 255)

        // 4 ticks + center dot
        canvas.drawLine(cx - gap - len, cy, cx - gap, cy, crosshairPaint)
        canvas.drawLine(cx + gap, cy, cx + gap + len, cy, crosshairPaint)
        canvas.drawLine(cx, cy - gap - len, cx, cy - gap, crosshairPaint)
        canvas.drawLine(cx, cy + gap, cx, cy + gap + len, crosshairPaint)
        canvas.drawCircle(cx, cy, 2.8f, crosshairPaint)
    }

    private fun drawPistol(canvas: Canvas, w: Float, h: Float) {
        // Light Wars AR exact scale & center-bottom tactical angle
        val gunHeight = h * (0.50f + aimProgress * 0.07f)
        val hipCenterX = w * 0.535f // Slightly right of center in hip-fire
        val adsCenterX = w * 0.500f // Dead center when aiming
        val currentX = hipCenterX + (adsCenterX - hipCenterX) * aimProgress

        // Subtle perspective tilt (-6 degrees in hip-fire -> 0 degrees in ADS)
        val tiltDegrees = -6f * (1f - aimProgress) - recoilKickAngle

        // Bottom anchor extends slightly past bottom edge so wrist never looks cut off
        val bottomY = h + (h * 0.04f) - (aimProgress * h * 0.05f) + recoilOffset
        val muzzleY = bottomY - gunHeight * 0.82f

        // Muzzle Flash behind barrel tip
        if (muzzleFlashAlpha > 0) {
            flashPaint.shader = RadialGradient(
                currentX, muzzleY, 130f,
                intArrayOf(
                    Color.argb(muzzleFlashAlpha, 255, 250, 210),
                    Color.argb(muzzleFlashAlpha / 2, 255, 140, 20),
                    Color.TRANSPARENT
                ),
                null, Shader.TileMode.CLAMP
            )
            canvas.drawCircle(currentX, muzzleY, 130f, flashPaint)
        }

        canvas.save()
        canvas.rotate(tiltDegrees, currentX, bottomY)

        val bmp = pistolBitmap
        if (bmp != null) {
            val aspect = bmp.width.toFloat() / bmp.height.toFloat()
            val gunWidth = gunHeight * aspect
            val left = currentX - gunWidth / 2f
            val top = bottomY - gunHeight
            val destRect = RectF(left, top, left + gunWidth, bottomY)
            canvas.drawBitmap(bmp, null, destRect, null)
        } else {
            // Clean tactical fallback pistol silhouette with glowing green iron sights
            val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(32, 35, 40) }
            val slidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(52, 56, 64) }
            val sightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(80, 255, 120) }

            val gunW = gunHeight * 0.21f
            val topY = bottomY - gunHeight * 0.78f
            canvas.drawRoundRect(currentX - gunW / 2f, topY, currentX + gunW / 2f, bottomY, 16f, 16f, bodyPaint)
            canvas.drawRoundRect(currentX - gunW * 0.42f, topY + 6f, currentX + gunW * 0.42f, topY + gunHeight * 0.35f, 10f, 10f, slidePaint)

            // 3-Dot Green Tritium Sights
            canvas.drawCircle(currentX - 16f, topY + 14f, 4.5f, sightPaint)
            canvas.drawCircle(currentX + 16f, topY + 14f, 4.5f, sightPaint)
            canvas.drawCircle(currentX, topY - 2f, 4.5f, sightPaint)
        }

        canvas.restore()
    }

    private fun drawTopHUD(canvas: Canvas, w: Float) {
        val pillW = 310f
        val pillH = 48f
        val left = (w - pillW) / 2f
        val top = 24f

        barPaint.color = Color.argb(140, 15, 15, 18)
        canvas.drawRoundRect(left, top, left + pillW, top + pillH, 24f, 24f, barPaint)

        // Thin red round progress accent under pill (like Light Wars AR)
        barPaint.color = Color.argb(200, 230, 55, 55)
        val progressW = (pillW - 40f) * (currentRound.toFloat() / totalRounds)
        canvas.drawRect(left + 20f, top + pillH + 4f, left + 20f + progressW, top + pillH + 7f, barPaint)

        hudPaint.textAlign = Paint.Align.CENTER
        hudPaint.textSize = 26f
        val roundText = "$myScore  •  $totalRounds ROUNDS  •  $enemyScore"
        canvas.drawText(roundText, w / 2f, top + 33f, hudPaint)
    }

    private fun drawSideBars(canvas: Canvas, w: Float, h: Float) {
        val barTop = h * 0.25f
        val barBottom = h * 0.63f
        val barHeight = barBottom - barTop

        // Left: Thin White Health Line + Number
        val leftX = w * 0.055f
        hudPaint.textAlign = Paint.Align.CENTER
        hudPaint.textSize = 26f
        canvas.drawText("$health", leftX, barTop - 16f, hudPaint)

        barPaint.color = Color.argb(70, 255, 255, 255)
        canvas.drawRect(leftX - 2.5f, barTop, leftX + 2.5f, barBottom, barPaint)

        barPaint.color = if (health > 30) Color.WHITE else Color.rgb(255, 70, 70)
        val filledH = barHeight * (health / 100f)
        canvas.drawRect(leftX - 3.5f, barBottom - filledH, leftX + 3.5f, barBottom, barPaint)

        // Right: Segmented Vertical Bullet Bar + Number
        val rightX = w * 0.945f
        canvas.drawText("$currentAmmo", rightX, barTop - 16f, hudPaint)

        val segGap = 5f
        val segH = (barHeight - segGap * (maxAmmo - 1)) / maxAmmo
        for (i in 0 until maxAmmo) {
            val segBottom = barBottom - i * (segH + segGap)
            val segTop = segBottom - segH
            barPaint.color = if (i < currentAmmo) Color.WHITE else Color.argb(55, 255, 255, 255)
            canvas.drawRect(rightX - 7f, segTop, rightX + 7f, segBottom, barPaint)
        }
    }

    private fun drawControls(canvas: Canvas, w: Float, h: Float) {
        aimBtnRadius = h * 0.105f
        fireBtnRadius = h * 0.118f

        // Bottom-Left: AIM Circle + LOCK Pill above it
        aimBtnCenter.set(w * 0.105f, h * 0.83f)
        btnFillPaint.color = if (isAiming) Color.argb(110, 255, 255, 255) else Color.argb(55, 0, 0, 0)
        canvas.drawCircle(aimBtnCenter.x, aimBtnCenter.y, aimBtnRadius, btnFillPaint)
        canvas.drawCircle(aimBtnCenter.x, aimBtnCenter.y, aimBtnRadius, btnStrokePaint)
        hudPaint.textSize = 26f
        canvas.drawText("AIM", aimBtnCenter.x, aimBtnCenter.y + 9f, hudPaint)

        val pillW = 115f
        val pillH = 40f
        lockBtnRect.set(
            aimBtnCenter.x - pillW / 2f,
            aimBtnCenter.y - aimBtnRadius - 56f,
            aimBtnCenter.x + pillW / 2f,
            aimBtnCenter.y - aimBtnRadius - 16f
        )
        btnFillPaint.color = Color.argb(65, 0, 0, 0)
        canvas.drawRoundRect(lockBtnRect, 20f, 20f, btnFillPaint)
        canvas.drawRoundRect(lockBtnRect, 20f, 20f, btnStrokePaint)
        hudPaint.textSize = 20f
        canvas.drawText("LOCK", lockBtnRect.centerX(), lockBtnRect.centerY() + 7f, hudPaint)

        // Bottom-Right: FIRE Circle + RELOAD Pill above it
        fireBtnCenter.set(w * 0.895f, h * 0.83f)
        btnFillPaint.color = Color.argb(65, 0, 0, 0)
        canvas.drawCircle(fireBtnCenter.x, fireBtnCenter.y, fireBtnRadius, btnFillPaint)
        canvas.drawCircle(fireBtnCenter.x, fireBtnCenter.y, fireBtnRadius, btnStrokePaint)
        hudPaint.textSize = 26f
        canvas.drawText("FIRE", fireBtnCenter.x, fireBtnCenter.y + 9f, hudPaint)

        val relW = 125f
        reloadBtnRect.set(
            fireBtnCenter.x - relW / 2f,
            fireBtnCenter.y - fireBtnRadius - 56f,
            fireBtnCenter.x + relW / 2f,
            fireBtnCenter.y - fireBtnRadius - 16f
        )
        canvas.drawRoundRect(reloadBtnRect, 20f, 20f, btnFillPaint)
        canvas.drawRoundRect(reloadBtnRect, 20f, 20f, btnStrokePaint)
        hudPaint.textSize = 20f
        canvas.drawText("RELOAD", reloadBtnRect.centerX(), reloadBtnRect.centerY() + 7f, hudPaint)
    }

    // Actions
    fun fireShot(): Boolean {
        if (currentAmmo <= 0) return false
        currentAmmo--
        recoilOffset = 48f + Random.nextFloat() * 12f
        recoilKickAngle = 3.5f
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
        hypot(x - fireBtnCenter.x, y - fireBtnCenter.y) <= fireBtnRadius * 1.25f

    fun isAimButtonTouched(x: Float, y: Float): Boolean =
        hypot(x - aimBtnCenter.x, y - aimBtnCenter.y) <= aimBtnRadius * 1.25f

    fun isReloadButtonTouched(x: Float, y: Float): Boolean =
        reloadBtnRect.contains(x, y)
}
