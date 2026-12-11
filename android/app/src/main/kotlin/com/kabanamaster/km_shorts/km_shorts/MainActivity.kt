package com.kabanamaster.km_shorts.km_shorts

import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

private val Background = Color(0xFF07060B)
private val Panel = Color(0xFF15121D)
private val Purple = Color(0xFF9860E8)
private val LightPurple = Color(0xFFC9A3FF)
private val Muted = Color(0xFF96909F)

private data class LyricLine(
    val timeMs: Long,
    val text: String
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

    val player = remember {
        ExoPlayer.Builder(context).build()
    }

    var audioUri by remember { mutableStateOf<Uri?>(null) }
    var coverData by remember { mutableStateOf("") }

    var songTitle by remember { mutableStateOf("") }
    var artist by remember { mutableStateOf("") }

    var lyrics by remember { mutableStateOf(emptyList<LyricLine>()) }

    var durationMs by remember { mutableLongStateOf(0L) }
    var currentPositionMs by remember { mutableLongStateOf(0L) }

    var excerptStartMs by remember { mutableLongStateOf(0L) }
    var excerptEndMs by remember { mutableLongStateOf(0L) }

    var startText by remember { mutableStateOf("00:00.000") }
    var endText by remember { mutableStateOf("00:00.000") }

    var isPlaying by remember { mutableStateOf(false) }
    var webReady by remember { mutableStateOf(false) }
    var previewWebView by remember { mutableStateOf<WebView?>(null) }

    var statusMessage by remember {
        mutableStateOf("Importa uma música para começar.")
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

            val fileName = getDisplayName(context, uri)

            songTitle = fileName.substringBeforeLast(
                ".",
                fileName
            )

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

            statusMessage = "Música carregada. A obter duração..."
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

                    val encoded = android.util.Base64.encodeToString(
                        bytes,
                        android.util.Base64.NO_WRAP
                    )

                    coverData = "data:$mime;base64,$encoded"
                    statusMessage = "Capa carregada."
                } else {
                    statusMessage = "Não foi possível ler a imagem."
                }
            } catch (_: Exception) {
                statusMessage = "Erro ao carregar a capa."
            }
        }
    }

    val lyricsPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                val content = context.contentResolver
                    .openInputStream(uri)
                    ?.bufferedReader()
                    ?.use { it.readText() }
                    .orEmpty()

                val parsed = parseLrc(content)

                lyrics = parsed

                statusMessage = if (parsed.isNotEmpty()) {
                    "${parsed.size} linhas de letras carregadas."
                } else {
                    "Não foram encontradas linhas LRC válidas."
                }
            } catch (_: Exception) {
                statusMessage = "Não foi possível abrir o ficheiro LRC."
            }
        }
    }

    DisposableEffect(player) {
        onDispose {
            player.release()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            previewWebView?.destroy()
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
                }
            }

            currentPositionMs = player.currentPosition.coerceAtLeast(0L)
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

            data.put("title", songTitle.ifBlank { "Título da música" })
            data.put("artist", artist.ifBlank { "Nome do artista" })
            data.put(
                "segmentDuration",
                ((excerptEndMs - excerptStartMs).coerceAtLeast(100L)) / 1000.0
            )
            data.put("cover", coverData)

            val lyricArray = JSONArray()

            lyrics
                .filter {
                    it.timeMs >= excerptStartMs &&
                        it.timeMs <= excerptEndMs
                }
                .forEach { line ->
                    val item = JSONObject()

                    item.put(
                        "time",
                        (line.timeMs - excerptStartMs) / 1000.0
                    )

                    item.put("text", line.text)

                    lyricArray.put(item)
                }

            data.put("lyrics", lyricArray)

            web.evaluateJavascript(
                "window.kmSetData(${JSONObject.quote(data.toString())}.replace(/^\"|\"$/g, ''));",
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

        if (webReady && web != null) {
            val relativePosition = (
                currentPositionMs - excerptStartMs
            ).coerceAtLeast(0L) / 1000.0

            val playingValue = if (isPlaying) "true" else "false"

            web.evaluateJavascript(
                "window.kmSetPlayback($relativePosition,$playingValue);",
                null
            )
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
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
            ) {

                Spacer(Modifier.height(20.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "KM SHORTS",
                            color = Color.White,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 2.sp
                        )

                        Text(
                            text = "MUSIC VIDEO CREATOR",
                            color = Muted,
                            fontSize = 9.sp,
                            letterSpacing = 2.sp
                        )
                    }

                    Spacer(Modifier.weight(1f))

                    Icon(
                        imageVector = Icons.Default.GraphicEq,
                        contentDescription = null,
                        tint = LightPurple,
                        modifier = Modifier.size(30.dp)
                    )
                }

                Spacer(Modifier.height(20.dp))

                SectionTitle("PRÉ-VISUALIZAÇÃO")

                Spacer(Modifier.height(9.dp))

                AndroidView(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(9f / 16f)
                        .clip(RoundedCornerShape(18.dp)),
                    factory = { viewContext ->
                        WebView(viewContext).apply {
                            settings.javaScriptEnabled = true
                            settings.allowFileAccess = true
                            settings.domStorageEnabled = false
                            setBackgroundColor(android.graphics.Color.BLACK)

                            isVerticalScrollBarEnabled = false
                            isHorizontalScrollBarEnabled = false

                            webViewClient = object : WebViewClient() {
                                override fun onPageFinished(
                                    view: WebView?,
                                    url: String?
                                ) {
                                    super.onPageFinished(view, url)
                                    webReady = true
                                }
                            }

                            previewWebView = this

                            loadUrl(
                                "file:///android_asset/shorts_preview.html"
                            )
                        }
                    },
                    update = {
                        previewWebView = it
                    }
                )

                Spacer(Modifier.height(20.dp))

                SectionTitle("FICHEIROS")

                Spacer(Modifier.height(10.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ImportButton(
                        modifier = Modifier.weight(1f),
                        icon = Icons.Default.MusicNote,
                        label = "MÚSICA"
                    ) {
                        audioPicker.launch(arrayOf("audio/*"))
                    }

                    ImportButton(
                        modifier = Modifier.weight(1f),
                        icon = Icons.Default.Image,
                        label = "CAPA"
                    ) {
                        coverPicker.launch(arrayOf("image/*"))
                    }

                    ImportButton(
                        modifier = Modifier.weight(1f),
                        icon = Icons.Default.Subtitles,
                        label = "LETRAS LRC"
                    ) {
                        lyricsPicker.launch(
                            arrayOf(
                                "text/plain",
                                "application/octet-stream",
                                "application/x-subrip"
                            )
                        )
                    }
                }

                Spacer(Modifier.height(18.dp))

                SectionTitle("INFORMAÇÃO DA MÚSICA")

                Spacer(Modifier.height(8.dp))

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
                    Column(
                        modifier = Modifier.padding(15.dp)
                    ) {

                        Text(
                            text = "Duração total: ${formatTime(durationMs)}",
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
                                        parsed < excerptEndMs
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

                        Spacer(Modifier.height(8.dp))

                        Text(
                            text = "Formato: minutos:segundos.milissegundos",
                            color = Muted,
                            fontSize = 10.sp
                        )

                        Spacer(Modifier.height(12.dp))

                        if (durationMs > 0L) {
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
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    formatTime(currentPositionMs),
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )

                                Text(
                                    formatTime(durationMs),
                                    color = Muted,
                                    fontSize = 12.sp
                                )
                            }

                            Spacer(Modifier.height(12.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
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
                                        contentDescription = "Ir para o início",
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
                                        contentDescription = "Reproduzir ou pausar",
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
                                        contentDescription = "Parar",
                                        tint = Color.White
                                    )
                                }
                            }
                        } else {
                            Text(
                                text = "Importa uma música para obter a duração e definir o excerto.",
                                color = Muted,
                                fontSize = 12.sp
                            )
                        }

                        Spacer(Modifier.height(8.dp))

                        Text(
                            text = "Duração do excerto: ${
                                formatTime(
                                    (excerptEndMs - excerptStartMs)
                                        .coerceAtLeast(0L)
                                )
                            }",
                            color = LightPurple,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))

                SectionTitle("ESTADO DOS FICHEIROS")

                Spacer(Modifier.height(8.dp))

                StatusRow(
                    label = "Música",
                    value = if (audioUri != null) "Importada" else "Por importar",
                    ready = audioUri != null
                )

                StatusRow(
                    label = "Capa",
                    value = if (coverData.isNotBlank()) "Importada" else "Por importar",
                    ready = coverData.isNotBlank()
                )

                StatusRow(
                    label = "Letras",
                    value = if (lyrics.isNotEmpty()) {
                        "${lyrics.size} linhas"
                    } else {
                        "Por importar"
                    },
                    ready = lyrics.isNotEmpty()
                )

                Spacer(Modifier.height(12.dp))

                Text(
                    text = statusMessage,
                    color = LightPurple,
                    fontSize = 11.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(Modifier.height(16.dp))

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = Color(0xFF211A2B)
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp)
                    ) {
                        Text(
                            text = "EXPORTAÇÃO MP4",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )

                        Spacer(Modifier.height(5.dp))

                        Text(
                            text = "A exportação final em 1080 × 1920 ainda não está ligada. Primeiro estamos a validar a importação, a sincronização e a pré-visualização original.",
                            color = Muted,
                            fontSize = 11.sp
                        )
                    }
                }

                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun SectionTitle(value: String) {
    Text(
        text = value,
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
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(19.dp)
            )

            Spacer(Modifier.height(3.dp))

            Text(
                text = label,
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
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = Color.White,
            fontSize = 12.sp
        )

        Spacer(Modifier.weight(1f))

        Text(
            text = value,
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

private fun parseLrc(content: String): List<LyricLine> {

    val pattern = Regex(
        """\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?]"""
    )

    val result = mutableListOf<LyricLine>()

    content.lineSequence().forEach { line ->

        val matches = pattern.findAll(line).toList()

        if (matches.isNotEmpty()) {
            val text = line
                .replace(pattern, "")
                .trim()

            if (text.isNotBlank()) {
                matches.forEach { match ->

                    val minutes = match.groupValues[1].toLong()
                    val seconds = match.groupValues[2].toLong()

                    val fraction = match.groupValues
                        .getOrNull(3)
                        .orEmpty()
                        .padEnd(3, '0')
                        .take(3)

                    val milliseconds = fraction
                        .ifBlank { "0" }
                        .toLong()

                    val timeMs =
                        minutes * 60_000L +
                        seconds * 1_000L +
                        milliseconds

                    result.add(
                        LyricLine(
                            timeMs = timeMs,
                            text = text
                        )
                    )
                }
            }
        }
    }

    return result.sortedBy { it.timeMs }
}

private fun parseTime(value: String): Long? {

    val input = value.trim()

    val pattern = Regex(
        """^(?:(\d+):)?(\d{1,2}):(\d{2})(?:[.,](\d{1,3}))?$"""
    )

    val match = pattern.matchEntire(input) ?: return null

    val hours = match.groupValues[1]
        .takeIf { it.isNotBlank() }
        ?.toLongOrNull() ?: 0L

    val minutes = match.groupValues[2].toLongOrNull() ?: return null
    val seconds = match.groupValues[3].toLongOrNull() ?: return null

    val fraction = match.groupValues[4]
        .padEnd(3, '0')
        .take(3)
        .ifBlank { "0" }
        .toLongOrNull() ?: 0L

    if (seconds > 59 || minutes > 59 && hours > 0) {
        return null
    }

    return hours * 3_600_000L +
        minutes * 60_000L +
        seconds * 1_000L +
        fraction
}

private fun formatTime(milliseconds: Long): String {

    val safe = milliseconds.coerceAtLeast(0L)

    val minutes = safe / 60_000L
    val seconds = (safe % 60_000L) / 1_000L
    val millis = safe % 1_000L

    return String.format(
        Locale.US,
        "%02d:%02d.%03d",
        minutes,
        seconds,
        millis
    )
}

private fun getDisplayName(
    context: android.content.Context,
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
