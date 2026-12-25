package com.lightwars.pistol

import android.app.Activity
import android.graphics.Color
import android.opengl.GLSurfaceView
import android.opengl.GLU
import android.opengl.Matrix
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import android.widget.FrameLayout
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.*
import kotlin.random.Random

class MainActivity : Activity() {
    private lateinit var glView: GLSurfaceView
    private lateinit var overlayView: GameOverlayView
    private val handler = Handler(Looper.getMainLooper())

    private var playerYaw = 0f
    private var playerPitch = 0f

    private var enemyX = 0f
    private var enemyY = 0f
    private var enemyZ = -14f
    private var enemyMoveDir = 1f
    private var enemyMoveTimer = 0f
    private var enemyShootCooldown = 1.6f

    private var ammo = 12
    private val maxAmmo = 12
    private var isReloading = false
    private var playerHp = 100
    private var enemyHp = 100
    private var playerScore = 0
    private var enemyScore = 0
    private var roundNum = 1
    private var isAimLocked = false
    private var isMatchOver = false
    private var isRoundTransition = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val root = FrameLayout(this)
        glView = GLSurfaceView(this)
        glView.setEGLContextClientVersion(1)
        glView.setRenderer(ArenaRenderer())
        glView.renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY

        overlayView = GameOverlayView(this)

        root.addView(glView)
        root.addView(overlayView)
        setContentView(root)

