
package com.kabanamaster.km_shorts.km_shorts

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.ceil

class MainActivity : FlutterActivity() {

    private val channelName = "km_shorts/render"
    private val mainHandler = Handler(Looper.getMainLooper())

    private var renderWebView: WebView? = null
    private var renderResult: MethodChannel.Result? = null
    private var renderExecutor = Executors.newSingleThreadExecutor()

    private var frameDirectory: File? = null
    private var totalFrames = 0
    private var currentFrame = 0
    private var renderFps = 20

    private val isCancelled = AtomicBoolean(false)

    /*
     * A captura é feita diretamente em 1080x1920.
     * Não ampliamos uma imagem pequena posteriormente.
     */
    private val renderWidth = 1080
    private val renderHeight = 1920

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)

        MethodChannel(
            flutterEngine.dartExecutor.binaryMessenger,
            channelName
        ).setMethodCallHandler { call, result ->

            when (call.method) {
                "renderFrames" -> {
                    if (renderResult != null) {
                        result.error(
                            "RENDER_BUSY",
                            "Já existe uma renderização em curso.",
                            null
                        )
                        return@setMethodCallHandler
                    }

                    val dataJson = call.argument<String>("dataJson")
                    val duration = call.argument<Double>("duration")
                    val fps = call.argument<Int>("fps") ?: 20
                    val outputPath = call.argument<String>("outputDir")

                    if (
                        dataJson.isNullOrBlank() ||
                        duration == null ||
                        duration <= 0 ||
                        outputPath.isNullOrBlank()
                    ) {
                        result.error(
                            "INVALID_ARGUMENTS",
                            "Dados de renderização inválidos.",
                            null
                        )
                        return@setMethodCallHandler
                    }

                    if (fps !in 1..30) {
                        result.error(
                            "INVALID_FPS",
                            "A frequência deve estar entre 1 e 30 FPS.",
                            null
                        )
                        return@setMethodCallHandler
                    }

                    startFrameRendering(
                        dataJson,
                        duration,
                        fps,
                        outputPath,
                        result
                    )
                }

                "cancelRendering" -> {
                    cancelFrameRendering()
                    result.success(true)
                }

                else -> result.notImplemented()
            }
        }
    }

    private fun startFrameRendering(
        dataJson: String,
        duration: Double,
        fps: Int,
        outputPath: String,
        result: MethodChannel.Result
    ) {
        renderResult = result
        renderFps = fps
        isCancelled.set(false)

        totalFrames = ceil(duration * fps)
            .toInt()
            .coerceAtLeast(1)

        currentFrame = 0

        try {
            frameDirectory = File(outputPath)

            if (frameDirectory?.exists() == true) {
                frameDirectory?.deleteRecursively()
            }

            if (frameDirectory?.mkdirs() != true) {
                finishWithError(
                    "DIRECTORY_ERROR",
                    "Não foi possível criar a pasta das imagens."
                )
                return
            }

            createRenderWebView(dataJson)

        } catch (e: Exception) {
            finishWithError(
                "RENDER_START_ERROR",
                e.message ?: "Não foi possível iniciar a renderização."
            )
        }
    }

    private fun createRenderWebView(dataJson: String) {
        try {
            val root = findViewById<ViewGroup>(android.R.id.content)
            val webView = WebView(this)

            renderWebView = webView

            webView.setBackgroundColor(Color.rgb(5, 5, 9))
            webView.settings.javaScriptEnabled = true
            webView.settings.domStorageEnabled = true
            webView.settings.loadsImagesAutomatically = true
            webView.settings.allowFileAccess = true

            /*
             * Não forçamos a camada de software.
             * Mantemos a configuração normal da WebView.
             */
            webView.layoutParams = FrameLayout.LayoutParams(
                renderWidth,
                renderHeight
            )

            webView.translationX = -3000f
            webView.translationY = 0f

            root.addView(webView)

            webView.measure(
                View.MeasureSpec.makeMeasureSpec(
                    renderWidth,
                    View.MeasureSpec.EXACTLY
                ),
                View.MeasureSpec.makeMeasureSpec(
                    renderHeight,
                    View.MeasureSpec.EXACTLY
                )
            )

            webView.layout(
                0,
                0,
                renderWidth,
                renderHeight
            )

            webView.webViewClient = object : WebViewClient() {

                override fun onPageFinished(
                    view: WebView?,
                    url: String?
                ) {
                    super.onPageFinished(view, url)

                    if (
                        isCancelled.get() ||
                        renderWebView !== webView
                    ) return

                    val encoded = Base64.encodeToString(
                        dataJson.toByteArray(Charsets.UTF_8),
                        Base64.NO_WRAP
                    )

                    val javascript =
                        "window.kmSetData(JSON.parse(" +
                        "decodeURIComponent(escape(atob('$encoded')))" +
                        ")); true;"

                    webView.evaluateJavascript(javascript) {
                        if (!isCancelled.get()) {
                            waitForDataReady(webView, 150)
                        }
                    }
                }
            }

            webView.loadUrl(
                "file:///android_asset/flutter_assets/assets/shorts_preview.html"
            )

        } catch (e: Exception) {
            finishWithError(
                "WEBVIEW_ERROR",
                e.message ?: "Não foi possível preparar a pré-visualização."
            )
        }
    }

    private fun waitForDataReady(
        webView: WebView,
        attemptsLeft: Int
    ) {
        if (
            isCancelled.get() ||
            renderWebView !== webView
        ) return

        webView.evaluateJavascript(
            "window.kmDataReady === true;"
        ) { value ->

            if (
                isCancelled.get() ||
                renderWebView !== webView
            ) return@evaluateJavascript

            if (value == "true") {
                currentFrame = 0
                captureNextFrame()
                return@evaluateJavascript
            }

            if (attemptsLeft <= 0) {
                finishWithError(
                    "PREVIEW_TIMEOUT",
                    "A pré-visualização não ficou pronta dentro de 15 segundos."
                )
                return@evaluateJavascript
            }

            mainHandler.postDelayed({
                waitForDataReady(webView, attemptsLeft - 1)
            }, 100)
        }
    }

    private fun captureNextFrame() {
        val webView = renderWebView ?: return

        if (isCancelled.get()) return

        if (currentFrame >= totalFrames) {
            finishRendering()
            return
        }

        val seconds = currentFrame.toDouble() / renderFps

        webView.evaluateJavascript(
            "window.kmRenderFrame($seconds);"
        ) {

            if (
                isCancelled.get() ||
                renderWebView !== webView
            ) return@evaluateJavascript

            webView.postOnAnimation {

                if (
                    isCancelled.get() ||
                    renderWebView !== webView
                ) return@postOnAnimation

                captureCurrentFrame(webView)
            }
        }
    }

    private fun captureCurrentFrame(webView: WebView) {
        if (
            isCancelled.get() ||
            renderWebView !== webView
        ) return

        var bitmap: Bitmap? = null

        try {
            /*
             * Captura direta em 1080x1920.
             * Sem scale(3) e sem ampliação posterior.
             */
            bitmap = Bitmap.createBitmap(
                renderWidth,
                renderHeight,
                Bitmap.Config.ARGB_8888
            )

            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.rgb(5, 5, 9))

            webView.draw(canvas)

            val frameNumber =
                currentFrame.toString().padStart(6, '0')

            val outputFile = File(
                frameDirectory,
                "frame_$frameNumber.jpg"
            )

            val frameIndex = currentFrame
            val frameBitmap = bitmap

            renderExecutor.execute {
                try {
                    if (isCancelled.get()) {
                        if (!frameBitmap.isRecycled) {
                            frameBitmap.recycle()
                        }
                        return@execute
                    }

                    FileOutputStream(outputFile).use { stream ->
                        frameBitmap.compress(
                            Bitmap.CompressFormat.JPEG,
                            88,
                            stream
                        )
                    }

                    if (!frameBitmap.isRecycled) {
                        frameBitmap.recycle()
                    }

                    mainHandler.post {
                        if (
                            !isCancelled.get() &&
                            renderWebView === webView
                        ) {
                            currentFrame = frameIndex + 1
                            captureNextFrame()
                        }
                    }

                } catch (e: Exception) {
                    if (!frameBitmap.isRecycled) {
                        frameBitmap.recycle()
                    }

                    mainHandler.post {
                        if (!isCancelled.get()) {
                            finishWithError(
                                "FRAME_WRITE_ERROR",
                                e.message ?: "Erro ao guardar uma imagem."
                            )
                        }
                    }
                }
            }

            bitmap = null

        } catch (e: Exception) {
            bitmap?.let {
                if (!it.isRecycled) {
                    it.recycle()
                }
            }

            finishWithError(
                "FRAME_CAPTURE_ERROR",
                e.message ?: "Erro ao capturar uma imagem."
            )
        }
    }

    private fun finishRendering() {
        if (isCancelled.get()) return

        val path = frameDirectory?.absolutePath

        cleanWebView()

        val result = renderResult
        renderResult = null

        if (path == null) {
            result?.error(
                "RENDER_ERROR",
                "A pasta das imagens não foi encontrada.",
                null
            )
        } else {
            result?.success(path)
        }
    }

    private fun finishWithError(
        code: String,
        message: String
    ) {
        if (isCancelled.get()) return

        cleanWebView()

        val result = renderResult
        renderResult = null

        result?.error(code, message, null)
    }

    private fun cancelFrameRendering() {
        isCancelled.set(true)

        cleanWebView()

        frameDirectory?.deleteRecursively()
        frameDirectory = null

        val result = renderResult
        renderResult = null

        result?.error(
            "RENDER_CANCELLED",
            "A renderização foi cancelada.",
            null
        )
    }

    private fun cleanWebView() {
        mainHandler.removeCallbacksAndMessages(null)

        renderWebView?.let { webView ->
            try {
                (webView.parent as? ViewGroup)?.removeView(webView)
                webView.stopLoading()
                webView.destroy()
            } catch (_: Exception) {
            }
        }

        renderWebView = null

        try {
            renderExecutor.shutdownNow()
        } catch (_: Exception) {
        }

        renderExecutor = Executors.newSingleThreadExecutor()
    }

    override fun onDestroy() {
        isCancelled.set(true)
        cleanWebView()
        super.onDestroy()
    }
}
