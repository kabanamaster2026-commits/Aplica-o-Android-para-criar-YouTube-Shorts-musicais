package com.kabanamaster.km_shorts.km_shorts

import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale

private val Background = Color(0xFF07060B)
private val Panel = Color(0xFF15121D)
private val Purple = Color(0xFF9860E8)
private val LightPurple = Color(0xFFC9A3FF)
private val Muted = Color(0xFF96909F)
private val SuccessGreen = Color(0xFF55D68B)

private data class LyricLine(
    val timeMs: Long,
    val text: String
)

private data class TrackMetadata(
    val title: String,
    val artist: String,
    val album: String
)

private data class LyricsData(
    val lines: List<LyricLine>,
    val synced: Boolean
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            KMShortsApp()
        }
    }
}

@Composable
private fun KMShortsApp() {

    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()

    val player = remember {
        ExoPlayer.Builder(context).build()
    }

    var audioUri by remember { mutableStateOf<Uri?>(null) }
    var coverData by remember { mutableStateOf("") }

    var songTitle by remember { mutableStateOf("") }
    var artist by remember { mutableStateOf("") }
    var album by remember { mutableStateOf("") }

    var lyrics by remember {
        mutableStateOf(emptyList<LyricLine>())
    }

    var lyricsSynced by remember { mutableStateOf(false) }

    var durationMs by remember { mutableLongStateOf(0L) }
    var currentPositionMs by remember { mutableLongStateOf(0L) }

    var excerptStartMs by remember { mutableLongStateOf(0L) }
    var excerptEndMs by remember { mutableLongStateOf(0L) }

    var startText by remember { mutableStateOf("00:00.000") }
    var endText by remember { mutableStateOf("00:00.000") }

    var isPlaying by remember { mutableStateOf(false) }
    var webReady by remember { mutableStateOf(false) }
    var previewWebView by remember { mutableStateOf<WebView?>(null) }

    var busy by remember { mutableStateOf(false) }
    var exportJob by remember { mutableStateOf<Job?>(null) }
    var exportProgress by remember { mutableFloatStateOf(0f) }

    var statusMessage by remember {
        mutableStateOf("Escolhe uma música para começar.")
    }

    fun searchTrackData() {

        if (busy || exportJob != null) return

        val title = songTitle.trim()
        val performer = artist.trim()

        if (title.isBlank() || performer.isBlank()) {
            statusMessage =
                "Preenche o título e o artista para procurar letras e capa."
            return
        }

        scope.launch {

            busy = true

            try {

                statusMessage = "A procurar letras sincronizadas gratuitamente…"

                val foundLyrics = withContext(Dispatchers.IO) {
                    searchLyrics(title, performer)
                }

                if (foundLyrics != null && foundLyrics.lines.isNotEmpty()) {
                    lyrics = foundLyrics.lines
                    lyricsSynced = foundLyrics.synced
                } else {
                    lyrics = emptyList()
                    lyricsSynced = false
                }

                if (coverData.isBlank()) {

                    statusMessage = "A procurar a capa do single…"

                    val foundCover = withContext(Dispatchers.IO) {
                        searchSingleCover(title, performer)
                    }

                    if (!foundCover.isNullOrBlank()) {
                        coverData = foundCover
                    }
                }

                statusMessage = when {
                    lyrics.isNotEmpty() && lyricsSynced && coverData.isNotBlank() ->
                        "Letra sincronizada encontrada! Capa encontrada. Confirma o resultado."

                    lyrics.isNotEmpty() && lyricsSynced ->
                        "Letra sincronizada encontrada! Carrega a capa manualmente se necessário."

                    lyrics.isNotEmpty() && coverData.isNotBlank() ->
                        "Letras e capa encontradas, mas as letras não estão sincronizadas."

                    lyrics.isNotEmpty() ->
                        "Letras encontradas, mas sem sincronização. Carrega a capa manualmente se necessário."

                    coverData.isNotBlank() ->
                        "Capa encontrada. Não foram encontradas letras."

                    else ->
                        "Sem resultados. Confirma o título e o artista."
                }

            } catch (e: Exception) {

                statusMessage = "Erro na pesquisa: " +
                    (e.message ?: "verifica a ligação à Internet.")

            } finally {
                busy = false
            }
        }
    }

    val audioPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->

        if (uri != null) {

            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
            }

            audioUri = uri

            val meta = readMetadata(context, uri)
            val fileName = displayName(context, uri)

            songTitle = meta.title.ifBlank {
                fileName.substringBeforeLast(".", fileName)
            }

            artist = meta.artist
            album = meta.album

            lyrics = emptyList()
            lyricsSynced = false
            coverData = ""

            player.pause()
            player.stop()
            player.clearMediaItems()
            player.setMediaItem(MediaItem.fromUri(uri))
            player.prepare()

            durationMs = 0L
            currentPositionMs = 0L
            excerptStartMs = 0L
            excerptEndMs = 0L

            startText = "00:00.000"
            endText = "00:00.000"

            statusMessage = if (artist.isNotBlank()) {
                "Música carregada. A procurar letras e capa…"
            } else {
                "Música carregada. Confirma o artista e inicia a pesquisa."
            }

            if (songTitle.isNotBlank() && artist.isNotBlank()) {
                scope.launch {
                    delay(500)
                    searchTrackData()
                }
            }
        }
    }

    val coverPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->

        if (uri != null) {

            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
            }

            try {

                val bytes = context.contentResolver
                    .openInputStream(uri)
                    ?.use { it.readBytes() }

                if (bytes != null) {

                    val mime = context.contentResolver.getType(uri)
                        ?: "image/jpeg"

                    coverData = "data:" + mime + ";base64," +
                        android.util.Base64.encodeToString(
                            bytes,
                            android.util.Base64.NO_WRAP
                        )

                    statusMessage = "Capa manual carregada."

                } else {
                    statusMessage = "Não foi possível ler a imagem."
                }

            } catch (_: Exception) {
                statusMessage = "Erro ao carregar a capa."
            }
        }
    }

    DisposableEffect(player) {
        onDispose {
            player.release()
        }
    }

    // CORREÇÃO: o efeito deixa de depender da alteração da referência do WebView.
    DisposableEffect(Unit) {
        onDispose {
            previewWebView?.let { webView ->
                webView.stopLoading()
                webView.loadUrl("about:blank")
                webView.destroy()
            }

            previewWebView = null
            webReady = false
        }
    }

    LaunchedEffect(player) {

        while (true) {

            val actualDuration = player.duration

            if (actualDuration > 0L) {

                durationMs = actualDuration

                if (excerptEndMs == 0L) {
                    excerptEndMs = actualDuration
                    endText = formatTime(actualDuration)
                } else if (excerptEndMs > actualDuration) {
                    excerptEndMs = actualDuration
                    endText = formatTime(actualDuration)
                }
            }

            currentPositionMs =
                player.currentPosition.coerceAtLeast(0L)

            isPlaying = player.isPlaying

            delay(100L)
        }
    }

    LaunchedEffect(player, excerptStartMs, excerptEndMs) {

        while (true) {

            if (
                player.isPlaying &&
                excerptEndMs > excerptStartMs &&
                player.currentPosition >= excerptEndMs
            ) {
                player.pause()
                player.seekTo(excerptStartMs)
            }

            delay(30L)
        }
    }

    LaunchedEffect(
        webReady,
        previewWebView,
        songTitle,
        artist,
        lyrics,
        coverData,
        excerptStartMs,
        excerptEndMs
    ) {

        val web = previewWebView

        if (webReady && web != null) {

            val data = JSONObject()

            data.put(
                "title",
                songTitle.ifBlank { "Título da música" }
            )

            data.put(
                "artist",
                artist.ifBlank { "Nome do artista" }
            )

            data.put(
                "segmentDuration",
                ((excerptEndMs - excerptStartMs)
                    .coerceAtLeast(100L)) / 1000.0
            )

            data.put("cover", coverData)

            val lyricArray = JSONArray()

            lyrics
                .filter {
                    it.timeMs >= excerptStartMs &&
                        it.timeMs <= excerptEndMs
                }
                .forEach { line ->

                    lyricArray.put(
                        JSONObject().apply {
                            put(
                                "time",
                                (line.timeMs - excerptStartMs) / 1000.0
                            )
                            put("text", line.text)
                        }
                    )
                }

            data.put("lyrics", lyricArray)

            web.evaluateJavascript(
                "window.kmSetData(JSON.parse(" +
                    JSONObject.quote(data.toString()) +
                    "));",
                null
            )
        }
    }

    LaunchedEffect(
        webReady,
        previewWebView,
        currentPositionMs,
        excerptStartMs,
        isPlaying
    ) {

        val web = previewWebView

        if (webReady && web != null && exportJob == null) {

            val relative =
                (currentPositionMs - excerptStartMs)
                    .coerceAtLeast(0L) / 1000.0

            web.evaluateJavascript(
                "window.kmSetPlayback(" +
                    relative + "," +
                    isPlaying.toString() +
                    ");",
                null
            )
        }
    }

    @Composable
    fun PreviewPanel(modifier: Modifier = Modifier) {

        Column(modifier = modifier) {

            SectionTitle("PRÉ-VISUALIZAÇÃO")
            Spacer(Modifier.height(9.dp))

            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(9f / 16f)
                    .clip(RoundedCornerShape(18.dp)),

                factory = { viewContext ->

                    val mainHandler = Handler(Looper.getMainLooper())

                    WebView(viewContext).apply {

                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = true
                        settings.allowContentAccess = true
                        settings.loadsImagesAutomatically = true
                        settings.javaScriptCanOpenWindowsAutomatically = false
                        settings.mediaPlaybackRequiresUserGesture = false

                        setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null)
                        setBackgroundColor(android.graphics.Color.BLACK)

                        isVerticalScrollBarEnabled = false
                        isHorizontalScrollBarEnabled = false

                        webChromeClient = object : WebChromeClient() {
                            override fun onConsoleMessage(
                                consoleMessage: ConsoleMessage
                            ): Boolean {
                                Log.d(
                                    "KMShortsWeb",
                                    "${consoleMessage.message()} " +
                                        "(${consoleMessage.sourceId()}:${consoleMessage.lineNumber()})"
                                )
                                return true
                            }
                        }

                        webViewClient = object : WebViewClient() {

                            override fun onPageFinished(
                                view: WebView?,
                                url: String?
                            ) {
                                super.onPageFinished(view, url)

                                webReady = false

                                val target = view ?: this@apply
                                var attempts = 0

                                fun checkPageReady() {
                                    if (target !== previewWebView && previewWebView != null) {
                                        return
                                    }

                                    attempts++

                                    val checkScript = """
                                        (function() {
                                            var stage = document.querySelector('.stage') ||
                                                        document.querySelector('#stage');
                                            var ready = typeof window.kmSetData === 'function' &&
                                                        typeof window.kmSetPlayback === 'function' &&
                                                        typeof window.kmRenderFrame === 'function' &&
                                                        !!stage &&
                                                        stage.getBoundingClientRect().width > 0 &&
                                                        stage.getBoundingClientRect().height > 0;
                                            return ready ? 'KM_READY' :
                                                'WAIT|' + typeof window.kmSetData + '|' +
                                                typeof window.kmSetPlayback + '|' +
                                                (stage ? 'STAGE_FOUND' : 'STAGE_MISSING');
                                        })();
                                    """.trimIndent()

                                    target.evaluateJavascript(checkScript) { result ->
                                        val ready = result?.contains("KM_READY") == true

                                        if (ready) {
                                            webReady = true
                                            Log.d("KMShortsWeb", "Template HTML pronto.")
                                        } else if (attempts < 100) {
                                            mainHandler.postDelayed(
                                                { checkPageReady() },
                                                200L
                                            )
                                        } else {
                                            webReady = false
                                            Log.e(
                                                "KMShortsWeb",
                                                "Template não ficou pronto após 20 segundos. " +
                                                    "Resultado JS: $result"
                                            )
                                        }
                                    }
                                }

                                checkPageReady()
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?
                            ) {
                                super.onReceivedError(view, request, error)

                                if (request?.isForMainFrame == true) {
                                    webReady = false
                                    Log.e(
                                        "KMShortsWeb",
                                        "Erro ao carregar HTML: ${error?.description}"
                                    )
                                }
                            }
                        }

                        previewWebView = this
                        webReady = false

                        try {
                            val html = viewContext.assets
                                .open("shorts_preview.html")
                                .bufferedReader(Charsets.UTF_8)
                                .use { it.readText() }

                            loadDataWithBaseURL(
                                "file:///android_asset/",
                                html,
                                "text/html",
                                "UTF-8",
                                null
                            )
                        } catch (e: Exception) {
                            Log.e(
                                "KMShortsWeb",
                                "Não foi possível abrir shorts_preview.html",
                                e
                            )

                            val errorHtml = """
                                <!DOCTYPE html>
                                <html lang="pt">
                                <head>
                                    <meta charset="UTF-8">
                                    <meta name="viewport"
                                        content="width=device-width, initial-scale=1">
                                    <style>
                                        html, body {
                                            margin: 0;
                                            width: 100%;
                                            height: 100%;
                                            background: #07060b;
                                            color: #ffffff;
                                            font-family: sans-serif;
                                        }
                                        body {
                                            display: flex;
                                            align-items: center;
                                            justify-content: center;
                                            text-align: center;
                                            padding: 24px;
                                            box-sizing: border-box;
                                        }
                                        p { color: #c9a3ff; }
                                    </style>
                                </head>
                                <body>
                                    <div>
                                        <h3>KM Shorts</h3>
                                        <p>Não foi possível carregar o template HTML.</p>
                                        <p>Confirma se shorts_preview.html está incluído nos assets.</p>
                                    </div>
                                </body>
                                </html>
                            """.trimIndent()

                            loadDataWithBaseURL(
                                "file:///android_asset/",
                                errorHtml,
                                "text/html",
                                "UTF-8",
                                null
                            )
                        }
                    }
                },

                update = {
                    previewWebView = it
                }
            )
        }
    }

    @Composable
    fun ControlsPanel(modifier: Modifier = Modifier) {

        Column(modifier = modifier) {

            SectionTitle("FICHEIROS")
            Spacer(Modifier.height(9.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {

                ImportButton(
                    Modifier.weight(1f),
                    Icons.Default.MusicNote,
                    "MÚSICA"
                ) {
                    audioPicker.launch(arrayOf("audio/*"))
                }

                ImportButton(
                    Modifier.weight(1f),
                    Icons.Default.Image,
                    "CAPA MANUAL"
                ) {
                    coverPicker.launch(arrayOf("image/*"))
                }
            }

            Spacer(Modifier.height(18.dp))
            SectionTitle("PESQUISA AUTOMÁTICA GRATUITA")
            Spacer(Modifier.height(6.dp))

            Text(
                "Pesquisa de letras no LRCLIB e de capas no catálogo Apple. Sem chave API ou subscrição.",
                color = Muted,
                fontSize = 11.sp
            )

            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = songTitle,
                onValueChange = { songTitle = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Nome da música") },
                singleLine = true,
                colors = fieldColors()
            )

            Spacer(Modifier.height(8.dp))

            OutlinedTextField(
                value = artist,
                onValueChange = { artist = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Nome do artista") },
                singleLine = true,
                colors = fieldColors()
            )

            if (album.isNotBlank()) {
                Spacer(Modifier.height(5.dp))
                Text(
                    "Álbum: $album",
                    color = Muted,
                    fontSize = 10.sp
                )
            }

            Spacer(Modifier.height(9.dp))

            Button(
                onClick = { searchTrackData() },
                enabled = !busy &&
                    exportJob == null &&
                    songTitle.isNotBlank() &&
                    artist.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Purple
                )
            ) {

                if (busy) {

                    CircularProgressIndicator(
                        modifier = Modifier.size(17.dp),
                        strokeWidth = 2.dp
                    )

                } else {
                    Icon(Icons.Default.Search, null)
                }

                Spacer(Modifier.width(7.dp))

                Text(
                    if (busy) "A PESQUISAR…"
                    else "PROCURAR LETRAS E CAPA"
                )
            }

                        Spacer(Modifier.height(18.dp))
            SectionTitle("SELEÇÃO EXATA DO EXCERTO")
            Spacer(Modifier.height(8.dp))

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(
                    containerColor = Panel
                )
            ) {

                Column(Modifier.padding(15.dp)) {

                    Text(
                        "Duração total: " + formatTime(durationMs),
                        color = Muted,
                        fontSize = 12.sp
                    )

                    Spacer(Modifier.height(12.dp))

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {

                        OutlinedTextField(
                            value = startText,
                            onValueChange = { value ->

                                startText = value
                                val parsed = parseTime(value)

                                if (
                                    parsed != null &&
                                    parsed >= 0L &&
                                    parsed < excerptEndMs &&
                                    (durationMs == 0L || parsed < durationMs)
                                ) {
                                    excerptStartMs = parsed
                                }
                            },
                            modifier = Modifier.weight(1f),
                            label = { Text("Início") },
                            singleLine = true,
                            colors = fieldColors()
                        )

                        OutlinedTextField(
                            value = endText,
                            onValueChange = { value ->

                                endText = value
                                val parsed = parseTime(value)

                                if (
                                    parsed != null &&
                                    parsed > excerptStartMs &&
                                    (durationMs == 0L || parsed <= durationMs)
                                ) {
                                    excerptEndMs = parsed
                                }
                            },
                            modifier = Modifier.weight(1f),
                            label = { Text("Fim") },
                            singleLine = true,
                            colors = fieldColors()
                        )
                    }

                    Spacer(Modifier.height(7.dp))

                    Text(
                        "Formato: minutos:segundos.milissegundos",
                        color = Muted,
                        fontSize = 10.sp
                    )

                    if (durationMs > 0L) {

                        Spacer(Modifier.height(14.dp))

                        Text(
                            "SELECIONA O EXCERTO NA BARRA",
                            color = LightPurple,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )

                        Spacer(Modifier.height(5.dp))

                        val safeEnd = excerptEndMs
                            .coerceIn(1L, durationMs)

                        val safeStart = excerptStartMs
                            .coerceIn(0L, safeEnd - 1L)

                        RangeSlider(
                            value = safeStart.toFloat()..safeEnd.toFloat(),

                            onValueChange = { range ->

                                var newStart = range.start
                                    .toLong()
                                    .coerceIn(0L, durationMs - 1L)

                                var newEnd = range.endInclusive
                                    .toLong()
                                    .coerceIn(1L, durationMs)

                                if (newEnd <= newStart) {
                                    if (newStart < durationMs) {
                                        newEnd = newStart + 1L
                                    } else {
                                        newStart = newEnd - 1L
                                    }
                                }

                                excerptStartMs = newStart
                                excerptEndMs = newEnd

                                startText = formatTime(newStart)
                                endText = formatTime(newEnd)

                                if (
                                    player.currentPosition < newStart ||
                                    player.currentPosition >= newEnd
                                ) {
                                    player.seekTo(newStart)
                                }
                            },

                            valueRange = 0f..durationMs.toFloat(),

                            colors = SliderDefaults.colors(
                                thumbColor = LightPurple,
                                activeTrackColor = Purple,
                                inactiveTrackColor = Color(0xFF393342)
                            )
                        )

                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(
                                    "INÍCIO",
                                    color = Muted,
                                    fontSize = 9.sp
                                )
                                Text(
                                    formatTime(excerptStartMs),
                                    color = LightPurple,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            Column(
                                horizontalAlignment = Alignment.End
                            ) {
                                Text(
                                    "FIM",
                                    color = Muted,
                                    fontSize = 9.sp
                                )
                                Text(
                                    formatTime(excerptEndMs),
                                    color = LightPurple,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        Spacer(Modifier.height(14.dp))

                        Divider(color = Color(0xFF393342))

                        Spacer(Modifier.height(10.dp))

                        Text(
                            "POSIÇÃO DE REPRODUÇÃO",
                            color = Muted,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )

                        Slider(
                            value = currentPositionMs
                                .coerceIn(0L, durationMs)
                                .toFloat(),

                            onValueChange = {
                                player.seekTo(it.toLong())
                            },

                            valueRange = 0f..durationMs.toFloat(),

                            colors = SliderDefaults.colors(
                                thumbColor = LightPurple,
                                activeTrackColor = Purple,
                                inactiveTrackColor = Color(0xFF393342)
                            )
                        )

                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {

                            Text(
                                formatTime(currentPositionMs),
                                color = Color.White,
                                fontSize = 12.sp
                            )

                            Text(
                                formatTime(durationMs),
                                color = Muted,
                                fontSize = 12.sp
                            )
                        }

                        Spacer(Modifier.height(10.dp))

                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {

                            IconButton(
                                onClick = {
                                    player.seekTo(excerptStartMs)
                                }
                            ) {
                                Icon(
                                    Icons.Default.SkipPrevious,
                                    "Ir para o início",
                                    tint = Color.White
                                )
                            }

                            IconButton(
                                onClick = {

                                    if (player.isPlaying) {
                                        player.pause()
                                    } else {

                                        if (
                                            player.currentPosition < excerptStartMs ||
                                            player.currentPosition >= excerptEndMs
                                        ) {
                                            player.seekTo(excerptStartMs)
                                        }

                                        player.play()
                                    }
                                }
                            ) {
                                Icon(
                                    if (isPlaying) {
                                        Icons.Default.Pause
                                    } else {
                                        Icons.Default.PlayArrow
                                    },
                                    "Reproduzir ou pausar",
                                    tint = LightPurple,
                                    modifier = Modifier.size(34.dp)
                                )
                            }

                            IconButton(
                                onClick = {
                                    player.pause()
                                    player.seekTo(excerptStartMs)
                                }
                            ) {
                                Icon(
                                    Icons.Default.Stop,
                                    "Parar",
                                    tint = Color.White
                                )
                            }
                        }

                    } else {

                        Spacer(Modifier.height(12.dp))

                        Text(
                            "Importa uma música para obter a duração.",
                            color = Muted,
                            fontSize = 12.sp
                        )
                    }

                    Spacer(Modifier.height(8.dp))

                    Text(
                        "Duração do excerto: " +
                            formatTime(
                                (excerptEndMs - excerptStartMs)
                                    .coerceAtLeast(0L)
                            ),
                        color = LightPurple,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(Modifier.height(18.dp))
            SectionTitle("EXPORTAÇÃO")
            Spacer(Modifier.height(8.dp))

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(
                    containerColor = Panel
                )
            ) {

                Column(Modifier.padding(15.dp)) {

                    Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {

                        Icon(
                            Icons.Default.Movie,
                            null,
                            tint = LightPurple
                        )

                        Spacer(Modifier.width(8.dp))

                        Text(
                            "MP4 · 1080 × 1920 · 30 FPS",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    if (exportJob != null) {

                        LinearProgressIndicator(
                            progress = { exportProgress },
                            modifier = Modifier.fillMaxWidth(),
                            color = Purple,
                            trackColor = Color(0xFF393342)
                        )

                        Spacer(Modifier.height(7.dp))

                        Text(
                            "${(exportProgress * 100).toInt()}% concluído",
                            color = LightPurple,
                            fontSize = 12.sp
                        )

                        Spacer(Modifier.height(10.dp))

                        OutlinedButton(
                            onClick = {
                                exportJob?.cancel()
                                exportJob = null
                                statusMessage = "Exportação cancelada."
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Cancel, null)
                            Spacer(Modifier.width(7.dp))
                            Text("CANCELAR EXPORTAÇÃO")
                        }

                    } else {

                        Text(
                            "O vídeo será criado apenas com o excerto selecionado e guardado na pasta Movies/KM Shorts.",
                            color = Muted,
                            fontSize = 11.sp
                        )

                        Spacer(Modifier.height(12.dp))

                        Button(
                            onClick = {

                                val web = previewWebView
                                val audio = audioUri

                                if (
                                    audio == null ||
                                    web == null ||
                                    !webReady
                                ) {
                                    statusMessage =
                                        "Importa uma música e aguarda pela pré-visualização."

                                } else if (
                                    excerptEndMs <= excerptStartMs
                                ) {
                                    statusMessage =
                                        "Define um início e um fim válidos para o excerto."

                                } else if (lyrics.isEmpty()) {
                                    statusMessage =
                                        "Procura primeiro as letras para criar o vídeo."

                                } else {

                                    player.pause()
                                    player.seekTo(excerptStartMs)
                                    exportProgress = 0f

                                    exportJob = scope.launch {

                                        try {

                                            VideoExporter.export(
                                                context = context,
                                                webView = web,
                                                audioUri = audio,
                                                startMs = excerptStartMs,
                                                endMs = excerptEndMs,
                                                title = songTitle,
                                                artist = artist,

                                                onProgress = { value ->
                                                    scope.launch(Dispatchers.Main) {
                                                        exportProgress =
                                                            value.coerceIn(0f, 1f)

                                                        statusMessage =
                                                            if (value < 0.75f) {
                                                                "A gerar os fotogramas do vídeo…"
                                                            } else {
                                                                "A juntar a música e a finalizar o MP4…"
                                                            }
                                                    }
                                                }
                                            )

                                            statusMessage =
                                                "Vídeo guardado em Movies/KM Shorts."

                                        } catch (
                                            e: kotlinx.coroutines.CancellationException
                                        ) {

                                            statusMessage =
                                                "Exportação cancelada."

                                            throw e

                                        } catch (e: Exception) {

                                            statusMessage =
                                                "Falha na exportação: " +
                                                    (e.message
                                                        ?: "erro desconhecido.")

                                        } finally {
                                            exportJob = null
                                        }
                                    }
                                }
                            },

                            enabled = audioUri != null &&
                                webReady &&
                                excerptEndMs > excerptStartMs &&
                                lyrics.isNotEmpty(),

                            modifier = Modifier.fillMaxWidth(),

                            colors = ButtonDefaults.buttonColors(
                                containerColor = Purple
                            )
                        ) {

                            Icon(Icons.Default.FileDownload, null)
                            Spacer(Modifier.width(8.dp))
                            Text("CRIAR VÍDEO MP4")
                        }
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            SectionTitle("ESTADO")
            Spacer(Modifier.height(7.dp))

            StatusRow(
                "Música",
                if (audioUri != null) "Importada" else "Por importar",
                audioUri != null
            )

            StatusRow(
                "Capa",
                if (coverData.isNotBlank()) "Carregada"
                else "Por encontrar",
                coverData.isNotBlank()
            )

            StatusRow(
                "Letras",
                if (lyrics.isNotEmpty()) {
                    lyrics.size.toString() + " linhas" +
                        if (lyricsSynced) " · sincronizadas"
                        else " · sem sincronização"
                } else {
                    "Por obter"
                },
                lyrics.isNotEmpty()
            )

            Spacer(Modifier.height(8.dp))

            Text(
                statusMessage,
                color = if (lyrics.isNotEmpty() && lyricsSynced) {
                    SuccessGreen
                } else {
                    LightPurple
                },
                fontSize = 11.sp,
                maxLines = 5,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(Modifier.height(24.dp))
        }
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Purple,
            secondary = LightPurple,
            background = Background,
            surface = Panel
        )
    ) {

        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Background
        ) {

            Column(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp)
            ) {

                Spacer(Modifier.height(20.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {

                    Column {

                        Text(
                            "KM SHORTS",
                            color = Color.White,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 2.sp
                        )

                        Text(
                            "MUSIC VIDEO CREATOR",
                            color = Muted,
                            fontSize = 9.sp,
                            letterSpacing = 2.sp
                        )
                    }

                    Spacer(Modifier.weight(1f))

                    Icon(
                        Icons.Default.GraphicEq,
                        null,
                        tint = LightPurple,
                        modifier = Modifier.size(30.dp)
                    )
                }

                Spacer(Modifier.height(20.dp))

                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {

                    if (maxWidth >= 760.dp) {

                        Row(
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.spacedBy(20.dp),
                            verticalAlignment = Alignment.Top
                        ) {

                            Column(
                                modifier = Modifier
                                    .weight(0.42f)
                                    .verticalScroll(rememberScrollState())
                            ) {
                                PreviewPanel()
                                Spacer(Modifier.height(24.dp))
                            }

                            Column(
                                modifier = Modifier
                                    .weight(0.58f)
                                    .fillMaxHeight()
                                    .verticalScroll(rememberScrollState())
                            ) {
                                ControlsPanel()
                            }
                        }

                    } else {

                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                        ) {
                            PreviewPanel()
                            Spacer(Modifier.height(18.dp))
                            ControlsPanel()
                        }
                    }
                }
            }
        }
    }
}

private suspend fun searchLyrics(
    title: String,
    artist: String
): LyricsData? = withContext(Dispatchers.IO) {

    val query = URLEncoder.encode(
        title + " " + artist,
        "UTF-8"
    )

    val connection = (
        URL("https://lrclib.net/api/search?q=" + query)
            .openConnection() as HttpURLConnection
    ).apply {
        connectTimeout = 12000
        readTimeout = 20000

        setRequestProperty(
            "User-Agent",
            "KMShorts/1.2 (https://github.com/kabanamaster2026-commits/Aplica-o-Android-para-criar-YouTube-Shorts-musicais)"
        )

        setRequestProperty("Accept", "application/json")
    }

    try {

        val array = JSONArray(readResponse(connection))

        val matches = (0 until array.length())
            .mapNotNull { array.optJSONObject(it) }
            .sortedByDescending {

                textSimilarity(
                    it.optString("trackName"),
                    title
                ) * 2.0 +
                    textSimilarity(
                        it.optString("artistName"),
                        artist
                    ) +
                    if (
                        it.optString("syncedLyrics").isNotBlank()
                    ) 0.25 else 0.0
            }

        for (item in matches.take(8)) {

            val synced = item.optString("syncedLyrics")
                .takeIf {
                    it.isNotBlank() && it != "null"
                }

            val plain = item.optString("plainLyrics")
                .takeIf {
                    it.isNotBlank() && it != "null"
                }

            val parsed = if (synced != null) {

                parseLrc(synced)

            } else {

                plain.orEmpty()
                    .lineSequence()
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .mapIndexed { index, line ->
                        LyricLine(index * 3500L, line)
                    }
                    .toList()
            }

            if (parsed.isNotEmpty()) {
                return@withContext LyricsData(
                    parsed,
                    synced != null
                )
            }
        }

        null

    } finally {
        connection.disconnect()
    }
}

private suspend fun searchSingleCover(
    title: String,
    artist: String
): String? = withContext(Dispatchers.IO) {

    val term = URLEncoder.encode(
        artist + " " + title,
        "UTF-8"
    )

    val connection = (
        URL(
            "https://itunes.apple.com/search?term=" +
                term +
                "&entity=song&limit=15&country=PT"
        ).openConnection() as HttpURLConnection
    ).apply {
        connectTimeout = 12000
        readTimeout = 20000
        setRequestProperty("User-Agent", "KMShorts/1.2")
    }

    val artworkUrl = try {

        val json = JSONObject(readResponse(connection))

        val results = json.optJSONArray("results")
            ?: return@withContext null

        val best = (0 until results.length())
            .mapNotNull { results.optJSONObject(it) }
            .maxByOrNull {

                textSimilarity(
                    it.optString("trackName"),
                    title
                ) * 2.0 +
                    textSimilarity(
                        it.optString("artistName"),
                        artist
                    )
            } ?: return@withContext null

        val confidence =
            textSimilarity(best.optString("trackName"), title) +
                textSimilarity(best.optString("artistName"), artist)

        if (confidence < 1.0) {
            return@withContext null
        }

        best.optString("artworkUrl100")
            .takeIf { it.isNotBlank() }
            ?.replace(
                Regex("\\d+x\\d+bb"),
                "1200x1200bb"
            )

    } finally {
        connection.disconnect()
    } ?: return@withContext null

    val imageConnection = (
        URL(artworkUrl).openConnection() as HttpURLConnection
    ).apply {
        connectTimeout = 12000
        readTimeout = 20000
        instanceFollowRedirects = true
    }

    try {

        val bytes = imageConnection.inputStream.use { input ->

            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0

            while (true) {

                val count = input.read(buffer)

                if (count < 0) break

                total += count

                if (total > 12 * 1024 * 1024) {
                    throw IllegalStateException(
                        "Imagem demasiado grande."
                    )
                }

                output.write(buffer, 0, count)
            }

            output.toByteArray()
        }

        val mime = imageConnection.contentType
            ?.substringBefore(";")
            ?.takeIf { it.startsWith("image/") }
            ?: "image/jpeg"

        "data:" + mime + ";base64," +
            android.util.Base64.encodeToString(
                bytes,
                android.util.Base64.NO_WRAP
            )

    } finally {
        imageConnection.disconnect()
    }
}

private fun readResponse(
    connection: HttpURLConnection
): String {

    val code = connection.responseCode

    val stream = if (code in 200..299) {
        connection.inputStream
    } else {
        connection.errorStream
    }

    val body = stream
        ?.bufferedReader(Charsets.UTF_8)
        ?.use { it.readText() }
        .orEmpty()

    if (code !in 200..299) {
        throw IllegalStateException(
            "HTTP $code: ${body.take(160)}"
        )
    }

    return body
}

private fun textSimilarity(
    a: String,
    b: String
): Double {

    if (a.isBlank() || b.isBlank()) return 0.0

    val left = normalizeText(a)
    val right = normalizeText(b)

    if (left == right) return 1.0

    if (left.contains(right) || right.contains(left)) {
        return 0.8
    }

    val aWords = left.split(" ")
        .filter { it.isNotBlank() }
        .toSet()

    val bWords = right.split(" ")
        .filter { it.isNotBlank() }
        .toSet()

    if (aWords.isEmpty() || bWords.isEmpty()) {
        return 0.0
    }

    return aWords.intersect(bWords).size.toDouble() /
        aWords.union(bWords).size
}

private fun normalizeText(value: String): String =
    Normalizer.normalize(
        value.lowercase(Locale.ROOT),
        Normalizer.Form.NFD
    )
        .replace(Regex("\\p{Mn}+"), "")
        .replace(Regex("[^a-z0-9 ]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

private fun readMetadata(
    context: Context,
    uri: Uri
): TrackMetadata {

    val retriever = MediaMetadataRetriever()

    return try {

        retriever.setDataSource(context, uri)

        TrackMetadata(
            retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_TITLE
            ).orEmpty(),

            retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_ARTIST
            ).orEmpty(),

            retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_ALBUM
            ).orEmpty()
        )

    } catch (_: Exception) {

        TrackMetadata("", "", "")

    } finally {

        try {
            retriever.release()
        } catch (_: Exception) {
        }
    }
}

@Composable
private fun SectionTitle(value: String) {

    Text(
        value,
        color = Muted,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.5.sp
    )
}

@Composable
private fun ImportButton(
    modifier: Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {

    OutlinedButton(
        onClick = onClick,
        modifier = modifier.height(62.dp),
        shape = RoundedCornerShape(13.dp),
        contentPadding = PaddingValues(4.dp),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = LightPurple
        )
    ) {

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {

            Icon(
                icon,
                null,
                modifier = Modifier.size(19.dp)
            )

            Spacer(Modifier.height(3.dp))

            Text(
                label,
                fontSize = 8.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun StatusRow(
    label: String,
    value: String,
    ready: Boolean
) {

    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {

        Text(
            label,
            color = Color.White,
            fontSize = 12.sp
        )

        Spacer(Modifier.weight(1f))

        Text(
            value,
            color = if (ready) LightPurple else Muted,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Purple,
    unfocusedBorderColor = Color(0xFF393342),
    focusedLabelColor = LightPurple,
    unfocusedLabelColor = Muted,
    focusedTextColor = Color.White,
    unfocusedTextColor = Color.White,
    cursorColor = LightPurple
)

private fun parseLrc(
    content: String
): List<LyricLine> {

    val pattern = Regex(
        """\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?]"""
    )

    val result = mutableListOf<LyricLine>()

    content.lineSequence().forEach { line ->

        val matches = pattern.findAll(line).toList()

        if (matches.isNotEmpty()) {

            val text = line.replace(pattern, "").trim()

            if (text.isNotBlank()) {

                matches.forEach { match ->

                    val minutes =
                        match.groupValues[1].toLong()

                    val seconds =
                        match.groupValues[2].toLong()

                    val fraction = match.groupValues[3]
                        .padEnd(3, '0')
                        .take(3)
                        .ifBlank { "0" }
                        .toLong()

                    result.add(
                        LyricLine(
                            minutes * 60000L +
                                seconds * 1000L +
                                fraction,
                            text
                        )
                    )
                }
            }
        }
    }

    return result.sortedBy { it.timeMs }
}

private fun parseTime(value: String): Long? {

    val match = Regex(
        """^(?:(\d+):)?(\d{1,2}):(\d{2})(?:[.,](\d{1,3}))?$"""
    ).matchEntire(value.trim()) ?: return null

    val hours = match.groupValues[1]
        .takeIf { it.isNotBlank() }
        ?.toLongOrNull() ?: 0L

    val minutes =
        match.groupValues[2].toLongOrNull() ?: return null

    val seconds =
        match.groupValues[3].toLongOrNull() ?: return null

    val millis = match.groupValues[4]
        .padEnd(3, '0')
        .take(3)
        .ifBlank { "0" }
        .toLongOrNull() ?: 0L

    if (seconds > 59 || (hours > 0 && minutes > 59)) {
        return null
    }

    return hours * 3600000L +
        minutes * 60000L +
        seconds * 1000L +
        millis
}

private fun formatTime(ms: Long): String {

    val value = ms.coerceAtLeast(0L)

    return String.format(
        Locale.US,
        "%02d:%02d.%03d",
        value / 60000L,
        (value % 60000L) / 1000L,
        value % 1000L
    )
}

private fun displayName(
    context: Context,
    uri: Uri
): String {

    var name = "Música"

    context.contentResolver.query(
        uri,
        arrayOf(OpenableColumns.DISPLAY_NAME),
        null,
        null,
        null
    )?.use { cursor ->

        if (cursor.moveToFirst()) {

            val index = cursor.getColumnIndex(
                OpenableColumns.DISPLAY_NAME
            )

            if (index >= 0) {
                name = cursor.getString(index) ?: name
            }
        }
    }

    return name
}
