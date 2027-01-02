package io.github.daisukikaffuchino.hoshimi.pdf

import java.util.Locale

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.system.Os
import android.text.InputType
import android.util.LruCache
import android.view.ViewGroup
import io.github.daisukikaffuchino.hoshimi.ui.MaterialDialogInputs
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.databinding.ActivityPdfViewerBinding
import io.github.daisukikaffuchino.hoshimi.routing.ShellIntents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import io.github.daisukikaffuchino.hoshimi.ui.applySystemBarInsets
import io.github.daisukikaffuchino.hoshimi.ui.enableEdgeToEdgeAndSyncBars
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri

/**
 * Built-in zero-.so PDF reader powered by Android's native [PdfRenderer].
 * Lazily renders pages on `Dispatchers.IO` into an LRU bitmap cache with zoom & page-jump support.
 */
class PdfViewerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPdfViewerBinding
    private var fileDescriptor: ParcelFileDescriptor? = null
    private var pdfRenderer: PdfRenderer? = null
    private val renderMutex = Mutex()
    @Volatile
    private var isClosed: Boolean = false
    private var zoomScale: Float = 1.0f
    private var pageCount: Int = 0

    private val pageCache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    private lateinit var adapter: PdfPageAdapter
    private lateinit var layoutManager: LinearLayoutManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPdfViewerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        enableEdgeToEdgeAndSyncBars()

        binding.pdfRoot.applySystemBarInsets(
            headerView = binding.pdfHeader,
            contentView = binding.pdfRecyclerView
        )
        binding.pdfBackButton.setOnClickListener { finish() }

        val isInternal = ShellIntents.isInternalIntent(intent)
        val uri = resolveSafePdfUri(isInternal)
        val title = intent.getStringExtra(EXTRA_TITLE) ?: uri?.lastPathSegment ?: "PDF"
        binding.pdfTitleView.text = title

        if (uri == null || !openPdf(uri, isInternal)) {
            Toast.makeText(this, R.string.pdf_open_failed, Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        layoutManager = LinearLayoutManager(this)
        adapter = PdfPageAdapter()
        binding.pdfRecyclerView.layoutManager = layoutManager
        binding.pdfRecyclerView.adapter = adapter
        binding.pdfRecyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                val first = layoutManager.findFirstVisibleItemPosition().coerceAtLeast(0)
                updatePageLabel(first + 1)
            }
        })

        binding.pdfZoomOutButton.setOnClickListener { adjustZoom(-0.25f) }
        binding.pdfZoomInButton.setOnClickListener { adjustZoom(+0.25f) }
        binding.pdfPageJumpButton.setOnClickListener { showPageJumpDialog() }
        updatePageLabel(1)
    }

    override fun onDestroy() {
        isClosed = true
        pageCache.evictAll()
        val rendererToClose = pdfRenderer
        val pfdToClose = fileDescriptor
        pdfRenderer = null
        fileDescriptor = null
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            renderMutex.withLock {
                runCatching { rendererToClose?.close() }
                runCatching { pfdToClose?.close() }
            }
        }
        super.onDestroy()
    }

    private fun protectedAppDirectories(): List<String> = buildList {
        applicationInfo.dataDir?.takeIf { it.isNotBlank() }?.let(::add)
        applicationInfo.deviceProtectedDataDir?.takeIf { it.isNotBlank() }?.let(::add)
    }

    private fun resolveSafePdfUri(isInternal: Boolean): Uri? {
        val rawUri = intent.data ?: if (isInternal) {
            intent.getStringExtra(EXTRA_URI)?.let { runCatching { it.toUri() }.getOrNull() }
        } else {
            null
        } ?: return null

        if (!isInternal) {
            val scheme = rawUri.scheme?.lowercase().orEmpty()
            val ownAuthority = "${packageName}.fileprovider"
            when (scheme) {
                "content" -> {
                    if (rawUri.authority.equals(ownAuthority, ignoreCase = true)) {
                        return null
                    }
                }
                "file" -> {
                    if (PdfUriSecurityPolicy.isBlockedExternalRawPath(
                            rawFilePath = rawUri.path,
                            protectedDirPaths = protectedAppDirectories(),
                            packageName = packageName
                        )
                    ) {
                        return null
                    }
                }
                else -> return null
            }
        }
        return rawUri
    }

    private fun openPdf(uri: Uri, isInternal: Boolean): Boolean {
        return runCatching {
            val pfd = contentResolver.openFileDescriptor(uri, "r") ?: return false
            if (!isInternal) {
                val fdTarget = runCatching { Os.readlink("/proc/self/fd/${pfd.fd}") }.getOrNull()
                if (fdTarget != null && fdTarget.startsWith('/')) {
                    val canonicalFdTarget = runCatching { java.io.File(fdTarget).canonicalPath }
                        .getOrDefault(fdTarget)
                    if (PdfUriSecurityPolicy.isBlockedCanonicalPath(
                            canonicalTargetPath = canonicalFdTarget,
                            protectedDirPaths = protectedAppDirectories(),
                            packageName = packageName
                        )
                    ) {
                        runCatching { pfd.close() }
                        return false
                    }
                }
            }
            fileDescriptor = pfd
            val renderer = PdfRenderer(pfd)
            pdfRenderer = renderer
            pageCount = renderer.pageCount
            pageCount > 0
        }.getOrDefault(false)
    }

    private fun adjustZoom(delta: Float) {
        val next = (zoomScale + delta).coerceIn(0.75f, 2.5f)
        if (next == zoomScale) return
        zoomScale = next
        pageCache.evictAll()
        if (adapter.itemCount > 0) {
            adapter.notifyItemRangeChanged(0, adapter.itemCount)
        }
    }

    private fun updatePageLabel(currentOneBased: Int) {
        binding.pdfPageJumpButton.text = String.format(
            Locale.getDefault(),
            "%d / %d",
            currentOneBased.coerceIn(1, pageCount.coerceAtLeast(1)),
            pageCount
        )
    }

    private fun showPageJumpDialog() {
        val (field, input) = MaterialDialogInputs.createField(
            context = this,
            hint = "1 - $pageCount",
            inputType = InputType.TYPE_CLASS_NUMBER
        )
        val box = MaterialDialogInputs.createContainer(this, field)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.pdf_jump_title)
            .setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val page = input.text?.toString()?.toIntOrNull() ?: return@setPositiveButton
                val idx = (page - 1).coerceIn(0, (pageCount - 1).coerceAtLeast(0))
                layoutManager.scrollToPositionWithOffset(idx, 0)
                updatePageLabel(idx + 1)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private suspend fun renderPage(pageIndex: Int, targetWidthPx: Int): Bitmap? {
        val cacheKey = "${pageIndex}_${targetWidthPx}"
        pageCache.get(cacheKey)?.let { return it }

        return withContext(Dispatchers.IO) {
            renderMutex.withLock {
                if (isClosed) return@withLock null
                val renderer = pdfRenderer ?: return@withLock null
                if (pageIndex !in 0 until renderer.pageCount) return@withLock null
                renderer.openPage(pageIndex).use { page ->
                    val maxPixels = 8_000_000L
                    val maxHeight = 4096
                    var width = targetWidthPx.coerceIn(360, 2400)
                    var height = ((width.toFloat() / page.width.coerceAtLeast(1)) * page.height)
                        .toInt()
                        .coerceIn(360, maxHeight)
                    if (width.toLong() * height.toLong() > maxPixels) {
                        val scale = kotlin.math.sqrt(maxPixels.toDouble() / (width.toDouble() * height.toDouble()))
                        width = (width * scale).toInt().coerceAtLeast(360)
                        height = (height * scale).toInt().coerceAtLeast(360)
                    }
                    val bmp = createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    val pageBg = ContextCompat.getColor(this@PdfViewerActivity, R.color.hoshimi_pdf_page_bg)
                    bmp.eraseColor(pageBg)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    pageCache.put(cacheKey, bmp)
                    bmp
                }
            }
        }
    }

    private inner class PdfPageAdapter : RecyclerView.Adapter<PdfPageAdapter.PageHolder>() {
        override fun getItemCount(): Int = pageCount

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageHolder {
            val imageView = ImageView(parent.context).apply {
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = (10 * resources.displayMetrics.density).toInt()
                }
                adjustViewBounds = true
                scaleType = ImageView.ScaleType.FIT_CENTER
                setBackgroundColor(ContextCompat.getColor(parent.context, R.color.hoshimi_pdf_page_bg))
            }
            return PageHolder(imageView)
        }

        override fun onBindViewHolder(holder: PageHolder, position: Int) {
            holder.bind(position)
        }

        override fun onViewRecycled(holder: PageHolder) {
            holder.cancel()
            super.onViewRecycled(holder)
        }

        inner class PageHolder(private val imageView: ImageView) : RecyclerView.ViewHolder(imageView) {
            private var renderJob: Job? = null

            fun bind(pageIndex: Int) {
                cancel()
                imageView.setImageDrawable(null)
                val baseWidth = resources.displayMetrics.widthPixels
                val targetWidth = (baseWidth * zoomScale).toInt().coerceAtMost(2400)
                renderJob = lifecycleScope.launch {
                    val bmp = renderPage(pageIndex, targetWidth)
                    if (bmp != null && bindingAdapterPosition == pageIndex) {
                        imageView.setImageBitmap(bmp)
                    }
                }
            }

            fun cancel() {
                renderJob?.cancel()
                renderJob = null
            }
        }
    }

    companion object {
        private const val EXTRA_URI = "extra_pdf_uri"
        private const val EXTRA_TITLE = "extra_pdf_title"

        fun createIntent(context: Context, uri: Uri, title: String? = null): Intent =
            ShellIntents.tagInternal(
                Intent(context, PdfViewerActivity::class.java).apply {
                    data = uri
                    putExtra(EXTRA_URI, uri.toString())
                    if (!title.isNullOrBlank()) putExtra(EXTRA_TITLE, title)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            )
    }
}
