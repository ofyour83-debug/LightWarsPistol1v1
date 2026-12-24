package com.lightwars.pistol

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.*
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.*
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.PoseDetector
import com.google.mlkit.vision.pose.PoseLandmark
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.*
import kotlin.random.Random

class MainActivity : AppCompatActivity() {

    private lateinit var rootLayout: FrameLayout
    private lateinit var cameraPreview: PreviewView
    private lateinit var gameOverlay: GameOverlayView
    private lateinit var lobbyLayout: LinearLayout
    private lateinit var statusText: TextView

    private lateinit var cameraExecutor: ExecutorService
    private var cameraControl: CameraControl? = null
    private lateinit var poseDetector: PoseDetector

    private var nsdManager: NsdManager? = null
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var serverSocket: ServerSocket? = null
    private var clientSocket: Socket? = null
    private var outWriter: PrintWriter? = null
    private val serviceType = "_lightwars._tcp."
    private val serviceName = "LightWarsPistolRoom"

    private var isHost = false
    var isGameRunning = false
    var isRespawning = false
    var respawnCountdown = 0

    var myRoundsWon = 0
    var enemyRoundsWon = 0
    private val targetRoundsToWin = 15

    var myHealth = 100
    var enemyHealth = 100
    var ammo = 15
    val maxAmmo = 15
    var isReloading = false
    private var lastShotTime = 0L

    @Volatile private var isEnemyTracked = false
    @Volatile private var hasShownMatchStartLock = false
    @Volatile private var lostFrameCount = 0
    var smoothLeft = 0.35f
    var smoothTop = 0.15f
    var smoothRight = 0.65f
    var smoothBottom = 0.90f
    var smoothHeadX = 0.5f
    var smoothHeadY = 0.25f

    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()

        val options = PoseDetectorOptions.Builder()
            .setDetectorMode(PoseDetectorOptions.STREAM_MODE)
            .build()
        poseDetector = PoseDetection.getClient(options)

