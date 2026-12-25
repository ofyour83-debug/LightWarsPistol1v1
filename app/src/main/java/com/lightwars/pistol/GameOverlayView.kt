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

    // One-time manual enemy mark, sticky across rounds/respawns until UNMARK or full reset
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
        
