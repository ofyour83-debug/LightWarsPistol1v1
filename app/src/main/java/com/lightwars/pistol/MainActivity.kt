package com.lightwars.pistol

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.*
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.*
import android.util.TypedValue
import android.view.*
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.hypot
import kotlin.math.sin

class MainActivity : AppCompatActivity() {

    private lateinit var rootLayout: FrameLayout
    private lateinit var cameraPreview: PreviewView
    private lateinit var gameOverlay: GameOverlayView
    private lateinit var lobbyLayout: LinearLayout
    private lateinit var statusText: TextView

    private lateinit var cameraExecutor: ExecutorService
    private var cameraControl: CameraControl? = null
    private var isTorchOn = false

    // Network (1v1 Wi-Fi / Hotspot Multiplayer)
    private var nsdManager: NsdManager? = null
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var serverSocket: ServerSocket? = null
    private var clientSocket: Socket? = null
    private var outWriter: PrintWriter? = null
    private val serviceType = "_lightwars._tcp."
    private val serviceName = "LightWarsPistolRoom"

    // Game State
    private var isHost = false
    private var isGameRunning = false
    private var myHealth = 100
    private var enemyHealth = 100
    private var ammo = 12
    private val maxAmmo = 12
    private var isReloading = false
    private var lastShotTime = 0L

    // Bright Torch Detection State
    @Volatile private var detectedLightX = -1f
    @Volatile private var detectedLightY = -1f
    @Volatile private var detectedLightRadius = 0f
    @Volatile private var isEnemyTorchVisible = false

    private val mainHandler = Handler(Looper.getMainLooper())
    private var toneGen: ToneGenerator? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        try {
            toneGen = ToneGenerator(AudioManager.STREAM_MUSIC, 95)
        } catch (_: Exception) {}

