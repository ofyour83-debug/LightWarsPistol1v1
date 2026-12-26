package com.lightwars.pistol

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.RectF
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.media.ToneGenerator
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.animation.ValueAnimator
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.Camera
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import android.graphics.ImageFormat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import kotlin.math.max

class MainActivity : AppCompatActivity(), GameOverlayView.Listener {
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var cameraExecutor: ExecutorService
    private var poseDetector: com.google.mlkit.vision.pose.PoseDetector? = null
    private var cameraProvider: ProcessCameraProvider? = null
    private var boundCamera: Camera? = null
    private var zoomAnimator: ValueAnimator? = null
    private var previewView: PreviewView? = null
    private var overlay: GameOverlayView? = null
    private var gameContainer: FrameLayout? = null
    private var shakeAnimator: ValueAnimator? = null
    private var lobbyStatus: TextView? = null
    private var roomCodeLabel: TextView? = null
    private var network: RoomNetwork? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private var sound: ToneGenerator? = null
    private var shotSoundPool: SoundPool? = null
    @Volatile private var loadedShotSoundId = 0
    private var isPractice = false
    private var isHost = false
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var destroyed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cameraExecutor = Executors.newSingleThreadExecutor()
        showLobby()
        applyImmersiveMode()
        observeConnectivity()
    }

    private fun applyImmersiveMode() {
        window.decorView.post {
            try {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    window.insetsController?.let {
                        it.hide(android.view.WindowInsets.Type.statusBars() or android.view.WindowInsets.Type.navigationBars())
                        it.systemBarsBehavior =
                            android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    }
                } else {
                    @Suppress("DEPRECATION")
                    window.decorView.systemUiVisibility =
                        (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            or View.SYSTEM_UI_FLAG_FULLSCREEN
                            or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)
                }
            } catch (_: Throwable) {
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersiveMode()
    }

    private fun showLobby() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28.dp(), 22.dp(), 28.dp(), 22.dp())
            setBackgroundColor(0xff10151b.toInt())
        }
        val title = TextView(this).apply {
            text = "LIGHT WARS  /  PISTOL 1v1"
            textSize = 25f
            setTextColor(0xffe7f3ff.toInt())
            gravity = Gravity.CENTER
        }
        root.addView(title, matchWidth(WRAP_CONTENT))
        root.addView(spacer(6))
        root.addView(TextView(this).apply {
            text = "v5.0"
            textSize = 12f
            setTextColor(0xff55e6bd.toInt())
            gravity = Gravity.CENTER
            setPadding(12.dp(), 5.dp(), 12.dp(), 5.dp())
            setBackgroundColor(0xff263643.toInt())
        }, matchWidth(WRAP_CONTENT))
        root.addView(spacer(10))
        val status = TextView(this).apply {
            text = "LOCAL WI-FI / HOTSPOT MULTIPLAYER"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(0xff9fb2c4.toInt())
        }
        lobbyStatus = status
        root.addView(status, matchWidth(WRAP_CONTENT))
        root.addView(spacer(22))

        root.addView(menuButton("CREATE 1v1 ROOM") { createRoom(root) }, buttonParams())
        root.addView(spacer(8))
        root.addView(menuButton("JOIN 1v1 ROOM") { discoverRooms() }, buttonParams())
        root.addView(spacer(8))
        root.addView(menuButton("SOLO PRACTICE") { startPractice() }, buttonParams())
        setContentView(ScrollView(this).apply {
            isFillViewport = true
            addView(root)
        })
    }

    private fun createRoom(root: LinearLayout) {
        isHost = true
        val manager = getNetwork()
        try {
            manager.host()
            val roomCode = manager.roomCode
            roomCodeLabel = TextView(this).apply {
                text = "ROOM CODE  $roomCode\nHOST IP  ${localWifiAddress()}"
                textSize = 18f
                gravity = Gravity.CENTER
                setTextColor(0xff55e6bd.toInt())
            }
            root.addView(spacer(12))
            root.addView(roomCodeLabel, matchWidth(WRAP_CONTENT))
            lobbyStatus?.text = "Waiting for one player to join..."
            root.addView(spacer(12))
            root.addView(menuButton("START MATCH") {
                if (manager.hasPeer) {
                    manager.send("START_MATCH")
                    startMatch()
                } else {
                    lobbyStatus?.text = "Waiting for a player to connect first."
                }
            }, buttonParams())
        } catch (error: Exception) {
            lobbyStatus?.text = "Could not create room: ${error.localizedMessage ?: "network unavailable"}"
        }
    }

    private fun discoverRooms() {
        lobbyStatus?.text = "Searching for rooms on this Wi-Fi / hotspot..."
        val manager = getNetwork()
        try {
            acquireMulticastLock()
            manager.startDiscovery { rooms ->
                mainHandler.post {
                    releaseMulticastLock()
                    if (destroyed || isFinishing) return@post
                    if (rooms.isEmpty()) {
                        lobbyStatus?.text = "No rooms found. Check Wi-Fi, or enter a host IP."
                        showManualJoin()
                    } else {
                        lobbyStatus?.text = "Select a room to join."
                        val options = rooms.map { "${it.code}  •  ${it.ip}" }.toTypedArray()
                        android.app.AlertDialog.Builder(this)
                            .setTitle("Available rooms")
                            .setItems(options) { _, which ->
                                isHost = false
                                manager.join(rooms[which].ip)
                            }
                            .setNegativeButton("Enter IP") { _, _ -> showManualJoin() }
                            .setOnCancelListener { lobbyStatus?.text = "Room search cancelled." }
                            .show()
                    }
                }
            }
        } catch (error: Exception) {
            lobbyStatus?.text = "Room search failed: ${error.localizedMessage ?: "network unavailable"}"
        }
        mainHandler.postDelayed({
            if (!destroyed && lobbyStatus?.text?.startsWith("Searching") == true) showManualJoin()
        }, 4_000L)
    }

    private fun showManualJoin() {
        val input = EditText(this).apply {
            hint = "Room code or host IP"
            setSingleLine()
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("Join room")
            .setView(input)
            .setPositiveButton("JOIN") { _, _ ->
                val value = input.text.toString().trim()
                val room = network?.roomForCode(value)
                if (room != null) {
                    isHost = false
                    getNetwork().join(room.ip)
                } else if (value.length == 4 && value.all { it.isDigit() }) {
                    discoverRoomCode(value)
                } else if (value.isNotBlank()) {
                    isHost = false
                    getNetwork().join(value)
                } else {
                    lobbyStatus?.text = "Enter a valid room code or IP address."
                }
            }
            .setNegativeButton("CANCEL", null)
            .show()
    }

    private fun discoverRoomCode(code: String) {
        lobbyStatus?.text = "Searching for room code $code..."
        try {
            acquireMulticastLock()
            getNetwork().startDiscovery { rooms ->
                mainHandler.post {
                    releaseMulticastLock()
                    if (destroyed || isFinishing) return@post
                    val room = rooms.firstOrNull { it.code.equals(code, ignoreCase = true) }
                    if (room == null) {
                        lobbyStatus?.text = "Room code $code was not found. Check the code and Wi-Fi."
                    } else {
                        isHost = false
                        getNetwork().join(room.ip)
                    }
                }
            }
        } catch (error: Exception) {
            lobbyStatus?.text = "Room code search failed: ${error.localizedMessage ?: "network unavailable"}"
            releaseMulticastLock()
        }
    }

    private fun getNetwork(): RoomNetwork {
        network?.let { return it }
        return RoomNetwork(
            onStatus = { message ->
                mainHandler.post {
                    if (destroyed) return@post
                    lobbyStatus?.text = message
                    val connected = message.contains("connected", ignoreCase = true) &&
                        !message.contains("disconnected", ignoreCase = true) &&
                        !message.contains("lost", ignoreCase = true)
                    overlay?.setNetworkStatus(message, connected)
                }
            },
            onPeerConnected = {
                mainHandler.post {
                    if (destroyed) return@post
                    lobbyStatus?.text = "Player connected. Host can start the match."
                    overlay?.setNetworkStatus("OPPONENT CONNECTED", true)
                }
            },
            onMessage = { message -> mainHandler.post { if (!destroyed) handleNetworkMessage(message) } }
        ).also { network = it }
    }

    private fun handleNetworkMessage(message: JSONObject) {
        when (message.optString("type")) {
            "START_MATCH" -> {
                isHost = false
                startMatch()
            }
            "PLAYER_LOCKED" -> overlay?.setOpponentLocked(true)
            "HIT" -> {
                vibrate(120)
                overlay?.receiveDamage(message.optInt("damage", 4).coerceIn(4, 13), message.optBoolean("headshot"))
                playTone(ToneGenerator.TONE_PROP_ACK, 100)
            }
            "ROUND_OVER" -> overlay?.opponentRoundOver()
            "REMATCH" -> {
                overlay?.resetGame()
                lobbyStatus?.text = "Rematch started."
            }
        }
    }

    private fun startPractice() {
        isPractice = true
        isHost = false
        beginGame()
    }

    private fun startMatch() {
        isPractice = false
        beginGame()
    }

    private fun beginGame() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CAMERA), CAMERA_PERMISSION_REQUEST)
            lobbyStatus?.text = "Camera access is required to play."
            return
        }
        if (!initializeGameResources()) {
            Toast.makeText(this, "Camera gameplay could not be initialized on this device.", Toast.LENGTH_LONG).show()
            return
        }
        val frame = FrameLayout(this)
        val preview = PreviewView(this).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.PERFORMANCE
        }
        val gameOverlay = GameOverlayView(this, isPractice, this)
        previewView = preview
        overlay = gameOverlay
        gameContainer = frame
        frame.addView(preview, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        frame.addView(gameOverlay, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        setContentView(frame)
        bindCamera(preview)
    }

    private fun initializeGameResources(): Boolean {
        if (sound == null) {
            sound = try {
                ToneGenerator(AudioManager.STREAM_MUSIC, 70)
            } catch (error: Throwable) {
                android.util.Log.w(TAG, "Audio effects are unavailable.", error)
                null
            }
        }
        if (poseDetector == null) {
            poseDetector = try {
                PoseDetection.getClient(
                    PoseDetectorOptions.Builder()
                        .setDetectorMode(PoseDetectorOptions.STREAM_MODE)
                        .build()
                )
            } catch (error: Throwable) {
                android.util.Log.e(TAG, "Pose detection could not be initialized.", error)
                null
            }
        }
        if (poseDetector == null) return false

        if (shotSoundPool == null) {
            try {
                val attributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val pool = SoundPool.Builder()
                    .setMaxStreams(12)
                    .setAudioAttributes(attributes)
                    .build()
                pool.setOnLoadCompleteListener { _, sampleId, status ->
                    if (status == 0) loadedShotSoundId = sampleId
                    else android.util.Log.w(TAG, "The pistol sound could not be loaded (status $status).")
                }
                shotSoundPool = pool
                loadedShotSoundId = 0
                pool.load(this, R.raw.gunshot_punch, 1)
            } catch (error: Throwable) {
                android.util.Log.w(TAG, "Pistol audio could not be initialized.", error)
                shotSoundPool?.release()
                shotSoundPool = null
                loadedShotSoundId = 0
            }
        }
        return true
    }

    private fun bindCamera(preview: PreviewView) {
        try {
            val providerFuture = ProcessCameraProvider.getInstance(this)
            providerFuture.addListener({
                if (destroyed || isFinishing) return@addListener
                try {
                    val provider = providerFuture.get()
                    cameraProvider = provider
                    val previewUseCase = Preview.Builder().build()
                        .also { it.setSurfaceProvider(preview.surfaceProvider) }
                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setTargetResolution(android.util.Size(640, 480))
                        .build()
                        .also { it.setAnalyzer(cameraExecutor, ::analyzeFrame) }
                    provider.unbindAll()
                    boundCamera = provider.bindToLifecycle(
                        this,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        previewUseCase,
                        analysis
                    )
                    boundCamera?.cameraControl?.setZoomRatio(1f)
                } catch (error: Throwable) {
                    android.util.Log.e(TAG, "Camera binding failed.", error)
                    Toast.makeText(this, "Camera unavailable: ${error.localizedMessage ?: "permission or device error"}", Toast.LENGTH_LONG).show()
                }
            }, ContextCompat.getMainExecutor(this))
        } catch (error: Throwable) {
            android.util.Log.e(TAG, "Camera startup failed.", error)
            Toast.makeText(this, "Camera unavailable: ${error.localizedMessage ?: "device error"}", Toast.LENGTH_LONG).show()
        }
    }

    private fun analyzeFrame(proxy: ImageProxy) {
        val mediaImage = proxy.image
        if (mediaImage == null || destroyed) {
            proxy.close()
            return
        }
        val detector = poseDetector
        if (detector == null) {
            proxy.close()
            return
        }
        try {
            val input = InputImage.fromMediaImage(mediaImage, proxy.imageInfo.rotationDegrees)
            detector.process(input)
                .addOnSuccessListener(cameraExecutor) { pose ->
                    if (!destroyed) {
                        val boxes = mapPoseToOverlay(pose, proxy, proxy.imageInfo.rotationDegrees)
                        mainHandler.post {
                            if (!destroyed) {
                                overlay?.updateTargets(boxes.head, boxes.body, boxes.lowerBody, boxes.signature)
                            }
                        }
                    }
                }
                .addOnFailureListener(cameraExecutor) { error ->
                    android.util.Log.w(TAG, "Pose analysis frame failed.", error)
                }
                .addOnCompleteListener(cameraExecutor) { proxy.close() }
        } catch (error: Throwable) {
            proxy.close()
            if (!destroyed) android.util.Log.w(TAG, "Could not submit camera frame to pose detection.", error)
        }
    }

    private fun mapPoseToOverlay(pose: Pose, image: ImageProxy, rotation: Int): PoseTargetSnapshot {
        val view = overlay ?: return PoseTargetSnapshot(null, null, null, null)
        val sourceWidth = image.width
        val sourceHeight = image.height
        val rotatedWidth = if (rotation == 90 || rotation == 270) sourceHeight.toFloat() else sourceWidth.toFloat()
        val rotatedHeight = if (rotation == 90 || rotation == 270) sourceWidth.toFloat() else sourceHeight.toFloat()
        if (rotatedWidth <= 0f || rotatedHeight <= 0f || view.width == 0 || view.height == 0) {
            return PoseTargetSnapshot(null, null, null, null)
        }
        val scale = max(view.width / rotatedWidth, view.height / rotatedHeight)
        val offsetX = (view.width - rotatedWidth * scale) / 2f
        val offsetY = (view.height - rotatedHeight * scale) / 2f

        fun mapPoint(x: Float, y: Float): android.graphics.PointF {
            val rotated = when (rotation) {
                90 -> android.graphics.PointF(sourceHeight - y, x)
                180 -> android.graphics.PointF(sourceWidth - x, sourceHeight - y)
                270 -> android.graphics.PointF(y, sourceWidth - x)
                else -> android.graphics.PointF(x, y)
            }
            return android.graphics.PointF(rotated.x * scale + offsetX, rotated.y * scale + offsetY)
        }

        val leftEar = pose.getPoseLandmark(com.google.mlkit.vision.pose.PoseLandmark.LEFT_EAR)?.position
        val rightEar = pose.getPoseLandmark(com.google.mlkit.vision.pose.PoseLandmark.RIGHT_EAR)?.position
        val leftShoulder = pose.getPoseLandmark(com.google.mlkit.vision.pose.PoseLandmark.LEFT_SHOULDER)?.position
        val rightShoulder = pose.getPoseLandmark(com.google.mlkit.vision.pose.PoseLandmark.RIGHT_SHOULDER)?.position
        val leftHip = pose.getPoseLandmark(com.google.mlkit.vision.pose.PoseLandmark.LEFT_HIP)?.position
        val rightHip = pose.getPoseLandmark(com.google.mlkit.vision.pose.PoseLandmark.RIGHT_HIP)?.position
        val leftKnee = pose.getPoseLandmark(com.google.mlkit.vision.pose.PoseLandmark.LEFT_KNEE)?.position
        val rightKnee = pose.getPoseLandmark(com.google.mlkit.vision.pose.PoseLandmark.RIGHT_KNEE)?.position
        val head = if (leftEar != null && rightEar != null) {
            val left = mapPoint(leftEar.x, leftEar.y)
            val right = mapPoint(rightEar.x, rightEar.y)
            val center = android.graphics.PointF((left.x + right.x) / 2f, (left.y + right.y) / 2f)
            val earDistance = kotlin.math.hypot(left.x - right.x, left.y - right.y)
            val halfWidth = (earDistance * 0.58f).coerceIn(view.width * 0.018f, view.width * 0.075f)
            val halfHeight = (earDistance * 0.82f).coerceIn(view.width * 0.022f, view.width * 0.095f)
            RectF(center.x - halfWidth, center.y - halfHeight, center.x + halfWidth, center.y + halfHeight)
        } else if (leftShoulder != null && rightShoulder != null) {
            val left = mapPoint(leftShoulder.x, leftShoulder.y)
            val right = mapPoint(rightShoulder.x, rightShoulder.y)
            val shoulderWidth = kotlin.math.hypot(left.x - right.x, left.y - right.y)
            val halfWidth = (shoulderWidth * 0.23f).coerceIn(view.width * 0.018f, view.width * 0.075f)
            val headHeight = (shoulderWidth * 0.38f).coerceIn(view.width * 0.025f, view.width * 0.09f)
            val centerX = (left.x + right.x) / 2f
            val shoulderY = (left.y + right.y) / 2f
            RectF(centerX - halfWidth, shoulderY - headHeight * 1.7f, centerX + halfWidth, shoulderY - headHeight * 0.7f)
        } else null
        val body = if (leftShoulder != null && rightShoulder != null && leftHip != null && rightHip != null) {
            val points = listOf(leftShoulder, rightShoulder, leftHip, rightHip).map { mapPoint(it.x, it.y) }
            val shoulderLeft = minOf(points[0].x, points[1].x)
            val shoulderRight = maxOf(points[0].x, points[1].x)
            val shoulderWidth = (shoulderRight - shoulderLeft).coerceAtLeast(view.width * 0.05f)
            val shoulderCenterX = (shoulderLeft + shoulderRight) / 2f
            val left = shoulderCenterX - shoulderWidth * 0.34f
            val right = shoulderCenterX + shoulderWidth * 0.34f
            val top = minOf(points[0].y, points[1].y) + shoulderWidth * 0.06f
            val hipY = maxOf(points[2].y, points[3].y)
            val bottom = hipY - shoulderWidth * 0.12f
            if (bottom > top) RectF(left, top, right, bottom) else null
        } else null
        val lowerBody = if (leftHip != null && rightHip != null && leftKnee != null && rightKnee != null) {
            val hips = listOf(mapPoint(leftHip.x, leftHip.y), mapPoint(rightHip.x, rightHip.y))
            val knees = listOf(mapPoint(leftKnee.x, leftKnee.y), mapPoint(rightKnee.x, rightKnee.y))
            val points = hips + knees
            val left = points.minOf { it.x }
            val right = points.maxOf { it.x }
            val top = minOf(hips[0].y, hips[1].y)
            val bottom = maxOf(knees[0].y, knees[1].y)
            if (right > left && bottom > top) RectF(left, top, right, bottom) else null
        } else null
        val upperSource = if (leftShoulder != null && rightShoulder != null && leftHip != null && rightHip != null) {
            sourceRegion(listOf(leftShoulder, rightShoulder, leftHip, rightHip), sourceWidth, sourceHeight)
        } else null
        val lowerSource = if (leftHip != null && rightHip != null && leftKnee != null && rightKnee != null) {
            sourceRegion(listOf(leftHip, rightHip, leftKnee, rightKnee), sourceWidth, sourceHeight)
        } else null
        val upperColor = upperSource?.let { sampleYuvColor(image, it) }
        val lowerColor = lowerSource?.let { sampleYuvColor(image, it) }
        val signature = if (upperColor != null && lowerColor != null) {
            ClothingSignature(
                upperColor.first, upperColor.second, upperColor.third,
                lowerColor.first, lowerColor.second, lowerColor.third
            )
        } else null
        return PoseTargetSnapshot(head, body, lowerBody, signature)
    }

    private fun sourceRegion(
        points: List<android.graphics.PointF>,
        width: Int,
        height: Int
    ): RectF? {
        val minX = points.minOf { it.x }.coerceIn(0f, width.toFloat())
        val maxX = points.maxOf { it.x }.coerceIn(0f, width.toFloat())
        val minY = points.minOf { it.y }.coerceIn(0f, height.toFloat())
        val maxY = points.maxOf { it.y }.coerceIn(0f, height.toFloat())
        if (maxX - minX < width * 0.025f || maxY - minY < height * 0.025f) return null
        return RectF(
            minX + (maxX - minX) * 0.16f,
            minY + (maxY - minY) * 0.14f,
            maxX - (maxX - minX) * 0.16f,
            maxY - (maxY - minY) * 0.14f
        )
    }

    private fun sampleYuvColor(image: ImageProxy, region: RectF): Triple<Float, Float, Float>? {
        if (image.format != ImageFormat.YUV_420_888) return null
        val planes = image.planes
        if (planes.size < 3) return null
        val yPlane = planes[0]
        val uPlane = planes[1]
        val vPlane = planes[2]
        val left = region.left.toInt().coerceIn(0, image.width - 1)
        val right = region.right.toInt().coerceIn(left + 1, image.width)
        val top = region.top.toInt().coerceIn(0, image.height - 1)
        val bottom = region.bottom.toInt().coerceIn(top + 1, image.height)
        val yBuffer = yPlane.buffer
        val uBuffer = uPlane.buffer
        val vBuffer = vPlane.buffer
        var redTotal = 0L
        var greenTotal = 0L
        var blueTotal = 0L
        var count = 0
        val stepX = maxOf(1, (right - left) / 5)
        val stepY = maxOf(1, (bottom - top) / 5)
        var py = top
        while (py < bottom) {
            var px = left
            while (px < right) {
                val yy = yBuffer.get(yBuffer.position() + py * yPlane.rowStride + px * yPlane.pixelStride).toInt() and 0xff
                val uu = (uBuffer.get(uBuffer.position() + (py / 2) * uPlane.rowStride + (px / 2) * uPlane.pixelStride).toInt() and 0xff) - 128
                val vv = (vBuffer.get(vBuffer.position() + (py / 2) * vPlane.rowStride + (px / 2) * vPlane.pixelStride).toInt() and 0xff) - 128
                val c = (yy - 16).coerceAtLeast(0)
                redTotal += ((298 * c + 409 * vv + 128) shr 8).coerceIn(0, 255)
                greenTotal += ((298 * c - 100 * uu - 208 * vv + 128) shr 8).coerceIn(0, 255)
                blueTotal += ((298 * c + 516 * uu + 128) shr 8).coerceIn(0, 255)
                count++
                px += stepX
            }
            py += stepY
        }
        if (count == 0) return null
        return Triple(redTotal.toFloat() / count, greenTotal.toFloat() / count, blueTotal.toFloat() / count)
    }

    override fun onFire() {
        val view = overlay ?: return
        if (!view.fireShot()) {
            playTone(ToneGenerator.TONE_PROP_NACK, 100)
            return
        }
        playShotSound()
        vibrate(28)
        animateScreenShake()
        view.shootAtCrosshair()
    }

    override fun onHit(damage: Int, headshot: Boolean) {
        playTone(ToneGenerator.TONE_PROP_ACK, 80)
        network?.sendHit(damage, headshot)
    }

    override fun onReload() {
        overlay?.beginReload()
        playTone(ToneGenerator.TONE_PROP_BEEP, 100)
    }

    override fun onReloadFeedback() {
        playTone(ToneGenerator.TONE_PROP_ACK, 60)
        vibrate(18)
    }

    override fun onPlayerLocked() {
        network?.send("PLAYER_LOCKED")
    }

    override fun onCountdownEvent(label: String) {
        if (label == "FIGHT!") {
            playTone(ToneGenerator.TONE_PROP_ACK, 180)
            vibrate(100)
        } else {
            playTone(ToneGenerator.TONE_PROP_BEEP, 100)
            vibrate(35)
        }
    }

    private fun animateScreenShake() {
        val container = gameContainer ?: return
        shakeAnimator?.cancel()
        val direction = if (kotlin.random.Random.nextBoolean()) 1f else -1f
        shakeAnimator = ValueAnimator.ofFloat(0f, 0.35f).apply {
            duration = 350L
            addUpdateListener { animator ->
                val seconds = (animator.animatedValue as Float).toDouble()
                val naturalFrequency = kotlin.math.sqrt(280.0)
                val damping = 22.0 / (2.0 * naturalFrequency)
                val dampedFrequency = naturalFrequency * kotlin.math.sqrt(1.0 - damping * damping)
                val response = kotlin.math.exp(-damping * naturalFrequency * seconds) *
                    (kotlin.math.cos(dampedFrequency * seconds) +
                        damping * naturalFrequency / dampedFrequency * kotlin.math.sin(dampedFrequency * seconds))
                val amplitude = 4f * response.toFloat().coerceAtLeast(0f)
                container.translationX = direction * amplitude
                container.translationY = amplitude * 0.2f
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    container.translationX = 0f
                    container.translationY = 0f
                    shakeAnimator = null
                }
            })
            start()
        }
    }

    override fun onAimChanged(isAiming: Boolean) {
        val camera = boundCamera ?: return
        zoomAnimator?.cancel()
        runCatching { camera.cameraControl.setZoomRatio(1f) }
            .onFailure { error -> android.util.Log.w(TAG, "Could not keep camera at 1x zoom.", error) }
    }

    override fun onRoundLost() {
        network?.send("ROUND_OVER")
    }

    override fun onRematch() {
        network?.send("REMATCH")
        overlay?.resetGame()
    }

    private fun playTone(tone: Int, duration: Int) {
        runCatching { sound?.startTone(tone, duration) }
            .onFailure { android.util.Log.w(TAG, "Audio tone could not be played.", it) }
    }

    private fun playShotSound() {
        val pool = shotSoundPool ?: return
        val sampleId = loadedShotSoundId
        if (sampleId == 0) return
        runCatching { pool.play(sampleId, 1f, 1f, 1, 0, 1f) }
            .onFailure { android.util.Log.w(TAG, "Pistol audio could not be played.", it) }
    }

    private fun vibrate(durationMs: Long) {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                getSystemService(VibratorManager::class.java).defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(durationMs)
            }
        }.onFailure { android.util.Log.w(TAG, "Haptic feedback is unavailable.", it) }
    }

    private fun acquireMulticastLock() {
        if (multicastLock?.isHeld == true) return
        val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        multicastLock = wifi.createMulticastLock("light-wars-discovery").apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun releaseMulticastLock() {
        if (multicastLock?.isHeld == true) multicastLock?.release()
        multicastLock = null
    }

    private fun observeConnectivity() {
        val manager = getSystemService(ConnectivityManager::class.java) ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                mainHandler.post { overlay?.setNetworkStatus("NETWORK AVAILABLE", true) }
            }

            override fun onLost(network: Network) {
                mainHandler.post { overlay?.setNetworkStatus("WI-FI DISCONNECTED", false) }
            }
        }
        networkCallback = callback
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) manager.registerDefaultNetworkCallback(callback)
            else manager.registerNetworkCallback(
                android.net.NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build(),
                callback
            )
        }.onFailure { android.util.Log.w(TAG, "Network status monitoring could not start.", it) }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == CAMERA_PERMISSION_REQUEST) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                if (network?.hasPeer == true || isPractice) beginGame()
                else lobbyStatus?.text = "Camera permission granted. Start or join a room to play."
            } else {
                Toast.makeText(this, "Camera permission is needed for pose detection and gameplay.", Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onDestroy() {
        destroyed = true
        shakeAnimator?.cancel()
        shakeAnimator = null
        gameContainer?.translationX = 0f
        gameContainer?.translationY = 0f
        gameContainer = null
        zoomAnimator?.cancel()
        zoomAnimator = null
        boundCamera = null
        runCatching { cameraProvider?.unbindAll() }
            .onFailure { android.util.Log.w(TAG, "Camera use cases could not be unbound cleanly.", it) }
        runCatching { poseDetector?.close() }
            .onFailure { android.util.Log.w(TAG, "Pose detector could not be closed cleanly.", it) }
        poseDetector = null
        cameraExecutor.shutdownNow()
        network?.close()
        network = null
        releaseMulticastLock()
        networkCallback?.let { callback ->
            runCatching { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(callback) }
        }
        sound?.release()
        sound = null
        runCatching { shotSoundPool?.release() }
            .onFailure { android.util.Log.w(TAG, "Pistol audio could not be released cleanly.", it) }
        shotSoundPool = null
        loadedShotSoundId = 0
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun menuButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        setTextColor(0xffeaf7ff.toInt())
        setBackgroundColor(0xff263643.toInt())
        setOnClickListener { action() }
    }

    private fun spacer(heightDp: Int) = View(this).apply { layoutParams = matchWidth(heightDp.dp()) }
    private fun buttonParams() = LinearLayout.LayoutParams(320.dp(), 54.dp())
    private fun matchWidth(height: Int) = LinearLayout.LayoutParams(MATCH_PARENT, height)
    private fun Int.dp() = (this * resources.displayMetrics.density).toInt()

    companion object {
        private const val TAG = "LightWars"
        private const val CAMERA_PERMISSION_REQUEST = 100
        private const val MATCH_PARENT = LinearLayout.LayoutParams.MATCH_PARENT
        private const val WRAP_CONTENT = LinearLayout.LayoutParams.WRAP_CONTENT
    }
}

private data class DiscoveredRoom(val code: String, val ip: String)
private data class PoseTargetSnapshot(
    val head: RectF?,
    val body: RectF?,
    val lowerBody: RectF?,
    val signature: ClothingSignature?
)

private class RoomNetwork(
    private val onStatus: (String) -> Unit,
    private val onPeerConnected: () -> Unit,
    private val onMessage: (JSONObject) -> Unit
) : AutoCloseable {
    private val io: ExecutorService = Executors.newCachedThreadPool()
    private val timer: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor()
    private val lock = Any()
    private val discovered = java.util.concurrent.ConcurrentHashMap<String, DiscoveredRoom>()
    @Volatile private var server: ServerSocket? = null
    @Volatile private var peer: Socket? = null
    @Volatile private var writer: java.io.BufferedWriter? = null
    @Volatile private var discoverySocket: DatagramSocket? = null
    @Volatile private var active = true
    @Volatile private var lastPongAt = 0L
    @Volatile private var hostMode = false
    @Volatile private var remoteHostIp = ""
    @Volatile private var reconnectScheduled = false
    @Volatile private var heartbeatStarted = false
    @Volatile var roomCode: String = (1000..9999).random().toString()
        private set
    @Volatile var hasPeer: Boolean = false
        private set

    fun host() {
        hostMode = true
        startHeartbeat()
        io.execute {
            val serverSocket = try {
                ServerSocket(PORT)
            } catch (error: Exception) {
                if (active) onStatus("Could not create room: ${error.localizedMessage ?: "server port unavailable"}")
                return@execute
            }
            if (!active) {
                runCatching { serverSocket.close() }
                return@execute
            }
            server = serverSocket
            timer.scheduleAtFixedRate({
                if (active && !serverSocket.isClosed) broadcastBeacon()
            }, 0, 1, TimeUnit.SECONDS)
            onStatus("Room $roomCode is open. Waiting for a player...")
            while (active && !serverSocket.isClosed) {
                try {
                    val socket = serverSocket.accept()
                    if (hasPeer) {
                        socket.close()
                        continue
                    }
                    attach(socket)
                } catch (error: Exception) {
                    if (active) onStatus("Room server disconnected: ${error.localizedMessage ?: "connection error"}")
                }
            }
        }
    }

    fun startDiscovery(callback: (List<DiscoveredRoom>) -> Unit) {
        discovered.clear()
        io.execute {
            val socket = try {
                DatagramSocket(DISCOVERY_PORT).apply {
                    soTimeout = 1_000
                    reuseAddress = true
                    broadcast = true
                }
            } catch (error: Exception) {
                if (active) onStatus("Room search could not start: ${error.localizedMessage ?: "UDP unavailable"}")
                callback(emptyList())
                return@execute
            }
            discoverySocket = socket
            val bytes = ByteArray(1024)
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(4)
            try {
                while (active && System.nanoTime() < deadline) {
                    try {
                        val packet = DatagramPacket(bytes, bytes.size)
                        socket.receive(packet)
                        val data = String(packet.data, packet.offset, packet.length)
                        val json = JSONObject(data)
                        val code = json.optString("code")
                        val ip = json.optString("ip", packet.address.hostAddress ?: "")
                        if (code.length == 4 && ip.isNotBlank()) discovered[code] = DiscoveredRoom(code, ip)
                    } catch (_: java.net.SocketTimeoutException) {
                        // Continue until the short discovery window closes.
                    } catch (_: Exception) {
                        if (active) onStatus("A room beacon could not be read.")
                    }
                }
                callback(discovered.values.toList())
            } finally {
                if (discoverySocket === socket) discoverySocket = null
                socket.close()
            }
        }
    }

    fun roomForCode(code: String): DiscoveredRoom? = discovered[code.uppercase()]

    fun join(address: String) {
        val ip = address.trim()
        hostMode = false
        remoteHostIp = ip
        startHeartbeat()
        io.execute {
            connectToHost(ip)
        }
    }

    private fun connectToHost(ip: String) {
        if (!active || hasPeer) return
        try {
            onStatus("Connecting to $ip...")
            attach(Socket().apply { connect(java.net.InetSocketAddress(ip, PORT), 4_000) })
        } catch (error: Exception) {
            if (active) onStatus("Could not join room: ${error.localizedMessage ?: "connection failed"}")
            scheduleReconnect()
        }
    }

    private fun attach(socket: Socket) {
        synchronized(lock) {
            peer?.close()
            peer = socket
            socket.tcpNoDelay = true
            socket.soTimeout = 0
            writer = socket.getOutputStream().bufferedWriter(Charsets.UTF_8)
            hasPeer = true
            lastPongAt = System.currentTimeMillis()
        }
        onPeerConnected()
        onStatus("Connected to opponent.")
        io.execute {
            try {
                socket.getInputStream().bufferedReader(Charsets.UTF_8).useLines { lines ->
                    lines.forEach { line ->
                        if (active && line.length <= MAX_LINE_LENGTH) {
                            runCatching { JSONObject(line) }
                                .onSuccess { message ->
                                    when (message.optString("type")) {
                                        "PING" -> send("PONG")
                                        "PONG" -> lastPongAt = System.currentTimeMillis()
                                        else -> onMessage(message)
                                    }
                                }
                                .onFailure { onStatus("Ignored an invalid network message.") }
                        }
                    }
                }
            } catch (error: Exception) {
                if (active) onStatus("Opponent disconnected. Check Wi-Fi and rejoin.")
            } finally {
                synchronized(lock) {
                    if (peer === socket) {
                        hasPeer = false
                        peer = null
                        writer = null
                    }
                }
                if (active && !hostMode && !hasPeer) scheduleReconnect()
            }
        }
    }

    fun send(type: String) = sendMessage(JSONObject().put("type", type))

    fun sendHit(damage: Int, headshot: Boolean) {
        sendMessage(JSONObject().put("type", "HIT").put("damage", damage).put("headshot", headshot))
    }

    private fun sendMessage(json: JSONObject) {
        if (!active) return
        try {
            io.execute {
                try {
                    synchronized(lock) {
                        val output = writer ?: return@execute
                        output.write(json.toString())
                        output.newLine()
                        output.flush()
                    }
                } catch (error: Exception) {
                    if (active) onStatus("Message could not be sent: ${error.localizedMessage ?: "connection lost"}")
                }
            }
        } catch (error: java.util.concurrent.RejectedExecutionException) {
            if (active) onStatus("Message could not be queued: ${error.localizedMessage ?: "network is stopping"}")
        }
    }

    private fun heartbeat() {
        if (!active || !hasPeer) return
        if (System.currentTimeMillis() - lastPongAt > HEARTBEAT_TIMEOUT_MS) {
            onStatus("Opponent connection lost. Check Wi-Fi.")
            synchronized(lock) {
                runCatching { peer?.close() }
                peer = null
                writer = null
                hasPeer = false
            }
            scheduleReconnect()
            return
        }
        send("PING")
    }

    @Synchronized
    private fun scheduleReconnect() {
        if (!active || hostMode || remoteHostIp.isBlank() || hasPeer || reconnectScheduled) return
        reconnectScheduled = true
        try {
            timer.schedule({
                synchronized(this@RoomNetwork) { reconnectScheduled = false }
                if (active && !hasPeer) connectToHost(remoteHostIp)
            }, 2, TimeUnit.SECONDS)
        } catch (error: java.util.concurrent.RejectedExecutionException) {
            reconnectScheduled = false
            if (active) onStatus("Reconnect could not be scheduled: ${error.localizedMessage ?: "network is stopping"}")
        }
    }

    @Synchronized
    private fun startHeartbeat() {
        if (heartbeatStarted) return
        heartbeatStarted = true
        timer.scheduleAtFixedRate({ heartbeat() }, 2, 2, TimeUnit.SECONDS)
    }

    private fun broadcastBeacon() {
        var socket: DatagramSocket? = null
        try {
            val datagram = DatagramSocket().apply { broadcast = true }
            socket = datagram
            val beacon = JSONObject().put("code", roomCode).put("ip", localAddress()).put("port", PORT).toString()
            val data = beacon.toByteArray(Charsets.UTF_8)
            datagram.send(DatagramPacket(data, data.size, InetAddress.getByName("255.255.255.255"), DISCOVERY_PORT))
        } catch (error: Exception) {
            onStatus("Room discovery beacon failed: ${error.localizedMessage ?: "network unavailable"}")
        } finally {
            socket?.close()
        }
    }

    private fun localAddress(): String = localWifiAddress()

    override fun close() {
        active = false
        discoverySocket?.close()
        runCatching { peer?.close() }
        runCatching { server?.close() }
        timer.shutdownNow()
        io.shutdownNow()
    }

    companion object {
        private const val PORT = 8988
        private const val DISCOVERY_PORT = 8989
        private const val MAX_LINE_LENGTH = 4096
        private const val HEARTBEAT_TIMEOUT_MS = 8_000L
    }
}

private fun localWifiAddress(): String = try {
    Collections.list(NetworkInterface.getNetworkInterfaces())
        .asSequence()
        .filter { it.isUp && !it.isLoopback }
        .flatMap { networkInterface ->
            Collections.list(networkInterface.inetAddresses)
                .asSequence()
                .filterIsInstance<Inet4Address>()
                .map { networkInterface.name to it }
        }
        .filter { (_, address) -> address.isSiteLocalAddress && !address.isLinkLocalAddress }
        .sortedBy { (name, _) ->
            if (name.startsWith("wlan", ignoreCase = true) || name.startsWith("ap", ignoreCase = true)) 0 else 1
        }
        .firstOrNull()
        ?.second
        ?.hostAddress ?: "unknown"
} catch (error: Exception) {
    android.util.Log.w("LightWars", "Could not determine the local Wi-Fi address.", error)
    "unknown"
}
