package io.github.daisukikaffuchino.hoshimi.scanner

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.databinding.ActivityScannerBinding
import io.github.daisukikaffuchino.hoshimi.routing.NavigationInputResolver
import io.github.daisukikaffuchino.hoshimi.routing.ShellIntents
import io.github.daisukikaffuchino.hoshimi.ui.SafeSystemLaunch.launchSafely
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Pure Camera2 + ZXing (`com.google.zxing:core`) zero-.so QR & barcode scanner Activity.
 * Supports live scanning, flashlight toggle, and SAF gallery image decoding.
 */
class ScannerActivity : FragmentActivity() {

    private lateinit var binding: ActivityScannerBinding
    private val analyzer = QrFrameAnalyzer()
    private var cameraController: Camera2PreviewController? = null
    private var hasRequestedCameraPermission: Boolean = false

    private val requestCameraPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startCamera()
        } else {
            Toast.makeText(this, R.string.scanner_permission_denied, Toast.LENGTH_SHORT).show()
        }
    }

    private val pickGalleryImage = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) decodeFromGalleryUri(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityScannerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupInsets()
        syncSystemBars()
        binding.scannerBackButton.setOnClickListener { finish() }
        binding.scannerGalleryButton.setOnClickListener {
            pickGalleryImage.launchSafely(
                this,
                "image/*",
                R.string.system_gallery_unavailable_toast
            )
        }
        binding.scannerTorchButton.setOnClickListener {
            val enabled = cameraController?.toggleTorch() == true
            binding.scannerTorchButton.setText(
                if (enabled) R.string.scanner_torch_on else R.string.scanner_torch_off
            )
            binding.scannerTorchButton.setIconResource(
                if (enabled) R.drawable.ic_sym_flashlight_on else R.drawable.ic_sym_flashlight_off
            )
        }
    }

    private fun syncSystemBars() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false
    }

    override fun onResume() {
        super.onResume()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            startCamera()
        } else if (!hasRequestedCameraPermission) {
            hasRequestedCameraPermission = true
            requestCameraPermission.launch(Manifest.permission.CAMERA)
        }
    }

    override fun onPause() {
        cameraController?.stop()
        cameraController = null
        super.onPause()
    }

    private fun setupInsets() {
        val baseTop = binding.scannerTopBar.paddingTop
        val baseBottom = binding.scannerBottomBar.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.scannerRoot) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            binding.scannerTopBar.setPadding(
                binding.scannerTopBar.paddingLeft,
                baseTop + bars.top,
                binding.scannerTopBar.paddingRight,
                binding.scannerTopBar.paddingBottom
            )
            binding.scannerBottomBar.setPadding(
                binding.scannerBottomBar.paddingLeft,
                binding.scannerBottomBar.paddingTop,
                binding.scannerBottomBar.paddingRight,
                baseBottom + bars.bottom
            )
            insets
        }
        ViewCompat.requestApplyInsets(binding.scannerRoot)
    }

    private fun startCamera() {
        if (cameraController != null) return
        cameraController = Camera2PreviewController(
            context = this,
            textureView = binding.cameraTextureView,
            analyzer = analyzer,
            onQrDecoded = { text ->
                runOnUiThread { handleDecodedText(text) }
            },
            onCameraError = { msg ->
                runOnUiThread {
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                }
            }
        ).also { it.start() }
    }

    private fun decodeFromGalleryUri(uri: Uri) {
        lifecycleScope.launch {
            val decoded = withContext(Dispatchers.IO) {
                runCatching {
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                    val maxDim = maxOf(opts.outWidth, opts.outHeight)
                    val sampleSize = if (maxDim > 1400) (maxDim / 1000).coerceAtLeast(2) else 1
                    val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                    val bmp = contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it, null, decodeOpts)
                    } ?: return@runCatching null
                    val w = bmp.width
                    val h = bmp.height
                    val pixels = IntArray(w * h)
                    bmp.getPixels(pixels, 0, w, 0, 0, w, h)
                    bmp.recycle()
                    QrFrameAnalyzer().decodeRgbPixels(pixels, w, h)
                }.getOrNull()
            }
            if (isFinishing || isDestroyed) return@launch
            if (!decoded.isNullOrBlank()) {
                handleDecodedText(decoded)
            } else {
                Toast.makeText(this@ScannerActivity, R.string.scanner_no_code_found, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun handleDecodedText(raw: String) {
        if (isFinishing || isDestroyed) return
        val trimmed = raw.trim()
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            startActivity(ShellIntents.openUrl(this, trimmed, newTab = true, source = "scanner"))
            finish()
            return
        }

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.scanner_result_title)
            .setMessage(trimmed)
            .setPositiveButton(R.string.scanner_action_search) { _, _ ->
                val url = NavigationInputResolver.resolveUserInput(trimmed)
                startActivity(ShellIntents.openUrl(this, url, newTab = true, source = "scanner_text"))
                finish()
            }
            .setNeutralButton(R.string.scanner_action_copy) { _, _ ->
                val cm = getSystemService(ClipboardManager::class.java)
                cm?.setPrimaryClip(ClipData.newPlainText("Hoshimi QR", trimmed))
                Toast.makeText(this, R.string.pass_copied_toast, Toast.LENGTH_SHORT).show()
                cameraController?.resumeScanning()
            }
            .setNegativeButton(R.string.scanner_action_rescan) { _, _ ->
                cameraController?.resumeScanning()
            }
            .setOnCancelListener {
                cameraController?.resumeScanning()
            }
            .show()
    }

    companion object {
        fun createIntent(context: Context): Intent = Intent(context, ScannerActivity::class.java)
    }
}