        cameraExecutor = Executors.newSingleThreadExecutor()
        setupUI()

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CAMERA), 101)
        } else {
            startCamera()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 101 && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startCamera()
        }
    }

    private fun setupUI() {
        rootLayout = FrameLayout(this)

        cameraPreview = PreviewView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
        rootLayout.addView(cameraPreview)

        gameOverlay = GameOverlayView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            visibility = View.GONE
        }
        rootLayout.addView(gameOverlay)

        // Lobby UI (1v1 Hotspot / Wi-Fi Setup)
        lobbyLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#CC0A0F1A"))
            setPadding(48, 48, 48, 48)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val title = TextView(this).apply {
            text = "LIGHT WARS\nPISTOL 1v1"
            setTextColor(Color.CYAN)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 34f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 24)
        }

        val instructions = TextView(this).apply {
            text = "1. Ek dost Hotspot on kare, doosra connect kare.\n2. Apne phone ki torch samne wale ke phone ki taraf rakhein.\n3. Scope se dost ki flashlight par aim karke FIRE dabayein!"
            setTextColor(Color.LTGRAY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 36)
        }

        val hostBtn = Button(this).apply {
            text = "CREATE 1v1 ROOM (HOST)"
            setBackgroundColor(Color.parseColor("#00BFA5"))
            setTextColor(Color.BLACK)
            typeface = Typeface.DEFAULT_BOLD
            setOnClickListener { startHost() }
        }

        val spacer = Space(this).apply {
            layoutParams = LinearLayout.LayoutParams(1, 24)
        }

        val joinBtn = Button(this).apply {
            text = "JOIN 1v1 ROOM (PLAYER 2)"
            setBackgroundColor(Color.parseColor("#FF6D00"))
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            setOnClickListener { startClientDiscovery() }
        }

        statusText = TextView(this).apply {
            text = "Ready to connect..."
            setTextColor(Color.YELLOW)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            gravity = Gravity.CENTER
            setPadding(0, 32, 0, 0)
        }

        lobbyLayout.addView(title)
        lobbyLayout.addView(instructions)
        lobbyLayout.addView(hostBtn)
        lobbyLayout.addView(spacer)
        lobbyLayout.addView(joinBtn)
        lobbyLayout.addView(statusText)

        rootLayout.addView(lobbyLayout)
        setContentView(rootLayout)
    }

    private fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)
        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()
            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(cameraPreview.surfaceProvider)
            }

            val imageAnalyzer = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also {
                    it.setAnalyzer(cameraExecutor) { imageProxy ->
                        analyzeFrameForFlashlight(imageProxy)
                    }
                }

            val cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
            try {
                cameraProvider.unbindAll()
                val camera = cameraProvider.bindToLifecycle(this, cameraSelector, preview, imageAnalyzer)
                cameraControl = camera.cameraControl
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun setTorch(enable: Boolean) {
        isTorchOn = enable
        try {
            cameraControl?.enableTorch(enable)
        } catch (_: Exception) {
            try {
                val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
                for (id in cm.cameraIdList) {
                    val chars = cm.getCameraCharacteristics(id)
                    if (chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true) {
                        cm.setTorchMode(id, enable)
                        break
                    }
                }
            } catch (_: Exception) {}
        }
    }

    // Detects bright flashlight spot in camera frame
    private fun analyzeFrameForFlashlight(image: ImageProxy) {
        val yPlane = image.planes[0]
        val buffer = yPlane.buffer
        val rowStride = yPlane.rowStride
        val pixelStride = yPlane.pixelStride
        val width = image.width
        val height = image.height

        var sumX = 0L
        var sumY = 0L
        var brightCount = 0

        // Sample every 4th pixel for 60 FPS speed
        for (y in 0 until height step 4) {
            for (x in 0 until width step 4) {
                val idx = y * rowStride + x * pixelStride
                if (idx < buffer.limit()) {
                    val luma = buffer.get(idx).toInt() and 0xFF
                    if (luma >= 245) {
                        sumX += x
                        sumY += y
                        brightCount++
                    }
                }
            }
        }

        if (brightCount in 3..600) {
            val normX = (sumX.toFloat() / brightCount) / width.toFloat()
            val normY = (sumY.toFloat() / brightCount) / height.toFloat()
            // Portrait camera rotation mapping (90 deg)
            detectedLightX = 1f - normY
            detectedLightY = normX
            detectedLightRadius = (brightCount * 1.5f).coerceIn(35f, 140f)
            isEnemyTorchVisible = true
        } else {
            isEnemyTorchVisible = false
        }

        image.close()
        mainHandler.post { gameOverlay.invalidate() }
    }

    // Host creates server socket and advertises via NSD
    private fun startHost() {
        isHost = true
        statusText.text = "Room ban gaya! Dost ke join karne ka intezar..."
        Thread {
            try {
                serverSocket = ServerSocket(0)
                val port = serverSocket!!.localPort
                registerNsdService(port)
                val socket = serverSocket!!.accept()
                setupConnectedSocket(socket)
            } catch (e: Exception) {
                mainHandler.post { statusText.text = "Error: ${e.message}" }
            }
        }.start()
    }

    private fun registerNsdService(port: Int) {
        nsdManager = getSystemService(Context.NSD_SERVICE) as NsdManager
        val serviceInfo = NsdServiceInfo().apply {
            serviceName = this@MainActivity.serviceName
            serviceType = this@MainActivity.serviceType
            setPort(port)
        }
        registrationListener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {}
            override fun onRegistrationFailed(info: NsdServiceInfo, code: Int) {}
            override fun onServiceUnregistered(info: NsdServiceInfo) {}
            override fun onUnregistrationFailed(info: NsdServiceInfo, code: Int) {}
        }
        nsdManager?.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, registrationListener)
    }

    private fun startClientDiscovery() {
        isHost = false
        statusText.text = "Dost ka room dhoond rahe hain..."
        nsdManager = getSystemService(Context.NSD_SERVICE) as NsdManager
        discoveryListener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {}
            override fun onServiceFound(service: NsdServiceInfo) {
                if (service.serviceType.contains("_lightwars")) {
                    nsdManager?.resolveService(service, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(info: NsdServiceInfo, code: Int) {}
                        override fun onServiceResolved(info: NsdServiceInfo) {
                            connectToHost(info.host, info.port)
                        }
                    })
                }
            }
            override fun onServiceLost(service: NsdServiceInfo) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, code: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String, code: Int) {}
        }
        nsdManager?.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, discoveryListener)
    }

    private fun connectToHost(host: InetAddress, port: Int) {
        Thread {
            try {
                val socket = Socket(host, port)
                setupConnectedSocket(socket)
            } catch (e: Exception) {
                mainHandler.post { statusText.text = "Connect failed: ${e.message}" }
            }
        }.start()
    }

    private fun setupConnectedSocket(socket: Socket) {
        clientSocket = socket
        outWriter = PrintWriter(socket.getOutputStream(), true)
        val reader = BufferedReader(InputStreamReader(socket.getInputStream()))

        mainHandler.post { startMatch() }

        Thread {
            try {
                while (true) {
                    val msg = reader.readLine() ?: break
                    handleNetworkMessage(msg)
                }
            } catch (_: Exception) {}
        }.start()
    }

    private fun sendNet(msg: String) {
        Thread {
            try {
                outWriter?.println(msg)
            } catch (_: Exception) {}
        }.start()
    }

    private fun handleNetworkMessage(msg: String) {
        mainHandler.post {
            when {
                msg.startsWith("HIT:") -> {
                    val dmg = msg.removePrefix("HIT:").toIntOrNull() ?: 25
                    myHealth = (myHealth - dmg).coerceAtLeast(0)
                    vibratePhone(180)
                    toneGen?.startTone(ToneGenerator.TONE_PROP_NACK, 150)
                    gameOverlay.triggerDamageFlash()
                    if (myHealth <= 0 && isGameRunning) {
                        isGameRunning = false
                        setTorch(false)
                        sendNet("DEAD")
                        gameOverlay.showEndResult("YOU LOST!")
                    }
                }
                msg == "DEAD" -> {
                    if (isGameRunning) {
                        isGameRunning = false
                        setTorch(false)
                        gameOverlay.showEndResult("VICTORY! 1v1 WON")
                    }
                }
                msg == "REMATCH" -> {
                    resetMatchStats()
                }
            }
            gameOverlay.invalidate()
        }
    }

    private fun startMatch() {
        lobbyLayout.visibility = View.GONE
        gameOverlay.visibility = View.VISIBLE
        resetMatchStats()
    }

    private fun resetMatchStats() {
        myHealth = 100
        enemyHealth = 100
        ammo = maxAmmo
        isReloading = false
        isGameRunning = true
        gameOverlay.endBannerText = null
        setTorch(true)
        gameOverlay.invalidate()
    }

    private fun firePistol() {
        if (!isGameRunning || isReloading) return
        val now = System.currentTimeMillis()
        if (now - lastShotTime < 220) return
        lastShotTime = now

        if (ammo <= 0) {
            reloadPistol()
            return
        }

        ammo--
        vibratePhone(45)
        toneGen?.startTone(ToneGenerator.TONE_PROP_BEEP, 80)
        gameOverlay.triggerMuzzleFlash()

        // Check if center crosshair aims at opponent's bright flashlight
        val w = gameOverlay.width.toFloat()
        val h = gameOverlay.height.toFloat()
        val cx = w / 2f
        val cy = h / 2f

        if (isEnemyTorchVisible && w > 0 && h > 0) {
            val lx = detectedLightX * w
            val ly = detectedLightY * h
            val dist = hypot(cx - lx, cy - ly)
            val hitThreshold = detectedLightRadius + 95f
            if (dist <= hitThreshold) {
                val dmg = 25
                enemyHealth = (enemyHealth - dmg).coerceAtLeast(0)
                sendNet("HIT:$dmg")
                gameOverlay.triggerHitMarker()
                toneGen?.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 120)
            }
        }

        if (ammo == 0) {
            reloadPistol()
        }
        gameOverlay.invalidate()
    }

    private fun reloadPistol() {
        if (isReloading) return
        isReloading = true
        gameOverlay.invalidate()
        mainHandler.postDelayed({
            ammo = maxAmmo
            isReloading = false
            toneGen?.startTone(ToneGenerator.TONE_PROP_ACK, 100)
            gameOverlay.invalidate()
        }, 1200)
    }

    private fun vibratePhone(ms: Long) {
        try {
            val vib = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(ms)
            }
        } catch (_: Exception) {}
    }

    override fun onDestroy() {
        super.onDestroy()
        setTorch(false)
        cameraExecutor.shutdown()
        try { serverSocket?.close() } catch (_: Exception) {}
        try { clientSocket?.close() } catch (_: Exception) {}
    }

    // Custom 3D-Perspective FPS Pistol & Tactical HUD View
    inner class GameOverlayView(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val pistolBitmap: Bitmap? = BitmapFactory.decodeResource(resources, R.drawable.pistol)

        private var muzzleFlashAlpha = 0
        private var hitMarkerAlpha = 0
        private var damageFlashAlpha = 0
        private var recoilOffset = 0f
        var endBannerText: String? = null

        private val fireBtnRect = RectF()
        private val reloadBtnRect = RectF()
        private val rematchBtnRect = RectF()

        fun triggerMuzzleFlash() {
            muzzleFlashAlpha = 230
            recoilOffset = 45f
            invalidate()
        }

        fun triggerHitMarker() {
            hitMarkerAlpha = 255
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
            val w = width.toFloat()
            val h = height.toFloat()
            val cx = w / 2f
            val cy = h / 2f

            // 1. Enemy Flashlight Lock-On Ring
            if (isEnemyTorchVisible && isGameRunning) {
                val lx = detectedLightX * w
                val ly = detectedLightY * h
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 5f
                paint.color = Color.RED
                canvas.drawCircle(lx, ly, detectedLightRadius + 20f, paint)
            }

            // 2. Center Tactical Crosshair
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 4f
            paint.color = if (isEnemyTorchVisible) Color.RED else Color.CYAN
            canvas.drawCircle(cx, cy, 42f, paint)
            canvas.drawLine(cx - 65f, cy, cx - 22f, cy, paint)
            canvas.drawLine(cx + 22f, cy, cx + 65f, cy, paint)
            canvas.drawLine(cx, cy - 65f, cx, cy - 22f, paint)
            canvas.drawLine(cx, cy + 22f, cx, cy + 65f, paint)

            // 3. Hit Marker X
            if (hitMarkerAlpha > 0) {
                paint.color = Color.argb(hitMarkerAlpha, 255, 50, 50)
                paint.strokeWidth = 7f
                canvas.drawLine(cx - 35f, cy - 35f, cx + 35f, cy + 35f, paint)
                canvas.drawLine(cx + 35f, cy - 35f, cx - 35f, cy + 35f, paint)
                hitMarkerAlpha = (hitMarkerAlpha - 25).coerceAtLeast(0)
                postInvalidateDelayed(16)
            }

            // 4. First-Person 3D-Angled Pistol + Muzzle Flash
            val bobY = if (isGameRunning) (sin(System.currentTimeMillis() / 180.0) * 6.0).toFloat() else 0f
            val gunW = w * 0.62f
            val gunH = gunW * 0.85f
            val gunLeft = w - gunW + 20f
            val gunTop = h - gunH + recoilOffset + bobY

            if (muzzleFlashAlpha > 0) {
                paint.style = Paint.Style.FILL
                paint.color = Color.argb(muzzleFlashAlpha, 255, 220, 80)
                canvas.drawCircle(gunLeft + gunW * 0.25f, gunTop + gunH * 0.22f, 95f, paint)
                muzzleFlashAlpha = (muzzleFlashAlpha - 45).coerceAtLeast(0)
            }

            if (recoilOffset > 0f) {
                recoilOffset = (recoilOffset - 6f).coerceAtLeast(0f)
                postInvalidateDelayed(16)
            }

            pistolBitmap?.let { bmp ->
                val destRect = RectF(gunLeft, gunTop, gunLeft + gunW, gunTop + gunH)
                canvas.drawBitmap(bmp, null, destRect, null)
            }

            // 5. Health Bars (Top HUD)
            paint.style = Paint.Style.FILL
            paint.color = Color.parseColor("#88000000")
            canvas.drawRect(30f, 40f, w - 30f, 145f, paint)

            // My HP
            paint.color = Color.GREEN
            canvas.drawRect(50f, 75f, 50f + (w * 0.38f) * (myHealth / 100f), 105f, paint)
            paint.color = Color.WHITE
            paint.textSize = 28f
            paint.typeface = Typeface.DEFAULT_BOLD
            canvas.drawText("YOU: $myHealth HP", 50f, 68f, paint)

            // Enemy HP
            paint.color = Color.RED
            val enemyBarW = (w * 0.38f) * (enemyHealth / 100f)
            canvas.drawRect(w - 50f - enemyBarW, 75f, w - 50f, 105f, paint)
            canvas.drawText("ENEMY: $enemyHealth HP", w - 50f - (w * 0.38f), 68f, paint)

            // 6. Ammo & Reload Status
            paint.color = Color.YELLOW
            paint.textSize = 36f
            val ammoLabel = if (isReloading) "RELOADING..." else "AMMO: $ammo / $maxAmmo"
            canvas.drawText(ammoLabel, 45f, h - 220f, paint)

            // 7. FIRE & RELOAD Buttons
            fireBtnRect.set(40f, h - 190f, 260f, h - 40f)
            paint.color = Color.argb(210, 220, 30, 30)
            canvas.drawRoundRect(fireBtnRect, 30f, 30f, paint)
            paint.color = Color.WHITE
            paint.textSize = 40f
            canvas.drawText("FIRE", fireBtnRect.centerX() - 45f, fireBtnRect.centerY() + 14f, paint)

            reloadBtnRect.set(285f, h - 160f, 455f, h - 55f)
            paint.color = Color.argb(200, 40, 140, 220)
            canvas.drawRoundRect(reloadBtnRect, 24f, 24f, paint)
            paint.color = Color.WHITE
            paint.textSize = 28f
            canvas.drawText("RELOAD", reloadBtnRect.centerX() - 55f, reloadBtnRect.centerY() + 10f, paint)

            // 8. Red Damage Flash when shot
            if (damageFlashAlpha > 0) {
                paint.color = Color.argb(damageFlashAlpha, 255, 0, 0)
                canvas.drawRect(0f, 0f, w, h, paint)
                damageFlashAlpha = (damageFlashAlpha - 20).coerceAtLeast(0)
                postInvalidateDelayed(16)
            }

            // 9. Victory / Defeat Screen + Rematch
            endBannerText?.let { banner ->
                paint.color = Color.argb(215, 10, 15, 25)
                canvas.drawRect(0f, 0f, w, h, paint)

                paint.color = if (banner.contains("VICTORY")) Color.CYAN else Color.RED
                paint.textSize = 58f
                canvas.drawText(banner, cx - 230f, cy - 40f, paint)

                rematchBtnRect.set(cx - 170f, cy + 30f, cx + 170f, cy + 130f)
                paint.color = Color.GREEN
                canvas.drawRoundRect(rematchBtnRect, 25f, 25f, paint)
                paint.color = Color.BLACK
                paint.textSize = 36f
                canvas.drawText("PLAY AGAIN", rematchBtnRect.centerX() - 105f, rematchBtnRect.centerY() + 12f, paint)
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.action == MotionEvent.ACTION_DOWN) {
                val x = event.x
                val y = event.y
                if (endBannerText != null && rematchBtnRect.contains(x, y)) {
                    sendNet("REMATCH")
                    resetMatchStats()
                    return true
                }
                if (fireBtnRect.contains(x, y)) {
                    firePistol()
                    return true
                }
                if (reloadBtnRect.contains(x, y)) {
                    reloadPistol()
                    return true
                }
            }
            return super.onTouchEvent(event)
        }
    }
}