        cameraExecutor = Executors.newSingleThreadExecutor()
        setupUI()

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CAMERA), 101)
        } else {
            startCamera()
        }
    }

    private fun hideSystemBars() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_FULLSCREEN
            or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        )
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

        lobbyLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#D9080C14"))
            setPadding(48, 24, 48, 24)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val title = TextView(this).apply {
            text = "LIGHT WARS AR — 1v1"
            setTextColor(Color.CYAN)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 10)
        }

        val instructions = TextView(this).apply {
            text = "1. Ek dost Hotspot on kare, doosra connect kare.\n2. Match start par 1 baar Full-Body Lock Circle ban kar gayab hogi.\n3. First to 15 Rounds Wins | 3s Respawn | Head = 16 HP, Body = 9 HP!"
            setTextColor(Color.LTGRAY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 20)
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        val hostBtn = Button(this).apply {
            text = "CREATE ROOM (HOST)"
            setBackgroundColor(Color.parseColor("#00BFA5"))
            setTextColor(Color.BLACK)
            typeface = Typeface.DEFAULT_BOLD
            setOnClickListener { startHost() }
        }

        val spacer = Space(this).apply {
            layoutParams = LinearLayout.LayoutParams(32, 1)
        }

        val joinBtn = Button(this).apply {
            text = "JOIN ROOM (PLAYER 2)"
            setBackgroundColor(Color.parseColor("#FF6D00"))
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            setOnClickListener { startClientDiscovery() }
        }

        btnRow.addView(hostBtn)
        btnRow.addView(spacer)
        btnRow.addView(joinBtn)

        statusText = TextView(this).apply {
            text = "Ready to connect..."
            setTextColor(Color.YELLOW)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            setPadding(0, 18, 0, 0)
        }

        lobbyLayout.addView(title)
        lobbyLayout.addView(instructions)
        lobbyLayout.addView(btnRow)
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
                        detectHumanPose(imageProxy)
                    }
                }

            val cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
            try {
                cameraProvider.unbindAll()
                val camera = cameraProvider.bindToLifecycle(this, cameraSelector, preview, imageAnalyzer)
                cameraControl = camera.cameraControl
                cameraControl?.enableTorch(false)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    @OptIn(ExperimentalGetImage::class)
    private fun detectHumanPose(imageProxy: ImageProxy) {
        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            imageProxy.close()
            return
        }

        val rot = imageProxy.imageInfo.rotationDegrees
        val inputImage = InputImage.fromMediaImage(mediaImage, rot)

        val imgW = if (rot == 90 || rot == 270) mediaImage.height.toFloat() else mediaImage.width.toFloat()
        val imgH = if (rot == 90 || rot == 270) mediaImage.width.toFloat() else mediaImage.height.toFloat()

        poseDetector.process(inputImage)
            .addOnSuccessListener { pose ->
                val nose = pose.getPoseLandmark(PoseLandmark.NOSE)
                val leftShoulder = pose.getPoseLandmark(PoseLandmark.LEFT_SHOULDER)
                val rightShoulder = pose.getPoseLandmark(PoseLandmark.RIGHT_SHOULDER)

                val hasValidHuman = (nose != null && nose.inFrameLikelihood > 0.72f) &&
                    ((leftShoulder != null && leftShoulder.inFrameLikelihood > 0.62f) ||
                     (rightShoulder != null && rightShoulder.inFrameLikelihood > 0.62f))

                if (hasValidHuman && imgW > 0 && imgH > 0) {
                    var minX = Float.MAX_VALUE
                    var minY = Float.MAX_VALUE
                    var maxX = Float.MIN_VALUE
                    var maxY = Float.MIN_VALUE

                    for (lm in pose.allPoseLandmarks) {
                        if (lm.inFrameLikelihood > 0.55f) {
                            minX = min(minX, lm.position.x)
                            minY = min(minY, lm.position.y)
                            maxX = max(maxX, lm.position.x)
                            maxY = max(maxY, lm.position.y)
                        }
                    }

                    if (minX < maxX && minY < maxY) {
                        val rawLeft = ((minX - 35f) / imgW).coerceIn(0f, 1f)
                        val rawTop = ((minY - 75f) / imgH).coerceIn(0f, 1f)
                        val rawRight = ((maxX + 35f) / imgW).coerceIn(0f, 1f)
                        val rawBottom = ((maxY + 45f) / imgH).coerceIn(0f, 1f)
                        val rawHeadX = (nose!!.position.x / imgW).coerceIn(0f, 1f)
                        val rawHeadY = (nose.position.y / imgH).coerceIn(0f, 1f)

                        if (!isEnemyTracked) {
                            smoothLeft = rawLeft
                            smoothTop = rawTop
                            smoothRight = rawRight
                            smoothBottom = rawBottom
                            smoothHeadX = rawHeadX
                            smoothHeadY = rawHeadY
                            isEnemyTracked = true

                            if (isGameRunning && !hasShownMatchStartLock) {
                                hasShownMatchStartLock = true
                                mainHandler.post {
                                    gameOverlay.triggerMatchStartLockPulse()
                                    playLockBeepSound()
                                }
                            }
                        } else {
                            val alpha = 0.28f
                            smoothLeft += (rawLeft - smoothLeft) * alpha
                            smoothTop += (rawTop - smoothTop) * alpha
                            smoothRight += (rawRight - smoothRight) * alpha
                            smoothBottom += (rawBottom - smoothBottom) * alpha
                            smoothHeadX += (rawHeadX - smoothHeadX) * alpha
                            smoothHeadY += (rawHeadY - smoothHeadY) * alpha
                        }
                        lostFrameCount = 0
                    }
                } else {
                    lostFrameCount++
                    if (lostFrameCount > 8) isEnemyTracked = false
                }
            }
            .addOnFailureListener {
                lostFrameCount++
                if (lostFrameCount > 8) isEnemyTracked = false
            }
            .addOnCompleteListener {
                imageProxy.close()
                mainHandler.post { gameOverlay.invalidate() }
            }
    }

    private fun playLockBeepSound() {
        playTone(0.09) { t ->
            val freq = if (t < 0.045) 1100.0 else 1550.0
            sin(2.0 * PI * freq * t) * exp(-t * 25.0) * 0.7
        }
    }

    private fun playRealGunshotSound() {
        playTone(0.18) { t ->
            val envelope = exp(-t * 28.0)
            val punch = sin(2.0 * PI * (145.0 * exp(-t * 16.0)) * t) * 0.72
            val crack = (Random.nextDouble() * 2.0 - 1.0) * 0.88
            (punch + crack) * envelope
        }
    }

    private fun playReloadSound() {
        playTone(0.12) { t ->
            val click1 = if (t < 0.03) sin(2.0 * PI * 950.0 * t) * exp(-t * 60.0) else 0.0
            val click2 = if (t > 0.06) sin(2.0 * PI * 1350.0 * (t - 0.06)) * exp(-(t - 0.06) * 60.0) else 0.0
            (click1 + click2) * 0.85
        }
    }

    private fun playTone(durationSec: Double, gen: (Double) -> Double) {
        Thread {
            try {
                val sampleRate = 22050
                val numSamples = (sampleRate * durationSec).toInt()
                val buffer = ShortArray(numSamples)
                for (i in 0 until numSamples) {
                    val sample = (gen(i.toDouble() / sampleRate) * 32767.0).toInt().coerceIn(-32767, 32767)
                    buffer[i] = sample.toShort()
                }
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_GAME)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(buffer.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(buffer, 0, buffer.size)
                track.play()
                Thread.sleep((durationSec * 1000).toLong() + 30)
                track.release()
            } catch (_: Exception) {}
        }.start()
    }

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
        mainHandler.post { startFullMatch() }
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
            try { outWriter?.println(msg) } catch (_: Exception) {}
        }.start()
    }

    private fun handleNetworkMessage(msg: String) {
        mainHandler.post {
            when {
                msg.startsWith("HIT:") -> {
                    if (isGameRunning && !isRespawning) {
                        val dmg = msg.removePrefix("HIT:").toIntOrNull() ?: 9
                        myHealth = (myHealth - dmg).coerceAtLeast(0)
                        playRealGunshotSound()
                        gameOverlay.triggerDamageFlash()
                        if (myHealth <= 0) {
                            enemyRoundsWon++
                            sendNet("ROUND_DEAD")
                            handleRoundEnd(wonRound = false)
                        }
                    }
                }
                msg == "ROUND_DEAD" -> {
                    if (isGameRunning && !isRespawning) {
                        myRoundsWon++
                        handleRoundEnd(wonRound = true)
                    }
                }
                msg == "REMATCH" -> startFullMatch()
            }
            gameOverlay.invalidate()
        }
    }

    private fun handleRoundEnd(wonRound: Boolean) {
        if (myRoundsWon >= targetRoundsToWin) {
            isGameRunning = false
            isRespawning = false
            gameOverlay.showEndResult("MATCH VICTORY! ($myRoundsWon - $enemyRoundsWon)")
            return
        }
        if (enemyRoundsWon >= targetRoundsToWin) {
            isGameRunning = false
            isRespawning = false
            gameOverlay.showEndResult("MATCH LOST! ($myRoundsWon - $enemyRoundsWon)")
            return
        }

        isRespawning = true
        respawnCountdown = 3
        gameOverlay.roundStatusBanner = if (wonRound) "ROUND WON!" else "ELIMINATED!"
        gameOverlay.invalidate()

        mainHandler.postDelayed({ if (isRespawning) { respawnCountdown = 2; gameOverlay.invalidate() } }, 1000)
        mainHandler.postDelayed({ if (isRespawning) { respawnCountdown = 1; gameOverlay.invalidate() } }, 2000)
        mainHandler.postDelayed({
            if (isRespawning) {
                myHealth = 100
                enemyHealth = 100
                ammo = maxAmmo
                isReloading = false
                isRespawning = false
                gameOverlay.roundStatusBanner = null
                playReloadSound()
                gameOverlay.invalidate()
            }
        }, 3000)
    }

    private fun startFullMatch() {
        lobbyLayout.visibility = View.GONE
        gameOverlay.visibility = View.VISIBLE
        myRoundsWon = 0
        enemyRoundsWon = 0
        myHealth = 100
        enemyHealth = 100
        ammo = maxAmmo
        isReloading = false
        isRespawning = false
        isGameRunning = true
        isEnemyTracked = false
        hasShownMatchStartLock = false
        gameOverlay.roundStatusBanner = null
        gameOverlay.endBannerText = null
        cameraControl?.enableTorch(false)
        gameOverlay.invalidate()
    }

    fun onFireClicked() {
        if (!isGameRunning || isRespawning || isReloading) return
        val now = System.currentTimeMillis()
        if (now - lastShotTime < 180) return
        lastShotTime = now

        if (ammo <= 0) {
            onReloadClicked()
            return
        }

        ammo--
        playRealGunshotSound()

        val w = gameOverlay.width.toFloat()
        val h = gameOverlay.height.toFloat()
        val aimX = w / 2f
        val aimY = h / 2f

        if (isEnemyTracked && w > 0 && h > 0) {
            val hx = smoothHeadX * w
            val hy = smoothHeadY * h
            val bLeft = smoothLeft * w
            val bTop = smoothTop * h
            val bRight = smoothRight * w
            val bBottom = smoothBottom * h

            val headDist = hypot(aimX - hx, aimY - hy)
            if (headDist <= 68f) {
                val dmg = 16
                enemyHealth = (enemyHealth - dmg).coerceAtLeast(0)
                sendNet("HIT:$dmg")
                gameOverlay.triggerGunFireEffect(hx, hy)
                gameOverlay.triggerHitMarker(hx, hy, isHeadshot = true)
            } else if (aimX in bLeft..bRight && aimY in bTop..bBottom) {
                val dmg = 9
                enemyHealth = (enemyHealth - dmg).coerceAtLeast(0)
                sendNet("HIT:$dmg")
                gameOverlay.triggerGunFireEffect(aimX, aimY)
                gameOverlay.triggerHitMarker(aimX, aimY, isHeadshot = false)
            } else {
                gameOverlay.triggerGunFireEffect(aimX, aimY)
            }
        } else {
            gameOverlay.triggerGunFireEffect(aimX, aimY)
        }

        if (ammo == 0) onReloadClicked()
        gameOverlay.invalidate()
    }

    fun onReloadClicked() {
        if (isReloading || isRespawning) return
        isReloading = true
        playReloadSound()
        gameOverlay.invalidate()
        mainHandler.postDelayed({
            ammo = maxAmmo
            isReloading = false
            playReloadSound()
            gameOverlay.invalidate()
        }, 1000)
    }

    fun onRematchClicked() {
        sendNet("REMATCH")
        startFullMatch()
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraControl?.enableTorch(false)
        poseDetector.close()
        cameraExecutor.shutdown()
        try { serverSocket?.close() } catch (_: Exception) {}
        try { clientSocket?.close() } catch (_: Exception) {}
    }
}

