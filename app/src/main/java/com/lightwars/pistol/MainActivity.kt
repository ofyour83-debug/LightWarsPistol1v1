package com.lightwars.pistol

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.SoundPool
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.*
import android.util.Size
import android.util.TypedValue
import android.view.Gravity
import android.view.Surface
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
import java.util.Collections
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.*
import kotlin.random.Random

class MainActivity : AppCompatActivity() {

    enum class MatchPhase { MARKING, PLAYING, ENDED }

    private lateinit var rootLayout: FrameLayout
    private lateinit var cameraPreview: PreviewView
    private lateinit var gameOverlay: GameOverlayView
    private lateinit var lobbyLayout: LinearLayout
    private lateinit var statusText: TextView
    private lateinit var lockHintText: TextView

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

    private val localPlayerId by lazy { if (isHost) "HOST" else "CLIENT" }
    private val enemyPlayerId by lazy { if (isHost) "CLIENT" else "HOST" }
    private var isSoloMode = false

    private val activeAudioTracks: MutableList<AudioTrack> = Collections.synchronizedList(mutableListOf())
    private var soundPool: SoundPool? = null
    private var gunshotSoundId: Int = 0
    private var gunshotLoaded = false
    @Volatile private var isDestroyed = false

    private var isHost = false
    var matchPhase = MatchPhase.MARKING
    var isGameRunning = false
    var isRespawning = false
    var respawnCountdown = 0

    var myRoundsWon = 0
    var enemyRoundsWon = 0
    private val totalRounds = 10
    private val targetRoundsToWin = 6

    private val bodyDamage = 6
    private val headshotDamage = 11

    var myHealth = 100
    var enemyHealth = 100
    var ammo = 15
    val maxAmmo = 15
    var isReloading = false
    private var lastShotTime = 0L

    private var frameCounter = 0
    private var lastFocusTime = 0L

    @Volatile private var isEnemyTracked = false
    @Volatile private var isTargetLockedOnce = false
    @Volatile private var lockedAnchorX = 0.5f
    @Volatile private var lockedAnchorY = 0.5f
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

        initSoundPool()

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

