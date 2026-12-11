
package com.kabanamaster.km_shorts.km_shorts

import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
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
    var coverUri by remember { mutableStateOf<Uri?>(null) }

    var songTitle by remember { mutableStateOf("Título da música") }
    var artist by remember { mutableStateOf("Nome do artista") }

    var lyrics by remember { mutableStateOf(emptyList<LyricLine>()) }

    var durationMs by remember { mutableLongStateOf(0L) }
    var currentPositionMs by remember { mutableLongStateOf(0L) }

    var excerptStartMs by remember { mutableLongStateOf(0L) }
    var excerptEndMs by remember { mutableLongStateOf(0L) }

    var isPlaying by remember { mutableStateOf(false) }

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

            songTitle = getDisplayName(context, uri)
                .substringBeforeLast(".", getDisplayName(context, uri))

            player.stop()
            player.clearMediaItems()
            player.setMediaItem(MediaItem.fromUri(uri))
            player.prepare()

            currentPositionMs = 0L
            excerptStartMs = 0L
            excerptEndMs = 0L

            statusMessage = "Música carregada."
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

            coverUri = uri
            statusMessage = "Capa carregada."
        }
    }

    val lyricsPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                val text = context.contentResolver
                    .openInputStream(uri)
                    ?.bufferedReader()
                    ?.use { it.readText() }
                    .orEmpty()

                lyrics = parseLrc(text)

                statusMessage = if (lyrics.isNotEmpty()) {
                    "${lyrics.size} linhas de letras carregadas."
                } else {
                    "Não foram encontradas letras LRC válidas."
                }
            } catch (e: Exception) {
                statusMessage = "Erro ao abrir o ficheiro de letras."
            }
        }
    }

    DisposableEffect(player) {
        onDispose {
            player.release()
        }
    }

    LaunchedEffect(player) {
        while (true) {
            val actualDuration = player.duration

            if (actualDuration > 0L) {
                durationMs = actualDuration

                if (excerptEndMs == 0L) {
                    excerptEndMs = actualDuration
                }
            }

            currentPositionMs = player.currentPosition.coerceAtLeast(0L)
            isPlaying = player.isPlaying

            delay(100L)
        }
    }

    LaunchedEffect(player, excerptEndMs) {
        while (true) {
            if (
                player.isPlaying &&
                excerptEndMs > 0L &&
                player.currentPosition >= excerptEndMs
            ) {
                player.pause()
                player.seekTo(excerptStartMs)
            }

            delay(40L)
        }
    }

    val currentLyricIndex = remember(currentPositionMs, lyrics) {
        lyrics.indexOfLast {
            it.timeMs <= currentPositionMs
        }
    }

    val discRotation by animateFloatAsState(
        targetValue = if (isPlaying) 360f else 0f,
        label = "discRotation"
    )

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
                    .padding(horizontal = 18.dp)
            ) {

                Spacer(Modifier.height(18.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "KM SHORTS",
                            color = Color.White,
                            fontSize = 23.sp,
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

                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(Panel),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.GraphicEq,
                            contentDescription = null,
                            tint = LightPurple
                        )
                    }
                }

                Spacer(Modifier.height(18.dp))

                Text(
                    text = "PRÉ-VISUALIZAÇÃO",
                    color = Muted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.8.sp
                )

                Spacer(Modifier.height(9.dp))

                PreviewWindow(
                    coverUri = coverUri,
                    title = songTitle,
                    artist = artist,
                    lyrics = lyrics,
                    currentLyricIndex = currentLyricIndex,
                    rotation = discRotation
                )

                Spacer(Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(9.dp)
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
                        icon = Icons.Default.Lyrics,
                        label = "LETRAS"
                    ) {
                        lyricsPicker.launch(
                            arrayOf("text/plain", "application/octet-stream")
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))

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
                            text = "SELEÇÃO DO EXCERTO",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.3.sp
                        )

                        Spacer(Modifier.height(5.dp))

                        Text(
                            text = "Escolhe exatamente a parte da música que queres transformar em Short.",
                            color = Muted,
                            fontSize = 11.sp
                        )

                        Spacer(Modifier.height(12.dp))

                        if (durationMs > 0L) {
                            RangeSlider(
                                value = excerptStartMs.toFloat()..
                                    excerptEndMs.toFloat(),
                                onValueChange = { range ->
                                    val minimumGap = 1000f

                                    var start = range.start.toLong()
                                    var end = range.endInclusive.toLong()

                                    if (end - start < minimumGap) {
                                        end = start + 1000L
                                    }

                                    start = start.coerceIn(
                                        0L,
                                        (durationMs - 1000L).coerceAtLeast(0L)
                                    )

                                    end = end.coerceIn(
                                        (start + 1000L).coerceAtMost(durationMs),
                                        durationMs
                                    )

                                    excerptStartMs = start
                                    excerptEndMs = end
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
                                TimeLabel(
                                    "INÍCIO",
                                    formatTime(excerptStartMs)
                                )

                                TimeLabel(
                                    "FIM",
                                    formatTime(excerptEndMs)
                                )
                            }

                            Spacer(Modifier.height(10.dp))

                            Row(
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
                                        if (isPlaying) Icons.Default.Pause
                                        else Icons.Default.PlayArrow,
                                        contentDescription = "Reproduzir",
                                        tint = LightPurple,
                                        modifier = Modifier.size(32.dp)
                                    )
                                }

                                Spacer(Modifier.weight(1f))

                                Text(
                                    text = "${formatTime(currentPositionMs)} / ${formatTime(durationMs)}",
                                    color = Muted,
                                    fontSize = 11.sp
                                )
                            }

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
                        } else {
                            Text(
                                text = "Importa primeiro uma música para escolher o excerto.",
                                color = Muted,
                                fontSize = 12.sp
                            )
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                Text(
                    text = statusMessage,
                    color = LightPurple,
                    fontSize = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(Modifier.height(12.dp))

                Button(
                    onClick = {
                        statusMessage =
                            "A exportação será ativada na próxima etapa."
                    },
                    enabled = audioUri != null && lyrics.isNotEmpty(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(15.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Purple,
                        disabledContainerColor = Color(0xFF393342)
                    )
                ) {
                    Icon(
                        Icons.Default.Movie,
                        contentDescription = null
                    )

                    Spacer(Modifier.width(9.dp))

                    Text(
                        text = "GERAR SHORT",
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                }

                Spacer(Modifier.height(14.dp))
            }
        }
    }
}

