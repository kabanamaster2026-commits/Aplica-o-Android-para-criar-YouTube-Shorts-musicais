package com.kabanamaster.kmshorts

import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.util.concurrent.TimeUnit
import kotlin.math.max

private val Bg = Color(0xFF08080D)
private val Panel = Color(0xFF15151E)
private val Accent = Color(0xFFB68CFF)
private data class LyricLine(val timeMs: Long, val text: String)
private data class TrackHit(val name: String, val artist: String, val album: String, val duration: Int, val syncedLyrics: String?, val plainLyrics: String?)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { KMShortsApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KMShortsApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val player = remember { ExoPlayer.Builder(context).build() }
    var audioUri by remember { mutableStateOf<Uri?>(null) }
    var coverUri by remember { mutableStateOf<Uri?>(null) }
    var trackTitle by remember { mutableStateOf("") }
    var artist by remember { mutableStateOf("") }
    var album by remember { mutableStateOf("") }
    var lyricsText by remember { mutableStateOf("") }
    var lyricLines by remember { mutableStateOf(listOf<LyricLine>()) }
    var isPlaying by remember { mutableStateOf(false) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var excerptStart by remember { mutableFloatStateOf(0f) }
    var excerptEnd by remember { mutableFloatStateOf(60f) }
    var lookupBusy by remember { mutableStateOf(false) }
    var lookupMessage by remember { mutableStateOf("") }
    var results by remember { mutableStateOf(listOf<TrackHit>()) }
    var tab by remember { mutableStateOf(0) }
    var fontSize by remember { mutableFloatStateOf(34f) }
    var lyricY by remember { mutableFloatStateOf(0.58f) }
    var blurAmount by remember { mutableFloatStateOf(26f) }
    var darkness by remember { mutableFloatStateOf(0.78f) }
    var lineSpacing by remember { mutableFloatStateOf(12f) }
    var highlightActive by remember { mutableStateOf(true) }
    var titleAtEnd by remember { mutableStateOf(true) }
    var animationStyle by remember { mutableStateOf("Suave") }
    var exportInfo by remember { mutableStateOf("O motor de exportação 1080×1920 está na próxima etapa de integração nativa.") }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) { isPlaying = playing }
            override fun onPlaybackStateChanged(state: Int) {
                durationMs = max(0L, player.duration.takeIf { it > 0 } ?: 0L)
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener); player.release() }
    }
    LaunchedEffect(isPlaying) {
        while (isPlaying) {
            positionMs = player.currentPosition.coerceAtLeast(0L)
            durationMs = player.duration.takeIf { it > 0 } ?: durationMs
            delay(100)
        }
    }

    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            audioUri = uri
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            player.setMediaItem(MediaItem.fromUri(uri)); player.prepare()
            val retriever = MediaMetadataRetriever()
            runCatching { retriever.setDataSource(context, uri) }
            trackTitle = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?: uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.') ?: "Nova música"
            artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: "Artista"
            album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM) ?: "Single"
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            excerptEnd = minOf(60f, durationMs / 1000f).coerceAtLeast(1f)
            retriever.release()
        }
    }
    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { coverUri = uri; context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }
    val lyricsPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val content = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty() }
            lyricsText = content
            lyricLines = parseLyrics(content)
            lookupMessage = if (lyricLines.isEmpty()) "Letra importada como texto. Podes editar e sincronizar manualmente." else "Letra sincronizada importada."
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(primary = Accent, background = Bg, surface = Panel)) {
        Scaffold(containerColor = Bg, topBar = {
            TopAppBar(
                title = { Column { Text("KM SHORTS", fontWeight = FontWeight.Black, letterSpacing = 2.sp); Text("MUSIC VIDEO EDITOR", color = Color.Gray, fontSize = 9.sp, letterSpacing = 2.sp) } },
                actions = { IconButton(onClick = { tab = 2 }) { Icon(Icons.Rounded.Tune, "Definições", tint = Accent) } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Bg)
            )
        }, bottomBar = {
            NavigationBar(containerColor = Color(0xFF101017)) {
                NavigationBarItem(selected = tab == 0, onClick = { tab = 0 }, icon = { Icon(Icons.Rounded.Movie, null) }, label = { Text("Editor") })
                NavigationBarItem(selected = tab == 1, onClick = { tab = 1 }, icon = { Icon(Icons.Rounded.Lyrics, null) }, label = { Text("Letra") })
                NavigationBarItem(selected = tab == 2, onClick = { tab = 2 }, icon = { Icon(Icons.Rounded.Tune, null) }, label = { Text("Estilo") })
            }
        }) { padding ->
            LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp)) {
                if (tab == 0) {
                    item { PreviewCard(coverUri, trackTitle.ifBlank { "Título da música" }, artist.ifBlank { "Nome do artista" }, lyricLines, positionMs, fontSize, lyricY, blurAmount, darkness, lineSpacing, highlightActive, titleAtEnd) }
                    item { SectionTitle("FICHEIROS E MÚSICA") }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            ActionTile("Importar música", "MP3 · M4A · WAV", Icons.Rounded.AudioFile, Modifier.weight(1f)) { audioPicker.launch(arrayOf("audio/*")) }
                            ActionTile("Capa", "JPG · PNG · WEBP", Icons.Rounded.Image, Modifier.weight(1f)) { coverPicker.launch(arrayOf("image/*")) }
                        }
                    }
                    item {
                        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(trackTitle, { trackTitle = it }, label = { Text("Título") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                                OutlinedTextField(artist, { artist = it }, label = { Text("Artista") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                                OutlinedTextField(album, { album = it }, label = { Text("Álbum") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                            }
                        }
                    }
                    item { SectionTitle("PRÉ-VISUALIZAÇÃO E CORTE") }
                    item {
                        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                    Text("${timeLabel(positionMs)} / ${timeLabel(durationMs)}", fontWeight = FontWeight.SemiBold)
                                    IconButton(onClick = { if (isPlaying) player.pause() else player.play() }, enabled = audioUri != null) { Icon(if (isPlaying) Icons.Rounded.PauseCircle else Icons.Rounded.PlayCircle, null, tint = Accent, modifier = Modifier.size(42.dp)) }
                                }
                                Slider(value = if (durationMs > 0) positionMs.toFloat().coerceIn(0f, durationMs.toFloat()) else 0f, onValueChange = { player.seekTo(it.toLong()); positionMs = it.toLong() }, valueRange = 0f..(durationMs.toFloat().coerceAtLeast(1f)))
                                Text("Excerto do Short", color = Color.LightGray, fontSize = 12.sp)
                                Text("Início: ${excerptStart.toInt()}s   ·   Fim: ${excerptEnd.toInt()}s", fontSize = 12.sp)
                                Slider(value = excerptStart, onValueChange = { excerptStart = it.coerceAtMost(excerptEnd - 1f) }, valueRange = 0f..(durationMs / 1000f).coerceAtLeast(1f))
                                Slider(value = excerptEnd, onValueChange = { excerptEnd = it.coerceAtLeast(excerptStart + 1f) }, valueRange = 1f..(durationMs / 1000f).coerceAtLeast(1f))
                            }
                        }
                    }
                    item { SectionTitle("EXPORTAÇÃO") }
                    item {
                        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.HighQuality, null, tint = Accent); Spacer(Modifier.width(8.dp)); Text("YouTube Shorts · 9:16 · 1080 × 1920", fontWeight = FontWeight.Bold) }
                                Text(exportInfo, color = Color.Gray, fontSize = 12.sp)
                                Button(onClick = { exportInfo = "A exportação ainda não está ativa nesta versão-base. Não vou gerar um ficheiro falso: falta integrar e testar o renderizador MP4 nativo." }, modifier = Modifier.fillMaxWidth(), enabled = false) { Icon(Icons.Rounded.Movie, null); Spacer(Modifier.width(8.dp)); Text("Exportar MP4") }
                            }
                        }
                    }
                } else if (tab == 1) {
                    item { SectionTitle("LETRA E SINCRONIZAÇÃO") }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { lyricsPicker.launch(arrayOf("text/*", "application/octet-stream")) }, modifier = Modifier.weight(1f)) { Icon(Icons.Rounded.FileOpen, null); Spacer(Modifier.width(5.dp)); Text("Importar LRC/TXT") }
                            OutlinedButton(onClick = {
                                if (trackTitle.isBlank()) { lookupMessage = "Importa primeiro uma música ou indica o título." }
                                else scope.launch {
                                    lookupBusy = true; lookupMessage = "A procurar no LRCLIB…"
                                    val found = searchLyrics(trackTitle, artist)
                                    results = found
                                    lookupMessage = if (found.isEmpty()) "Não foram encontradas letras. Podes importar ou escrever manualmente." else "${found.size} resultado(s) encontrado(s)."
                                    lookupBusy = false
                                }
                            }, modifier = Modifier.weight(1f), enabled = !lookupBusy) { if (lookupBusy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) else Icon(Icons.Rounded.Search, null); Spacer(Modifier.width(5.dp)); Text("LRCLIB") }
                        }
                    }
                    if (lookupMessage.isNotBlank()) item { Text(lookupMessage, color = Accent, fontSize = 12.sp) }
                    itemsIndexed(results) { _, hit ->
                        Card(Modifier.fillMaxWidth().clickable {
                            lyricsText = hit.syncedLyrics ?: hit.plainLyrics.orEmpty()
                            lyricLines = parseLyrics(lyricsText)
                            lookupMessage = "Letra selecionada: ${hit.name} — ${hit.artist}"
                        }, colors = CardDefaults.cardColors(containerColor = Panel)) {
                            Column(Modifier.padding(12.dp)) { Text(hit.name, fontWeight = FontWeight.Bold); Text(hit.artist, color = Color.Gray, fontSize = 12.sp); Text(if (hit.syncedLyrics != null) "Letra sincronizada" else "Letra sem tempos", color = Accent, fontSize = 11.sp) }
                        }
                    }
                    item {
                        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
                            Column(Modifier.padding(12.dp)) {
                                Text("Editor de letra", fontWeight = FontWeight.Bold)
                                OutlinedTextField(value = lyricsText, onValueChange = { lyricsText = it; lyricLines = parseLyrics(it) }, modifier = Modifier.fillMaxWidth().height(260.dp), placeholder = { Text("[00:12.50] Escreve ou cola aqui a letra…") })
                                Text("${lyricLines.size} linhas sincronizadas detetadas", color = Color.Gray, fontSize = 11.sp)
                                Text("Formato LRC: [mm:ss.xx] Texto da linha", color = Color.Gray, fontSize = 11.sp)
                            }
                        }
                    }
                } else {
                    item { SectionTitle("PERSONALIZAÇÃO DO VÍDEO") }
                    item { SettingSlider("Tamanho da letra", fontSize, 20f, 64f, "${fontSize.toInt()} sp") { fontSize = it } }
                    item { SettingSlider("Altura da letra", lyricY, 0.25f, 0.82f, "${(lyricY * 100).toInt()}%") { lyricY = it } }
                    item { SettingSlider("Desfoque do fundo", blurAmount, 0f, 40f, "${blurAmount.toInt()} px") { blurAmount = it } }
                    item { SettingSlider("Escurecimento do fundo", darkness, 0.35f, 0.95f, "${(darkness * 100).toInt()}%") { darkness = it } }
                    item { SettingSlider("Espaço entre linhas", lineSpacing, 0f, 28f, "${lineSpacing.toInt()} dp") { lineSpacing = it } }
                    item { SectionTitle("ANIMAÇÃO E COMPOSIÇÃO") }
                    item {
                        Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("Animação da letra", fontWeight = FontWeight.SemiBold)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf("Suave", "Deslizar", "Dissolver").forEach { label -> FilterChip(selected = animationStyle == label, onClick = { animationStyle = label }, label = { Text(label) }) } }
                                Row(verticalAlignment = Alignment.CenterVertically) { Text("Realçar linha atual", Modifier.weight(1f)); Switch(highlightActive, { highlightActive = it }) }
                                Row(verticalAlignment = Alignment.CenterVertically) { Text("Cartão com capa no final", Modifier.weight(1f)); Switch(titleAtEnd, { titleAtEnd = it }) }
                            }
                        }
                    }
                    item { SectionTitle("FORMATO DE SAÍDA") }
                    item {
                        Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                            Column(Modifier.padding(14.dp)) {
                                Text("Resolução: 1080 × 1920 (9:16)")
                                Text("Fotogramas: 30 FPS (objetivo inicial)", color = Color.Gray, fontSize = 12.sp)
                                Text("Formato: MP4 · H.264 + AAC", color = Color.Gray, fontSize = 12.sp)
                                Text("As opções de bitrate, qualidade e codificação por hardware serão ligadas ao exportador nativo.", color = Color.Gray, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewCard(cover: Uri?, title: String, artist: String, lines: List<LyricLine>, position: Long, fontSize: Float, lyricY: Float, blur: Float, darkness: Float, spacing: Float, highlight: Boolean, outro: Boolean) {
    val transition = rememberInfiniteTransition(label = "cover-motion")
    val rotation by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(24000, easing = LinearEasing), RepeatMode.Restart), label = "disc-rotation")
    val activeIndex = lines.indexOfLast { it.timeMs <= position }.coerceAtLeast(0)
    Box(Modifier.fillMaxWidth().aspectRatio(9f / 16f).clip(RoundedCornerShape(22.dp)).background(Color(0xFF1D1726))) {
        if (cover != null) AsyncImage(model = cover, contentDescription = "Capa desfocada", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().blur(blur.dp))
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = darkness)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x331A0B2B), Color.Transparent, Color(0xAA000000)))))
        Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Box(Modifier.size(54.dp).rotate(rotation).clip(CircleShape).background(Color(0xFF08080A)).border(2.dp, Color(0xFF77717D), CircleShape), contentAlignment = Alignment.Center) {
                    if (cover != null) AsyncImage(cover, null, modifier = Modifier.size(37.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                    else Box(Modifier.size(15.dp).clip(CircleShape).background(Accent))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) { Text(title, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1); Text(artist, color = Color.LightGray, fontSize = 12.sp, maxLines = 1) }
            }
            Spacer(Modifier.weight((lyricY * 1.4f).coerceIn(0.25f, 1.2f)))
            if (lines.isNotEmpty()) {
                val start = max(0, activeIndex - 1)
                val end = minOf(lines.lastIndex, activeIndex + 2)
                for (i in start..end) {
                    val isCurrent = i == activeIndex
                    Text(lines[i].text, color = if (isCurrent && highlight) Color.White else Color.White.copy(alpha = 0.46f), fontSize = if (isCurrent) fontSize.sp else (fontSize * 0.78f).sp, fontWeight = if (isCurrent) FontWeight.ExtraBold else FontWeight.Medium, textAlign = TextAlign.Center, lineHeight = (fontSize * 1.18f).sp, modifier = Modifier.padding(vertical = (spacing / 2).dp))
                }
            } else {
                Text("A TUA MÚSICA.\nA TUA HISTÓRIA.", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center, lineHeight = 32.sp)
                Text("Importa uma letra para começar", color = Color.LightGray, fontSize = 11.sp, modifier = Modifier.padding(top = 10.dp))
            }
            Spacer(Modifier.weight(0.7f))
            Text("KM SHORTS", color = Color.White.copy(alpha = 0.65f), fontSize = 9.sp, letterSpacing = 3.sp)
        }
    }
}

