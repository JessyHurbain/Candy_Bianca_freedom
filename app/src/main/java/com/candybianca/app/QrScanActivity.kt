package com.candybianca.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Scan en direct d'un QR code avec l'aperçu caméra dans l'application.
 * Renvoie le texte lu dans [EXTRA_QR_TEXT] ; la validation et la confirmation
 * restent faites par MainActivity, comme pour la photo et l'image choisie.
 */
class QrScanActivity : ComponentActivity() {

    companion object {
        const val EXTRA_QR_TEXT = "qr_text"
        private const val ANALYSIS_INTERVAL_MS = 120L
    }

    private lateinit var previewView: PreviewView
    private lateinit var tvHint: TextView
    private lateinit var btnTorch: TextView
    private var camera: Camera? = null
    private var torchOn = false
    private var analysisExecutor: ExecutorService? = null
    private var detected = false

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startCamera() else showPermissionDenied()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_qr_scan)
        previewView = findViewById(R.id.previewView)
        tvHint = findViewById(R.id.tvLiveHint)
        btnTorch = findViewById(R.id.btnLiveTorch)
        findViewById<TextView>(R.id.btnLiveClose).setOnClickListener { finish() }
        btnTorch.setOnClickListener { toggleTorch() }
        if (hasCameraPermission()) {
            startCamera()
        } else {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun hasCameraPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun showPermissionDenied() {
        previewView.visibility = View.GONE
        btnTorch.visibility = View.GONE
        tvHint.text = "Sans accès à l'appareil photo, le scan en direct ne peut pas fonctionner. " +
            "Fermez cet écran et utilisez « Choisir une image » dans ⚙."
    }

    private fun startCamera() {
        previewView.visibility = View.VISIBLE
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val provider = future.get()
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                    .build()
                val executor = Executors.newSingleThreadExecutor()
                analysisExecutor = executor
                analysis.setAnalyzer(executor, QrAnalyzer { text -> onQrDetected(text) })
                provider.unbindAll()
                if (provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) {
                    camera = provider.bindToLifecycle(
                        this, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis
                    )
                    btnTorch.visibility = if (camera?.cameraInfo?.hasFlashUnit() == true) View.VISIBLE else View.GONE
                } else {
                    tvHint.text = "Aucune caméra arrière disponible sur cet appareil."
                }
            } catch (e: Exception) {
                tvHint.text = "Caméra indisponible : ${e.message ?: "erreur"}."
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun toggleTorch() {
        val c = camera ?: return
        torchOn = !torchOn
        runCatching { c.cameraControl.enableTorch(torchOn) }
            .onFailure { torchOn = false }
        btnTorch.text = if (torchOn) "Éteindre la torche" else "Torche"
    }

    private fun onQrDetected(text: String) {
        if (detected || isFinishing) return
        detected = true
        runOnUiThread {
            if (isFinishing) return@runOnUiThread
            setResult(RESULT_OK, Intent().putExtra(EXTRA_QR_TEXT, text))
            finish()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        analysisExecutor?.shutdown()
        analysisExecutor = null
    }

    /** Lit le QR code sur chaque image (au plus une tentative toutes les 120 ms), puis s'arrête au premier résultat. */
    private class QrAnalyzer(private val onFound: (String) -> Unit) : ImageAnalysis.Analyzer {
        private val found = AtomicBoolean(false)
        private var lastTry = 0L
        // Buffers réutilisés d'une image à l'autre pour éviter d'allouer plusieurs Mo à chaque essai.
        private var yData = ByteArray(0)
        private var row = ByteArray(0)

        override fun analyze(image: ImageProxy) {
            try {
                if (found.get()) return
                val now = SystemClock.elapsedRealtime()
                if (now - lastTry < ANALYSIS_INTERVAL_MS) return
                lastTry = now
                val text = decodeYPlane(image) ?: return
                if (text.isNotBlank() && found.compareAndSet(false, true)) onFound(text)
            } finally {
                image.close()
            }
        }

        private fun decodeYPlane(image: ImageProxy): String? {
            val plane = try {
                image.planes[0]
            } catch (_: Exception) {
                return null
            }
            val width = image.width
            val height = image.height
            if (width <= 0 || height <= 0) return null
            val buffer = plane.buffer
            val rowStride = plane.rowStride
            val pixelStride = plane.pixelStride
            val needed = width * height
            if (yData.size < needed) yData = ByteArray(needed)
            if (row.size < rowStride) row = ByteArray(rowStride)
            val data = yData
            val rowBuf = row
            val limit = buffer.limit()
            for (y in 0 until height) {
                val start = y * rowStride
                if (start >= limit) break
                val len = minOf(rowStride, limit - start)
                buffer.position(start)
                buffer.get(rowBuf, 0, len)
                val out = y * width
                if (pixelStride == 1) {
                    System.arraycopy(rowBuf, 0, data, out, minOf(width, len))
                } else {
                    for (x in 0 until width) {
                        val idx = x * pixelStride
                        if (idx >= len) break
                        data[out + x] = rowBuf[idx]
                    }
                }
            }
            return QrYuvDecoder.decode(data, width, height)
        }
    }
}
