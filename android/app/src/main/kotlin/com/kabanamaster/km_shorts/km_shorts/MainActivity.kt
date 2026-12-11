
package com.kabanamaster.km_shorts.km_shorts

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.util.Base64
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.max

private val Accent = Color(0xFFCE91FF)
private val Panel = Color(0xFF17151E)
private val Muted = Color(0xFFAAA5B4)

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = android.graphics.Color.BLACK
        window.navigationBarColor = android.graphics.Color.BLACK

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Accent,
                    background = Color(0xFF09090D),
                    surface = Panel
                )
            ) {
                KMEditor()
            }
        }
    }
}

@Composable
private fun KMEditor() {

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val player = remember {
        ExoPlayer.Builder(context).build()
    }

    var audioUri by remember { mutableStateOf<Uri?>(null) }
    var coverBitmap by remember { mutableStateOf<Bitmap?>(null) }

    var title by remember { mutableStateOf("") }
    var artist by remember { mutableStateOf("") }
    var album by remember { mutableStateOf("") }

    var audioName by remember {
        mutableStateOf("Nenhuma música selecionada")
    }

    var lyricsText by remember { mutableStateOf("") }
    var syncLineText by remember { mutableStateOf("") }

    var lyricsStatus by remember {
        mutableStateOf("Importa uma música para procurar a letra no LRCLIB.")
    }

    var totalMs by remember { mutableLongStateOf(1L) }
    var startMs by remember { mutableLongStateOf(0L) }
    var endMs by remember { mutableLongStateOf(1L) }
    var positionMs by remember { mutableLongStateOf(0L) }

    var isPlaying by remember { mutableStateOf(false) }
    var isSearching by remember { mutableStateOf(false) }
    var isExporting by remember { mutableStateOf(false) }
    var showSafeZones by remember { mutableStateOf(false) }

    var exportMessage by remember { mutableStateOf("") }

    val duration = max(1000L, totalMs)

    val parsedLyrics = remember(
        lyricsText,
        startMs,
        endMs
    ) {
        LyricsParser.parse(lyricsText, startMs, endMs)
    }

    val relativePosition = (
        positionMs - startMs
    ).coerceIn(
        0L,
        max(1L, endMs - startMs)
    )

    // IMPORTAR MÚSICA

    val audioPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->

        if (uri != null) {

            scope.launch {

                try {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: Exception) {
                }

                player.pause()

                audioUri = uri

                val info = withContext(Dispatchers.IO) {
                    readAudioInfo(context, uri)
                }

                title = info.title
                artist = info.artist
                album = info.album
                audioName = info.name

                totalMs = info.durationMs.coerceAtLeast(1000L)

                startMs = 0L
                endMs = totalMs
                positionMs = 0L

                coverBitmap = info.cover

                lyricsText = ""

                player.setMediaItem(
                    MediaItem.fromUri(uri)
                )

                player.prepare()
                player.seekTo(0L)

                lyricsStatus = if (artist.isNotBlank()) {
                    "A procurar letra sincronizada..."
                } else {
                    "Confirma o artista para procurar a letra."
                }

                if (title.isNotBlank() && artist.isNotBlank()) {

                    isSearching = true

                    try {
                        searchLyrics(
                            title,
                            artist,
                            album,
                            totalMs
                        ) { text, status ->

                            lyricsText = text
                            lyricsStatus = status
                        }
                    } finally {
                        isSearching = false
                    }
                }
            }
        }
    }

    // IMPORTAR CAPA

    val coverPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->

        if (uri != null) {

            scope.launch {

                coverBitmap = withContext(Dispatchers.IO) {

                    context.contentResolver
                        .openInputStream(uri)
                        ?.use { input ->

                            val original = BitmapFactory.decodeStream(input)

                            original?.let {
                                scaleBitmap(it, 1400)
                            }
                        }
                }
            }
        }
    }

    // IMPORTAR LETRAS LRC / TXT

    val lyricsPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->

        if (uri != null) {

            scope.launch {

                try {

                    val content = withContext(Dispatchers.IO) {

                        context.contentResolver
                            .openInputStream(uri)
                            ?.bufferedReader()
                            ?.use { it.readText() }
                            .orEmpty()
                    }

                    lyricsText = content

                    lyricsStatus = if (
                        LyricsParser.containsTimestamps(content)
                    ) {
                        "Letra LRC importada com tempos."
                    } else {
                        "Letra TXT importada. Os tempos serão distribuídos pelo excerto."
                    }

                } catch (_: Exception) {

                    lyricsStatus = "Não foi possível ler o ficheiro de letras."
                }
            }
        }
    }

    // CONTROLAR REPRODUÇÃO

    DisposableEffect(player) {

        val listener = object : Player.Listener {

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
        }

        player.addListener(listener)

        onDispose {

            player.removeListener(listener)
            player.release()
        }
    }

    // ATUALIZAR POSIÇÃO DA MÚSICA

    LaunchedEffect(player, audioUri, startMs, endMs) {

        while (true) {

            if (audioUri != null) {

                positionMs = player.currentPosition.coerceAtLeast(0L)

                if (player.isPlaying && positionMs >= endMs) {

                    player.pause()
                    player.seekTo(startMs)

                    positionMs = startMs
                }
            }

            delay(100L)
        }
    }

    val canExport =
        audioUri != null &&
        coverBitmap != null &&
        title.isNotBlank() &&
        artist.isNotBlank() &&
        parsedLyrics.isNotEmpty() &&
        endMs > startMs &&
        !isExporting

    // INTERFACE DO EDITOR - DISPOSIÇÃO VERTICAL

    Surface(
        Modifier.fillMaxSize(),
        color = Color(0xFF09090D)
    ) {

        Column(
            Modifier
                .fillMaxSize()
                .padding(12.dp),

            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {

            // PRÉ-VISUALIZAÇÃO HTML

            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(0.88f),

                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {

                Row(
                    Modifier.fillMaxWidth(),

                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {

                    Text(
                        "KM SHORTS",
                        color = Color.White,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 2.sp
                    )

                    Text(
                        "PREVIEW 9:16",
                        color = Muted,
                        fontSize = 10.sp,
                        letterSpacing = 1.sp
                    )
                }

                Spacer(Modifier.height(8.dp))

                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth(),

                    contentAlignment = Alignment.Center
                ) {

                    AndroidView(
                        modifier = Modifier
                            .fillMaxHeight()
                            .aspectRatio(9f / 16f),

                        factory = { ctx ->
                            KMHtmlPreviewView(ctx)
                        },

                        update = { view ->

                            view.updateContent(
                                title = title,
                                artist = artist,
                                cover = coverBitmap,
                                lyrics = parsedLyrics,
                                durationMs = max(
                                    1000L,
                                    endMs - startMs
                                ),
                                showSafeZones = showSafeZones
                            )

                            view.updatePlayback(
                                positionMs = relativePosition,
                                playing = isPlaying
                            )
                        }
                    )
                }

                Text(
                    "Pré-visualização com o HTML original.",
                    color = Muted,
                    fontSize = 10.sp
                )
            }

            // PAINEL DE EDIÇÃO

            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1.12f)
                    .verticalScroll(rememberScrollState()),

                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {

                    Column(Modifier.weight(1f)) {

                        Text(
                            "EDITOR DE VÍDEO MUSICAL",
                            color = Accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.4.sp
                        )

                        Text(
                            "Prepara o excerto, sincroniza a letra e gera o Short.",
                            color = Muted,
                            fontSize = 11.sp
                        )
                    }

                    OutlinedButton(
                        onClick = {

                            player.pause()

                            audioUri = null
                            coverBitmap = null

                            title = ""
                            artist = ""
                            album = ""

                            audioName = "Nenhuma música selecionada"

                            lyricsText = ""
                            syncLineText = ""

                            totalMs = 1L
                            startMs = 0L
                            endMs = 1L
                            positionMs = 0L

                            lyricsStatus = "Importa uma música para procurar a letra no LRCLIB."

                            exportMessage = ""
                        }
                    ) {
                        Text("Novo", fontSize = 11.sp)
                    }
                }

                // SECÇÃO 1

                SectionCard("1 · MÚSICA E CAPA") {

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {

                        Button(
                            onClick = {
                                audioPicker.launch(arrayOf("audio/*"))
                            },

                            colors = ButtonDefaults.buttonColors(
                                containerColor = Accent
                            )
                        ) {

                            Text(
                                "Escolher música",
                                color = Color(0xFF17111F),
                                fontSize = 12.sp
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                coverPicker.launch("image/*")
                            }
                        ) {

                            Text(
                                if (coverBitmap == null) {
                                    "Escolher capa"
                                } else {
                                    "Alterar capa"
                                },

                                fontSize = 12.sp
                            )
                        }
                    }

                    Text(
                        audioName,
                        color = Muted,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Título da música") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = artist,
                        onValueChange = { artist = it },
                        label = { Text("Artista") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (album.isNotBlank()) {

                        Text(
                            "Álbum: $album",
                            color = Muted,
                            fontSize = 10.sp
                        )
                    }
                }

                // SECÇÃO 2

                SectionCard("2 · LETRAS E SINCRONIZAÇÃO") {

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {

                        Button(
                            onClick = {

                                if (
                                    title.isBlank() ||
                                    artist.isBlank()
                                ) {

                                    lyricsStatus = "Preenche o título e o artista antes da pesquisa."

                                } else {

                                    scope.launch {

                                        isSearching = true

                                        try {

                                            searchLyrics(
                                                title,
                                                artist,
                                                album,
                                                totalMs
                                            ) { text, status ->

                                                lyricsText = text
                                                lyricsStatus = status
                                            }

                                        } finally {

                                            isSearching = false
                                        }
                                    }
                                }
                            },

                            enabled = !isSearching,

                            colors = ButtonDefaults.buttonColors(
                                containerColor = Accent
                            )
                        ) {

                            if (isSearching) {

                                CircularProgressIndicator(
                                    Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = Color.Black
                                )

                            } else {

                                Text(
                                    "Pesquisar LRCLIB",
                                    color = Color(0xFF17111F),
                                    fontSize = 11.sp
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                lyricsPicker.launch(
                                    arrayOf(
                                        "text/plain",
                                        "application/octet-stream",
                                        "*/*"
                                    )
                                )
                            }
                        ) {

                            Text(
                                "Importar LRC / TXT",
                                fontSize = 11.sp
                            )
                        }
                    }

                    Text(
                        lyricsStatus,
                        color = Muted,
                        fontSize = 10.sp
                    )

                    OutlinedTextField(
                        value = lyricsText,

                        onValueChange = {

                            lyricsText = it

                            lyricsStatus = "Letra editável. As linhas sem tempos recebem tempos aproximados."
                        },

                        label = {
                            Text("Letra (podes editar os tempos [mm:ss.xx])")
                        },

                        modifier = Modifier
                            .fillMaxWidth()
                            .height(132.dp),

                        minLines = 4,
                        maxLines = 7
                    )

                    Text(
                        "${parsedLyrics.size} linhas sincronizadas no excerto",

                        color = if (parsedLyrics.isNotEmpty()) {
                            Accent
                        } else {
                            Muted
                        },

                        fontSize = 10.sp
                    )

                    OutlinedTextField(
                        value = syncLineText,
                        onValueChange = { syncLineText = it },
                        label = {
                            Text("Escrever próxima linha para sincronizar")
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedButton(
                        onClick = {

                            if (
                                syncLineText.isNotBlank() &&
                                audioUri != null
                            ) {

                                val relative = (
                                    player.currentPosition - startMs
                                ).coerceIn(
                                    0L,
                                    max(0L, endMs - startMs)
                                )

                                val stamp = "[%02d:%02d.%02d]".format(
                                    relative / 60000L,
                                    (relative / 1000L) % 60L,
                                    (relative % 1000L) / 10L
                                )

                                lyricsText = (
                                    lyricsText.trimEnd() +
                                    "\n" +
                                    stamp +
                                    syncLineText.trim()
                                ).trimStart()

                                syncLineText = ""

                                lyricsStatus = "Tempo marcado na posição atual da música."

                            } else {

                                lyricsStatus = "Escreve a linha e reproduz a música até ao momento certo."
                            }
                        },

                        enabled = audioUri != null
                    ) {

                        Text(
                            "Marcar tempo na posição atual",
                            fontSize = 11.sp
                        )
                    }
                }

                // SECÇÃO 3

                SectionCard("3 · ESCOLHER PARTE DA MÚSICA") {

                    Text(
                        "Início  ${formatTime(startMs)}     Fim  ${formatTime(endMs)}     Duração  ${formatTime(endMs - startMs)}",

                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )

                    RangeSlider(
                        value =
                            startMs.toFloat().coerceIn(
                                0f,
                                duration.toFloat()
                            )..
                            endMs.toFloat().coerceIn(
                                1f,
                                duration.toFloat()
                            ),

                        onValueChange = { range ->

                            val newStart = range.start.toLong().coerceIn(
                                0L,
                                (duration - 1000L).coerceAtLeast(0L)
                            )

                            val newEnd = range.endInclusive.toLong().coerceIn(
                                (newStart + 1000L).coerceAtMost(duration),
                                duration
                            )

                            startMs = newStart
                            endMs = newEnd

                            if (positionMs !in startMs..endMs) {
                                positionMs = startMs
                            }
                        },

                        valueRange = 0f..duration.toFloat(),

                        modifier = Modifier.fillMaxWidth()
                    )

                    Text(
                        "Posição  ${formatTime(relativePosition)} / ${formatTime(endMs - startMs)}",
                        color = Muted,
                        fontSize = 10.sp
                    )

                    Slider(
                        value = relativePosition.toFloat().coerceIn(
                            0f,
                            max(1f, (endMs - startMs).toFloat())
                        ),

                        onValueChange = {

                            player.seekTo(startMs + it.toLong())

                            positionMs = startMs + it.toLong()
                        },

                        valueRange = 0f..max(
                            1f,
                            (endMs - startMs).toFloat()
                        ),

                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {

                        Button(
                            onClick = {

                                if (audioUri == null) {
                                    return@Button
                                }

                                if (player.isPlaying) {

                                    player.pause()

                                } else {

                                    if (
                                        player.currentPosition < startMs ||
                                        player.currentPosition >= endMs
                                    ) {

                                        player.seekTo(startMs)
                                    }

                                    player.play()
                                }
                            },

                            enabled = audioUri != null,

                            colors = ButtonDefaults.buttonColors(
                                containerColor = Accent
                            )
                        ) {

                            Text(
                                if (isPlaying) "Pausar" else "Reproduzir",
                                color = Color(0xFF17111F),
                                fontSize = 11.sp
                            )
                        }

                        OutlinedButton(
                            onClick = {

                                player.pause()
                                player.seekTo(startMs)
                                positionMs = startMs
                            }
                        ) {

                            Text(
                                "Voltar ao início",
                                fontSize = 11.sp
                            )
                        }

                        Spacer(Modifier.weight(1f))

                        Text(
                            "Intro visual: 1 segundo",
                            color = Muted,
                            fontSize = 10.sp
                        )
                    }
                }

                // SECÇÃO 4

                SectionCard("4 · PRÉ-VISUALIZAÇÃO E GERAÇÃO") {

                    Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {

                        Text(
                            "Mostrar zonas seguras",
                            color = Muted,
                            fontSize = 11.sp,
                            modifier = Modifier.weight(1f)
                        )

                        Switch(
                            checked = showSafeZones,
                            onCheckedChange = {
                                showSafeZones = it
                            }
                        )
                    }

                    Text(
                        "As zonas seguras servem apenas de guia e não aparecem no MP4.",
                        color = Muted,
                        fontSize = 10.sp
                    )

                    Button(
                        onClick = {

                            val uri = audioUri ?: return@Button
                            val cover = coverBitmap ?: return@Button

                            scope.launch {

                                isExporting = true

                                exportMessage = "A preparar vídeo 1080 × 1920..."

                                player.pause()

                                try {

                                    val file = ShortVideoExporter.export(
                                        context,
                                        uri,
                                        cover,
                                        title,
                                        artist,
                                        parsedLyrics,
                                        startMs,
                                        endMs
                                    )

                                    val shareUri = FileProvider.getUriForFile(
                                        context,
                                        "${context.packageName}.provider",
                                        file
                                    )

                                    val send = Intent(Intent.ACTION_SEND).apply {

                                        type = "video/mp4"

                                        putExtra(
                                            Intent.EXTRA_STREAM,
                                            shareUri
                                        )

                                        putExtra(
                                            Intent.EXTRA_TITLE,
                                            "KM Shorts"
                                        )

                                        addFlags(
                                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                                        )
                                    }

                                    context.startActivity(
                                        Intent.createChooser(
                                            send,
                                            "Partilhar KM Shorts"
                                        )
                                    )

                                    exportMessage = "MP4 criado com sucesso."

                                } catch (e: Exception) {

                                    exportMessage =
                                        "Erro na geração: ${e.message ?: "não foi possível criar o MP4"}"

                                } finally {

                                    isExporting = false
                                }
                            }
                        },

                        enabled = canExport,

                        modifier = Modifier.fillMaxWidth(),

                        colors = ButtonDefaults.buttonColors(
                            containerColor = Accent
                        )
                    ) {

                        if (isExporting) {

                            CircularProgressIndicator(
                                Modifier.size(18.dp),
                                color = Color.Black,
                                strokeWidth = 2.dp
                            )

                        } else {

                            Text(
                                "GERAR VÍDEO MP4 · 1080 × 1920",
                                color = Color(0xFF17111F),
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                        }
                    }

                    if (!canExport && !isExporting) {

                        Text(
                            "Para gerar: música, capa, título, artista e letra são obrigatórios.",
                            color = Muted,
                            fontSize = 10.sp
                        )
                    }

                    if (exportMessage.isNotBlank()) {

                        Text(
                            exportMessage,

                            color = if (
                                exportMessage.startsWith("Erro")
                            ) {
                                Color(0xFFFF8C8C)
                            } else {
                                Accent
                            },

                            fontSize = 10.sp
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

// CARTÕES DO EDITOR

@Composable
private fun SectionCard(
    title: String,
    content: @Composable () -> Unit
) {

    Column(
        Modifier
            .fillMaxWidth()
            .background(
                Panel,
                RoundedCornerShape(14.dp)
            )
            .padding(12.dp),

        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {

        Text(
            title,
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = .7.sp
        )

        content()
    }
}

// WEBVIEW QUE APRESENTA O HTML ORIGINAL

private class KMHtmlPreviewView(
    context: android.content.Context
) : WebView(context) {

    private var pageReady = false

    private var lastContentKey = ""

    private var pendingContentScript: String? = null

    private var currentPositionMs = 0L

    private var currentlyPlaying = false

    init {

        setBackgroundColor(android.graphics.Color.BLACK)

        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = true
        settings.allowContentAccess = true
        settings.mediaPlaybackRequiresUserGesture = false

        webViewClient = object : WebViewClient() {

            override fun onPageFinished(
                view: WebView?,
                url: String?
            ) {

                super.onPageFinished(view, url)

                pageReady = true

                pendingContentScript?.let { script ->

                    evaluateJavascript(script, null)

                    pendingContentScript = null
                }

                updatePlayback(
                    currentPositionMs,
                    currentlyPlaying
                )
            }
        }

        loadUrl(
            "file:///android_asset/km-shorts.html"
        )
    }

    fun updateContent(
        title: String,
        artist: String,
        cover: Bitmap?,
        lyrics: List<LyricLine>,
        durationMs: Long,
        showSafeZones: Boolean
    ) {

        val coverId = cover?.generationId ?: 0

        val contentKey = listOf(
            title,
            artist,
            lyrics.hashCode(),
            durationMs,
            coverId,
            showSafeZones
        ).joinToString("|")

        if (contentKey == lastContentKey) {
            return
        }

        lastContentKey = contentKey

        val coverData = cover?.let {
            bitmapToDataUrl(it)
        }.orEmpty()

        val lyricsArray = JSONArray()

        lyrics.forEach { line ->

            val item = JSONArray()

            item.put(line.timeMs / 1000.0)
            item.put(line.text)

            lyricsArray.put(item)
        }

        val titleJson = JSONObject.quote(title)
        val artistJson = JSONObject.quote(artist)
        val coverJson = JSONObject.quote(coverData)

        val safeZonesJs = showSafeZones.toString()

        val durationSeconds = max(
            1.0,
            durationMs / 1000.0
        )

        val lastLyricSeconds =
            lyrics.lastOrNull()?.timeMs?.div(1000.0) ?: 0.0

        val outroSeconds = minOf(
            durationSeconds - 0.1,
            maxOf(
                lastLyricSeconds + 3.5,
                durationSeconds - 7.0
            )
        ).coerceAtLeast(0.0)

        val durationJs = String.format(
            Locale.US,
            "%.3f",
            durationSeconds
        )

        val outroJs = String.format(
            Locale.US,
            "%.3f",
            outroSeconds
        )

        val script = """
            (function() {

                if (!window.show || !window.stage) {
                    return;
                }

                var heading = document.querySelector('.top h1');
                var artistElement = document.querySelector('.top .artist');

                if (heading) {
                    heading.textContent = $titleJson;
                }

                if (artistElement) {
                    artistElement.textContent = $artistJson;
                }

                var disc = document.getElementById('disc');

                if (disc) {

                    disc.innerHTML = '';

                    if ($coverJson) {

                        var image = document.createElement('img');

                        image.src = $coverJson;

                        image.alt = 'Capa da música';

                        disc.appendChild(image);

                    } else {

                        var label = document.createElement('span');

                        label.textContent = ($titleJson || 'KM').charAt(0).toUpperCase();

                        disc.appendChild(label);
                    }
                }

                var controlPanel = document.querySelector('.ctl');

                if (controlPanel) {
                    controlPanel.style.display = 'none';
                }

                var audioElement = document.getElementById('au');

                if (audioElement) {
                    audioElement.pause();
                    audioElement.remove();
                }

                window.L = $lyricsArray;

                window.END = $durationJs;
                window.OUTRO = $outroJs;

                var lyricContainer = document.getElementById('lines');

                if (lyricContainer) {

                    lyricContainer.innerHTML = '';

                    window.L.forEach(function(line) {

                        var element = document.createElement('div');

                        element.className = 'l';

                        element.textContent = line[1];

                        lyricContainer.appendChild(element);
                    });
                }

                var ghost = document.getElementById('ghost');

                if (ghost) {
                    ghost.classList.toggle('off', !$safeZonesJs);
                }

                window.t = 0;
                window.idx = -1;

                window.stage.classList.add('paused');

                window.show();

                if (typeof window.fit === 'function') {
                    window.fit();
                }

            })();
        """.trimIndent()

        if (pageReady) {

            evaluateJavascript(script, null)

        } else {

            pendingContentScript = script
        }
    }

    fun updatePlayback(
        positionMs: Long,
        playing: Boolean
    ) {

        currentPositionMs = positionMs
        currentlyPlaying = playing

        if (!pageReady) {
            return
        }

        val seconds = String.format(
            Locale.US,
            "%.3f",
            positionMs.coerceAtLeast(0L) / 1000.0
        )

        val script = """
            (function() {

                if (!window.show || !window.stage) {
                    return;
                }

                window.t = $seconds;

                window.stage.classList.toggle(
                    'paused',
                    ${!playing}
                );

                window.show();

            })();
        """.trimIndent()

        evaluateJavascript(script, null)
    }

    private fun bitmapToDataUrl(bitmap: Bitmap): String {

        val output = ByteArrayOutputStream()

        bitmap.compress(
            Bitmap.CompressFormat.JPEG,
            82,
            output
        )

        val encoded = Base64.encodeToString(
            output.toByteArray(),
            Base64.NO_WRAP
        )

        return "data:image/jpeg;base64,$encoded"
    }
}

// INFORMAÇÃO DA MÚSICA

private data class AudioInfo(
    val title: String,
    val artist: String,
    val album: String,
    val name: String,
    val durationMs: Long,
    val cover: Bitmap?
)

private fun readAudioInfo(
    context: android.content.Context,
    uri: Uri
): AudioInfo {

    val retriever = MediaMetadataRetriever()

    var title = ""
    var artist = ""
    var album = ""
    var duration = 1L

    var cover: Bitmap? = null

    try {

        retriever.setDataSource(context, uri)

        title = retriever.extractMetadata(
            MediaMetadataRetriever.METADATA_KEY_TITLE
        ).orEmpty()

        artist = retriever.extractMetadata(
            MediaMetadataRetriever.METADATA_KEY_ARTIST
        ).orEmpty()

        album = retriever.extractMetadata(
            MediaMetadataRetriever.METADATA_KEY_ALBUM
        ).orEmpty()

        duration = retriever.extractMetadata(
            MediaMetadataRetriever.METADATA_KEY_DURATION
        )?.toLongOrNull() ?: 1L

        cover = retriever.embeddedPicture?.let { bytes ->

            BitmapFactory.decodeByteArray(
                bytes,
                0,
                bytes.size
            )?.let {
                scaleBitmap(it, 1400)
            }
        }

    } catch (_: Exception) {

    } finally {

        try {
            retriever.release()
        } catch (_: Exception) {
        }
    }

    var name = "Ficheiro de áudio"

    try {

        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use {

            if (it.moveToFirst()) {
                name = it.getString(0) ?: name
            }
        }

    } catch (_: Exception) {
    }

    if (title.isBlank()) {
        title = name.substringBeforeLast('.', name)
    }

    return AudioInfo(
        title,
        artist,
        album,
        name,
        duration.coerceAtLeast(1000L),
        cover
    )
}

// REDIMENSIONAR CAPA

private fun scaleBitmap(
    source: Bitmap,
    maxSide: Int
): Bitmap {

    val ratio = minOf(
        1f,
        maxSide.toFloat() / maxOf(
            source.width,
            source.height
        )
    )

    if (ratio >= 1f) {
        return source
    }

    val scaled = Bitmap.createScaledBitmap(
        source,
        (source.width * ratio).toInt().coerceAtLeast(1),
        (source.height * ratio).toInt().coerceAtLeast(1),
        true
    )

    if (scaled !== source) {
        source.recycle()
    }

    return scaled
}

// PESQUISAR LETRAS NO LRCLIB

private suspend fun searchLyrics(
    title: String,
    artist: String,
    album: String,
    durationMs: Long,
    onResult: (String, String) -> Unit
) = withContext(Dispatchers.IO) {

    try {

        val query = buildString {

            append("track_name=").append(enc(title))

            append("&artist_name=").append(enc(artist))

            if (album.isNotBlank()) {
                append("&album_name=").append(enc(album))
            }

            if (durationMs > 1000L) {
                append("&duration=").append(durationMs / 1000L)
            }
        }

        var response = httpGet(
            "https://lrclib.net/api/get?$query"
        )

        var track: JSONObject? =
            if (response.first == 200) {
                JSONObject(response.second)
            } else {
                null
            }

        if (track == null && response.first == 404) {

            response = httpGet(
                "https://lrclib.net/api/search?q=${enc("$title $artist")}"
            )

            if (response.first == 200) {

                val results = JSONArray(response.second)

                if (results.length() > 0) {
                    track = results.getJSONObject(0)
                }
            }
        }

        val synced = track
            ?.optString("syncedLyrics")
            .orEmpty()
            .trim()

        val plain = track
            ?.optString("plainLyrics")
            .orEmpty()
            .trim()

        withContext(Dispatchers.Main) {

            when {

                synced.isNotBlank() -> {

                    onResult(
                        synced,
                        "Letra sincronizada encontrada no LRCLIB."
                    )
                }

                plain.isNotBlank() -> {

                    onResult(
                        plain,
                        "Letra encontrada sem tempos. Os tempos serão distribuídos pelo excerto."
                    )
                }

                else -> {

                    onResult(
                        "",
                        "Não encontrei a letra. Importa um ficheiro LRC/TXT ou escreve a letra manualmente."
                    )
                }
            }
        }

    } catch (_: Exception) {

        withContext(Dispatchers.Main) {

            onResult(
                "",
                "Erro ao contactar LRCLIB. Verifica a ligação e tenta novamente."
            )
        }
    }
}

// PEDIDO HTTP

private fun httpGet(
    address: String
): Pair<Int, String> {

    val connection = URL(address)
        .openConnection() as HttpURLConnection

    connection.connectTimeout = 20000
    connection.readTimeout = 20000

    connection.setRequestProperty(
        "User-Agent",
        "KM Shorts/2.0"
    )

    return try {

        val code = connection.responseCode

        val stream = if (code in 200..299) {
            connection.inputStream
        } else {
            connection.errorStream
        }

        code to (
            stream?.bufferedReader()?.use {
                it.readText()
            }.orEmpty()
        )

    } finally {

        connection.disconnect()
    }
}

private fun enc(value: String): String {
    return URLEncoder.encode(value, "UTF-8")
}

private fun formatTime(ms: Long): String {

    val total = (
        ms.coerceAtLeast(0L) / 1000L
    ).toInt()

    return "%02d:%02d".format(
        total / 60,
        total % 60
    )
}