    private fun initSoundPool() {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        soundPool = SoundPool.Builder()
            .setMaxStreams(8)
            .setAudioAttributes(attrs)
            .build().apply {
                setOnLoadCompleteListener { _, sampleId, status ->
                    if (status == 0 && sampleId == gunshotSoundId) {
                        gunshotLoaded = true
                    }
                }
            }

        val resId = resources.getIdentifier("gunshot_punch", "raw", packageName)
        if (resId != 0) {
            gunshotSoundId = soundPool?.load(this, resId, 1) ?: 0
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
            implementationMode = PreviewView.ImplementationMode.PERFORMANCE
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

        lockHintText = TextView(this).apply {
            text = "LOCKING HUMAN TARGET ONCE..."
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#99000000"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(24, 10, 24, 10)
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL
            ).apply { topMargin = 104 }
        }
        rootLayout.addView(lockHintText)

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
            text = "1. Ek dost Hotspot on kare, doosra connect kare.\n2. Match start par 1 baar Human Lock hoga (no damage while locking).\n3. 10 Rounds | Head = 11 DMG, Body = 6 DMG (locked target only)."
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
            if (isDestroyed) return@addListener
            val cameraProvider = cameraProviderFuture.get()
            val preview = Preview.Builder()
                .setTargetRotation(cameraPreview.display?.rotation ?: Surface.ROTATION_0)
                .build()
                .also {
                    it.setSurfaceProvider(cameraPreview.surfaceProvider)
                }

            @Suppress("DEPRECATION")
            val imageAnalyzer = ImageAnalysis.Builder()
                .setTargetResolution(Size(480, 360))
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also {
                    it.setAnalyzer(cameraExecutor) { imageProxy ->
                        frameCounter++
                        if (frameCounter % 4 != 0) {
                            imageProxy.close()
                            return@setAnalyzer
                        }
                        detectHumanPose(imageProxy)
                    }
                }

            val cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
            try {
                cameraProvider.unbindAll()
                val camera = cameraProvider.bindToLifecycle(this, cameraSelector, preview, imageAnalyzer)
                cameraControl = camera.cameraControl
                cameraControl?.enableTorch(false)
                triggerCenterAutoFocus()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun triggerCenterAutoFocus() {
        val now = System.currentTimeMillis()
        if (now - lastFocusTime < 2500L) return
        if (cameraPreview.width <= 0 || cameraPreview.height <= 0) return
        lastFocusTime = now
        val point = cameraPreview.meteringPointFactory.createPoint(
            cameraPreview.width / 2f,
            cameraPreview.height / 2f
        )
        val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF)
            .setAutoCancelDuration(3, TimeUnit.SECONDS)
            .build()
        cameraControl?.startFocusAndMetering(action)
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

                        val centerX = (rawLeft + rawRight) / 2f
                        val centerY = (rawTop + rawBottom) / 2f

                        val matchesLockedSubject = !isTargetLockedOnce ||
                            hypot(centerX - lockedAnchorX, centerY - lockedAnchorY) < 0.42f

                        if (matchesLockedSubject) {
                            if (!isEnemyTracked) {
                                smoothLeft = rawLeft
                                smoothTop = rawTop
                                smoothRight = rawRight
                                smoothBottom = rawBottom
                                smoothHeadX = rawHeadX
                                smoothHeadY = rawHeadY
                                isEnemyTracked = true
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

                            if (matchPhase == MatchPhase.MARKING && !isTargetLockedOnce) {
                                isTargetLockedOnce = true
                                lockedAnchorX = (smoothLeft + smoothRight) / 2f
                                lockedAnchorY = (smoothTop + smoothBottom) / 2f
                                matchPhase = MatchPhase.PLAYING
                                mainHandler.post {
                                    lockHintText.visibility = View.GONE
                                    gameOverlay.triggerMatchStartLockPulse()
                                    playLockBeepSound()
                                }
                            }
                            triggerCenterAutoFocus()
                        }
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
                if (isGameRunning && !isDestroyed) {
                    mainHandler.post { gameOverlay.invalidate() }
                }
            }
    }

    private fun playLockBeepSound() {
        playTone(0.09) { t ->
            val freq = if (t < 0.045) 1100.0 else 1550.0
            sin(2.0 * PI * freq * t) * exp(-t * 25.0) * 0.7
        }
    }

    private fun playRealGunshotSound() {
        if (isDestroyed) return
        val pool = soundPool
        if (pool != null && gunshotLoaded && gunshotSoundId != 0) {
            val pitch = Random.nextFloat() * 0.06f + 0.97f
            pool.play(gunshotSoundId, 1.0f, 1.0f, 1, 0, pitch)
            return
        }

        playTone(0.22) { t ->
            val subFreq = 68.0 * exp(-t * 9.5) + 34.0
            val subBoom = sin(2.0 * PI * subFreq * t) * exp(-t * 14.0) * 1.15
            val punchFreq = 190.0 * exp(-t * 18.0) + 55.0
            val midPunch = sin(2.0 * PI * punchFreq * t) * exp(-t * 24.0) * 0.85
            val noise = Random.nextDouble() * 2.0 - 1.0
            val crack = noise * exp(-t * 36.0) * 0.95
            ((subBoom + midPunch + crack) * 0.78).coerceIn(-1.0, 1.0)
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
        if (isDestroyed) return
        Thread {
            var track: AudioTrack? = null
            try {
                val sampleRate = 22050
                val numSamples = (sampleRate * durationSec).toInt()
                val buffer = ShortArray(numSamples)
                for (i in 0 until numSamples) {
                    val sample = (gen(i.toDouble() / sampleRate) * 32767.0).toInt().coerceIn(-32767, 32767)
                    buffer[i] = sample.toShort()
                }
                track = AudioTrack.Builder()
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
                activeAudioTracks.add(track)
                track.write(buffer, 0, buffer.size)
                track.play()
                Thread.sleep((durationSec * 1000).toLong() + 30)
            } catch (_: Exception) {
            } finally {
                track?.let {
                    activeAudioTracks.remove(it)
                    try { it.stop() } catch (_: Exception) {}
                    try { it.release() } catch (_: Exception) {}
                }
            }
        }.start()
    }

    private fun releaseAllAudio() {
        try { soundPool?.release() } catch (_: Exception) {}
        soundPool = null
        gunshotLoaded = false

        synchronized(activeAudioTracks) {
            for (track in activeAudioTracks) {
                try { track.stop() } catch (_: Exception) {}
                try { track.release() } catch (_: Exception) {}
            }
            activeAudioTracks.clear()
        }
    }

    private fun startHost() {
        isHost = true
        isSoloMode = false
        statusText.text = "Room ban gaya! Dost ke join karne ka intezar..."
        Thread {
            try {
                serverSocket = ServerSocket(0)
                val port = serverSocket!!.localPort
                registerNsdService(port)
                val socket = serverSocket!!.accept()
                setupConnectedSocket(socket)
            } catch (e: Exception) {
                if (!isDestroyed) {
                    mainHandler.post { statusText.text = "Error: ${e.message}" }
                }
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
        isSoloMode = false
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
                if (!isDestroyed) {
                    mainHandler.post { statusText.text = "Connect failed: ${e.message}" }
                }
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

    private fun applyDamage(attackerId: String, targetId: String, amount: Int) {
        if (isSoloMode && attackerId == targetId) return
        if (attackerId == targetId) return
        if (matchPhase != MatchPhase.PLAYING || !isGameRunning || isRespawning) return

        if (targetId == localPlayerId) {
            myHealth = (myHealth - amount).coerceAtLeast(0)
            playRealGunshotSound()
            gameOverlay.triggerDamageFlash()
            if (myHealth <= 0) {
                enemyRoundsWon++
                sendNet("ROUND_DEAD")
                handleRoundEnd(wonRound = false)
            }
        } else if (targetId == enemyPlayerId) {
            enemyHealth = (enemyHealth - amount).coerceAtLeast(0)
            sendNet("HIT:$amount")
        }
    }

    private fun handleNetworkMessage(msg: String) {
        mainHandler.post {
            when {
                msg.startsWith("HIT:") -> {
                    val dmg = msg.removePrefix("HIT:").toIntOrNull() ?: bodyDamage
                    applyDamage(attackerId = enemyPlayerId, targetId = localPlayerId, amount = dmg)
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
        val roundsPlayed = myRoundsWon + enemyRoundsWon
        if (roundsPlayed >= totalRounds || myRoundsWon >= targetRoundsToWin || enemyRoundsWon >= targetRoundsToWin) {
            isGameRunning = false
            isRespawning = false
            matchPhase = MatchPhase.ENDED
            lockHintText.visibility = View.GONE
            val resultText = if (myRoundsWon >= enemyRoundsWon) {
                "MATCH VICTORY! ($myRoundsWon - $enemyRoundsWon)"
            } else {
                "MATCH LOST! ($myRoundsWon - $enemyRoundsWon)"
            }
            gameOverlay.showEndResult(resultText)
            return
        }

        isRespawning = true
        respawnCountdown = 3
        gameOverlay.roundStatusBanner = if (wonRound) "ROUND WON!" else "ELIMINATED!"
        gameOverlay.invalidate()

        mainHandler.postDelayed({ if (isRespawning && !isDestroyed) { respawnCountdown = 2; gameOverlay.invalidate() } }, 1000)
        mainHandler.postDelayed({ if (isRespawning && !isDestroyed) { respawnCountdown = 1; gameOverlay.invalidate() } }, 2000)
        mainHandler.postDelayed({
            if (isRespawning && !isDestroyed) {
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
        matchPhase = MatchPhase.MARKING
        isEnemyTracked = false
        isTargetLockedOnce = false
        lostFrameCount = 0
        lockHintText.visibility = View.VISIBLE
        gameOverlay.isManualLocked = false
        gameOverlay.roundStatusBanner = null
        gameOverlay.endBannerText = null
        cameraControl?.enableTorch(false)
        gameOverlay.invalidate()
    }

    fun onFireClicked() {
        if (gameOverlay.isManualLocked) return
        if (!isGameRunning || isRespawning || isReloading) return
        val now = System.currentTimeMillis()
        if (now - lastShotTime < 140) return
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

        if (matchPhase != MatchPhase.PLAYING || !isTargetLockedOnce || !isEnemyTracked || w <= 0f || h <= 0f) {
            gameOverlay.triggerGunFireEffect(aimX, aimY)
            if (ammo == 0) onReloadClicked()
            gameOverlay.invalidate()
            return
        }

        val hx = smoothHeadX * w
        val hy = smoothHeadY * h
        val bLeft = smoothLeft * w
        val bTop = smoothTop * h
        val bRight = smoothRight * w
        val bBottom = smoothBottom * h

        val headDist = hypot(aimX - hx, aimY - hy)
        if (headDist <= 68f) {
            applyDamage(attackerId = localPlayerId, targetId = enemyPlayerId, amount = headshotDamage)
            gameOverlay.triggerGunFireEffect(hx, hy)
            gameOverlay.triggerHitMarker(hx, hy, isHeadshot = true)
        } else if (aimX in bLeft..bRight && aimY in bTop..bBottom) {
            applyDamage(attackerId = localPlayerId, targetId = enemyPlayerId, amount = bodyDamage)
            gameOverlay.triggerGunFireEffect(aimX, aimY)
            gameOverlay.triggerHitMarker(aimX, aimY, isHeadshot = false)
        } else {
            gameOverlay.triggerGunFireEffect(aimX, aimY)
        }

        if (ammo == 0) onReloadClicked()
        gameOverlay.invalidate()
    }

    fun onReloadClicked() {
        if (isReloading || isRespawning || ammo >= maxAmmo) return
        isReloading = true
        playReloadSound()
        gameOverlay.triggerReloadAnimation(1250L)
        gameOverlay.invalidate()
        mainHandler.postDelayed({
            if (!isDestroyed) {
                ammo = maxAmmo
                isReloading = false
                playReloadSound()
                gameOverlay.invalidate()
            }
        }, 1250L)
    }

    fun onRematchClicked() {
        sendNet("REMATCH")
        startFullMatch()
    }

    override fun onDestroy() {
        isDestroyed = true
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
        cameraControl?.enableTorch(false)
        releaseAllAudio()
        try {
            registrationListener?.let { nsdManager?.unregisterService(it) }
        } catch (_: Exception) {}
        try {
            discoveryListener?.let { nsdManager?.stopServiceDiscovery(it) }
        } catch (_: Exception) {}
        try { poseDetector.close() } catch (_: Exception) {}
        cameraExecutor.shutdown()
        try { serverSocket?.close() } catch (_: Exception) {}
        try { clientSocket?.close() } catch (_: Exception) {}
    }
}