@Composable
private fun PreviewWindow(
    coverUri: Uri?,
    title: String,
    artist: String,
    lyrics: List<LyricLine>,
    currentLyricIndex: Int,
    rotation: Float
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(9f / 13f)
            .clip(RoundedCornerShape(22.dp))
            .background(Color(0xFF09070E))
            .border(
                1.dp,
                Color(0xFF393044),
                RoundedCornerShape(22.dp)
            )
    ) {
        Box(Modifier.fillMaxSize()) {

            if (coverUri != null) {
                AsyncImage(
                    model = coverUri,
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxSize()
                        .blur(30.dp),
                    contentScale = ContentScale.Crop
                )
            }

            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color(0x9906040A),
                                Color(0xCC08060D),
                                Color(0xF208060D)
                            )
                        )
                    )
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 23.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(62.dp)
                            .rotate(rotation)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    listOf(Purple, LightPurple, Color(0xFF342052))
                                )
                            )
                            .border(
                                2.dp,
                                Color.White.copy(alpha = 0.45f),
                                CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (coverUri != null) {
                            AsyncImage(
                                model = coverUri,
                                contentDescription = "Capa da música",
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(CircleShape),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            Icon(
                                Icons.Default.MusicNote,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }

                    Spacer(Modifier.width(13.dp))

                    Column(
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = title,
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        Text(
                            text = artist,
                            color = Color.White.copy(alpha = 0.65f),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(Modifier.weight(1f))

                val visibleLyrics = (-1..2).mapNotNull { offset ->
                    val index = currentLyricIndex + offset
                    lyrics.getOrNull(index)?.let { offset to it }
                }

                if (visibleLyrics.isEmpty()) {
                    Text(
                        text = if (lyrics.isEmpty()) {
                            "As tuas letras\naparecem aqui"
                        } else {
                            lyrics.first().text
                        },
                        color = Color.White,
                        fontSize = 23.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        lineHeight = 31.sp
                    )
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        visibleLyrics.forEach { (offset, line) ->
                            Text(
                                text = line.text,
                                color = if (offset == 0) {
                                    LightPurple
                                } else {
                                    Color.White.copy(
                                        alpha = if (offset == 1) 0.55f else 0.28f
                                    )
                                },
                                fontSize = if (offset == 0) 22.sp else 17.sp,
                                fontWeight = if (offset == 0) {
                                    FontWeight.ExtraBold
                                } else {
                                    FontWeight.Medium
                                },
                                textAlign = TextAlign.Center,
                                lineHeight = 27.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Spacer(Modifier.weight(1f))

                Text(
                    text = "KM SHORTS",
                    color = Color.White.copy(alpha = 0.38f),
                    fontSize = 9.sp,
                    letterSpacing = 3.sp
                )
            }
        }
    }
}

@Composable
private fun ImportButton(
    modifier: Modifier = Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.height(58.dp),
        shape = RoundedCornerShape(13.dp),
        border = BorderStroke(
            1.dp,
            Color(0xFF393044)
        ),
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
                contentDescription = null,
                modifier = Modifier.size(19.dp)
            )

            Spacer(Modifier.height(3.dp))

            Text(
                text = label,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun TimeLabel(
    label: String,
    value: String
) {
    Column {
        Text(
            text = label,
            color = Muted,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold
        )

        Text(
            text = value,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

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