@Composable
private fun SectionTitle(text: String) { Text(text, color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.8.sp) }

@Composable
private fun ActionTile(title: String, sub: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Card(modifier.clickable(onClick = onClick), colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) { Icon(icon, null, tint = Accent); Text(title, fontWeight = FontWeight.Bold, fontSize = 13.sp); Text(sub, color = Color.Gray, fontSize = 10.sp) }
    }
}

@Composable
private fun SettingSlider(title: String, value: Float, min: Float, max: Float, valueText: String, onChange: (Float) -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Text(title, Modifier.weight(1f), fontWeight = FontWeight.Medium); Text(valueText, color = Accent, fontSize = 12.sp) }
            Slider(value = value, onValueChange = onChange, valueRange = min..max)
        }
    }
}

private fun parseLyrics(text: String): List<LyricLine> {
    val regex = Regex("\\[(\\d{1,2}):(\\d{2})(?:[.:](\\d{1,3}))?]([\\s\\S]*)")

    return text.lineSequence()
        .mapNotNull { line ->
            val m = regex.matchEntire(line.trim())
                ?: return@mapNotNull null

            val min = m.groupValues[1].toLongOrNull() ?: 0L
            val sec = m.groupValues[2].toLongOrNull() ?: 0L
            val fractionRaw = m.groupValues[3]

            val fraction = when (fractionRaw.length) {
                1 -> (fractionRaw.toLongOrNull() ?: 0L) * 100L
                2 -> (fractionRaw.toLongOrNull() ?: 0L) * 10L
                else -> fractionRaw.toLongOrNull() ?: 0L
            }

            LyricLine(
                (min * 60 + sec) * 1000 + fraction,
                m.groupValues[4].trim()
            )
        }
        .sortedBy { it.timeMs }
        .toList()
}

private suspend fun searchLyrics(title: String, artist: String): List<TrackHit> = withContext(Dispatchers.IO) {
    try {
        val client = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build()
        val url = "https://lrclib.net/api/search?track_name=${java.net.URLEncoder.encode(title, "UTF-8")}&artist_name=${java.net.URLEncoder.encode(artist, "UTF-8")}"
        val request = Request.Builder().url(url).header("User-Agent", "KMShorts/1.0 (Android)").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withContext emptyList()
            val array = JSONArray(response.body?.string().orEmpty())
            (0 until minOf(array.length(), 12)).map { i ->
                val o = array.getJSONObject(i)
                TrackHit(o.optString("trackName"), o.optString("artistName"), o.optString("albumName"), o.optInt("duration"), o.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" }, o.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" })
            }
        }
    } catch (_: Exception) { emptyList() }
}

private fun timeLabel(ms: Long): String = "%d:%02d".format(ms / 60000, (ms / 1000) % 60)