        setupControls()
        syncHud()
    }

    private fun setupControls() {
        overlayView.onDragAim = { dx, dy ->
            if (!isMatchOver) {
                if (isAimLocked) {
                    isAimLocked = false
                    overlayView.isAimLocked = false
                }
                val sensitivity = 0.14f
                playerYaw = (playerYaw + dx * sensitivity).coerceIn(-75f, 75f)
                playerPitch = (playerPitch - dy * sensitivity).coerceIn(-45f, 45f)
            }
        }

        overlayView.onLockClicked = {
            if (!isMatchOver) {
                isAimLocked = !isAimLocked
                overlayView.isAimLocked = isAimLocked
                if (isAimLocked) {
                    snapAimToEnemy()
                }
                overlayView.invalidate()
            }
        }

        overlayView.onReloadClicked = {
            startReload()
        }

        overlayView.onFireClicked = {
            fireShot()
        }

        overlayView.onRematchClicked = {
            resetMatch()
        }
    }

    private fun snapAimToEnemy() {
        val targetY = enemyY + 1.35f
        val distXZ = hypot(enemyX.toDouble(), enemyZ.toDouble()).toFloat().coerceAtLeast(0.1f)
        playerYaw = Math.toDegrees(atan2(enemyX.toDouble(), (-enemyZ).toDouble())).toFloat()
        playerPitch = Math.toDegrees(atan2((targetY - 1.5f).toDouble(), distXZ.toDouble())).toFloat()
    }

    private fun startReload() {
        if (isReloading || ammo == maxAmmo || isMatchOver) return
        isReloading = true
        syncHud()
        handler.postDelayed({
            ammo = maxAmmo
            isReloading = false
            syncHud()
        }, 1150L)
    }

    private fun fireShot() {
        if (isMatchOver || isRoundTransition) return
        if (isReloading) return
        if (ammo <= 0) {
            startReload()
            return
        }

        ammo--
        val cx = overlayView.width / 2f
        val cy = overlayView.height / 2f
        overlayView.triggerShotEffect(cx, cy)

        if (isAimLocked) {
            snapAimToEnemy()
        }

        val yawRad = Math.toRadians(playerYaw.toDouble())
        val pitchRad = Math.toRadians(playerPitch.toDouble())
        val dirX = (sin(yawRad) * cos(pitchRad)).toFloat()
        val dirY = sin(pitchRad).toFloat()
        val dirZ = (-cos(yawRad) * cos(pitchRad)).toFloat()

        val t = if (abs(dirZ) > 0.001f) enemyZ / dirZ else -1f
        if (t > 0f) {
            val hitX = dirX * t
            val hitY = 1.5f + dirY * t
            val dx = abs(hitX - enemyX)
            val headCenterY = enemyY + 1.72f
            val bodyCenterY = enemyY + 1.05f

            when {
                dx <= 0.34f && abs(hitY - headCenterY) <= 0.30f -> {
                    overlayView.triggerHitMarker(cx, cy, true)
                    damageEnemy(55)
                }
                dx <= 0.52f && abs(hitY - bodyCenterY) <= 0.65f -> {
                    overlayView.triggerHitMarker(cx, cy, false)
                    damageEnemy(28)
                }
            }
        }

        playerPitch = (playerPitch + 1.4f).coerceIn(-45f, 45f)
        syncHud()

        if (ammo == 0 && !isMatchOver && !isRoundTransition) {
            startReload()
        }
    }

    private fun damageEnemy(amount: Int) {
        if (isRoundTransition || isMatchOver) return
        enemyHp = (enemyHp - amount).coerceAtLeast(0)
        syncHud()
        if (enemyHp == 0) {
            playerScore++
            onRoundEnded(true)
        }
    }

    private fun damagePlayer(amount: Int) {
        if (isRoundTransition || isMatchOver) return
        playerHp = (playerHp - amount).coerceAtLeast(0)
        overlayView.triggerDamageFlash()
        syncHud()
        if (playerHp == 0) {
            enemyScore++
            onRoundEnded(false)
        }
    }

    private fun onRoundEnded(playerWonRound: Boolean) {
        isRoundTransition = true
        isAimLocked = false
        syncHud()

        if (playerScore >= 3 || enemyScore >= 3) {
            isMatchOver = true
            overlayView.isMatchOver = true
            overlayView.roundStatusBanner = null
            overlayView.endBannerText = if (playerScore >= 3) "VICTORY! ($playerScore - $enemyScore)" else "DEFEAT ($playerScore - $enemyScore)"
            overlayView.invalidate()
            return
        }

        overlayView.roundStatusBanner = if (playerWonRound) "ROUND $roundNum WON!" else "ROUND $roundNum LOST!"
        overlayView.invalidate()

        handler.postDelayed({
            roundNum++
            startNewRound()
        }, 1800L)
    }

    private fun startNewRound() {
        playerHp = 100
        enemyHp = 100
        ammo = maxAmmo
        isReloading = false
        isRoundTransition = false
        isAimLocked = false
        enemyX = Random.nextFloat() * 6f - 3f
        enemyZ = -13f - Random.nextFloat() * 4f
        enemyShootCooldown = 1.4f
        overlayView.roundStatusBanner = null
        syncHud()
    }

    private fun resetMatch() {
        playerScore = 0
        enemyScore = 0
        roundNum = 1
        isMatchOver = false
        overlayView.isMatchOver = false
        overlayView.endBannerText = null
        startNewRound()
    }

    private fun syncHud() {
        overlayView.ammoCount = ammo
        overlayView.maxAmmo = maxAmmo
        overlayView.isReloading = isReloading
        overlayView.playerHealth = playerHp
        overlayView.enemyHealth = enemyHp
        overlayView.playerScore = playerScore
        overlayView.enemyScore = enemyScore
        overlayView.roundNumber = roundNum
        overlayView.isAimLocked = isAimLocked
        overlayView.invalidate()
    }

    override fun onResume() {
        super.onResume()
        glView.onResume()
    }

    override fun onPause() {
        super.onPause()
        glView.onPause()
    }

    private inner class ArenaRenderer : GLSurfaceView.Renderer {
        private var lastFrameTime = System.nanoTime()

        private val cubeVertices = floatArrayOf(
            -0.5f, 0f, -0.5f,  0.5f, 0f, -0.5f,  0.5f, 1f, -0.5f, -0.5f, 1f, -0.5f,
            -0.5f, 0f,  0.5f,  0.5f, 0f,  0.5f,  0.5f, 1f,  0.5f, -0.5f, 1f,  0.5f
        )
        private val cubeIndices = byteArrayOf(
            0, 1, 2, 0, 2, 3,
            4, 5, 6, 4, 6, 7,
            0, 4, 7, 0, 7, 3,
            1, 5, 6, 1, 6, 2,
            3, 2, 6, 3, 6, 7,
            0, 1, 5, 0, 5, 4
        )
        private val vertexBuffer: FloatBuffer = ByteBuffer.allocateDirect(cubeVertices.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
                put(cubeVertices)
                position(0)
            }
        private val indexBuffer: ByteBuffer = ByteBuffer.allocateDirect(cubeIndices.size)
            .apply {
                put(cubeIndices)
                position(0)
            }

        override fun onSurfaceCreated(gl: GL10, config: EGLConfig) {
            gl.glClearColor(0.11f, 0.14f, 0.20f, 1f)
            gl.glEnable(GL10.GL_DEPTH_TEST)
            gl.glEnableClientState(GL10.GL_VERTEX_ARRAY)
        }

        override fun onSurfaceChanged(gl: GL10, width: Int, height: Int) {
            gl.glViewport(0, 0, width, height)
            gl.glMatrixMode(GL10.GL_PROJECTION)
            gl.glLoadIdentity()
            val ratio = width.toFloat() / height.coerceAtLeast(1).toFloat()
            GLU.gluPerspective(gl, 62f, ratio, 0.1f, 80f)
            gl.glMatrixMode(GL10.GL_MODELVIEW)
        }

        override fun onDrawFrame(gl: GL10) {
            val now = System.nanoTime()
            val dt = ((now - lastFrameTime) / 1_000_000_000.0).toFloat().coerceIn(0f, 0.05f)
            lastFrameTime = now

            updateBot(dt)

            gl.glClear(GL10.GL_COLOR_BUFFER_BIT or GL10.GL_DEPTH_BUFFER_BIT)
            gl.glLoadIdentity()

            val yawRad = Math.toRadians(playerYaw.toDouble())
            val pitchRad = Math.toRadians(playerPitch.toDouble())
            val lookX = (sin(yawRad) * cos(pitchRad)).toFloat()
            val lookY = 1.5f + sin(pitchRad).toFloat()
            val lookZ = (-cos(yawRad) * cos(pitchRad)).toFloat()
            GLU.gluLookAt(gl, 0f, 1.5f, 0f, lookX, lookY, lookZ, 0f, 1f, 0f)

            // Arena Floor
            drawBox(gl, 0f, -0.2f, -12f, 22f, 0.2f, 28f, 0.22f, 0.25f, 0.30f)
            // Back & Side Walls
            drawBox(gl, 0f, 0f, -25f, 22f, 4.5f, 0.5f, 0.16f, 0.19f, 0.25f)
            drawBox(gl, -11f, 0f, -12f, 0.5f, 4.5f, 28f, 0.18f, 0.21f, 0.27f)
            drawBox(gl, 11f, 0f, -12f, 0.5f, 4.5f, 28f, 0.18f, 0.21f, 0.27f)
            // Cover Pillars
            drawBox(gl, -4.5f, 0f, -10f, 1.6f, 2.2f, 1.6f, 0.30f, 0.34f, 0.40f)
            drawBox(gl, 4.5f, 0f, -10f, 1.6f, 2.2f, 1.6f, 0.30f, 0.34f, 0.40f)

            // Enemy Bot Body & Head
            if (enemyHp > 0) {
                drawBox(gl, enemyX, enemyY, enemyZ, 0.85f, 1.45f, 0.55f, 0.85f, 0.22f, 0.22f)
                drawBox(gl, enemyX, enemyY + 1.48f, enemyZ, 0.46f, 0.46f, 0.46f, 0.96f, 0.76f, 0.62f)
            }
        }

        private fun updateBot(dt: Float) {
            if (isMatchOver || isRoundTransition || enemyHp <= 0) return

            enemyMoveTimer -= dt
            if (enemyMoveTimer <= 0f) {
                enemyMoveDir = if (Random.nextBoolean()) 1f else -1f
                enemyMoveTimer = 0.8f + Random.nextFloat() * 1.1f
            }

            enemyX += enemyMoveDir * 3.4f * dt
            if (enemyX > 6.5f) {
                enemyX = 6.5f
                enemyMoveDir = -1f
            } else if (enemyX < -6.5f) {
                enemyX = -6.5f
                enemyMoveDir = 1f
            }

            if (isAimLocked) {
                handler.post {
                    snapAimToEnemy()
                }
            }

            enemyShootCooldown -= dt
            if (enemyShootCooldown <= 0f) {
                enemyShootCooldown = 1.3f + Random.nextFloat() * 0.9f
                if (Random.nextFloat() < 0.55f) {
                    val dmg = 14 + Random.nextInt(9)
                    handler.post {
                        damagePlayer(dmg)
                    }
                }
            }
        }

        private fun drawBox(
            gl: GL10,
            x: Float,
            y: Float,
            z: Float,
            sx: Float,
            sy: Float,
            sz: Float,
            r: Float,
            g: Float,
            b: Float
        ) {
            gl.glPushMatrix()
            gl.glTranslatef(x, y, z)
            gl.glScalef(sx, sy, sz)
            gl.glColor4f(r, g, b, 1f)
            gl.glVertexPointer(3, GL10.GL_FLOAT, 0, vertexBuffer)
            gl.glDrawElements(GL10.GL_TRIANGLES, cubeIndices.size, GL10.GL_UNSIGNED_BYTE, indexBuffer)
            gl.glPopMatrix()
        }
    }
}
