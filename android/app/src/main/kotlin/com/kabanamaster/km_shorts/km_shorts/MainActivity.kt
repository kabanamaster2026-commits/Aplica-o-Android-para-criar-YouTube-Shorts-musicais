package com.kabanamaster.km_shorts.km_shorts

import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.sin
import kotlin.math.cos

private const val INTRO_MS = 1_000L
private const val DEMO_DURATION_MS = 24_000L
private val Accent = Color(0xFFCE91FF)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.BLACK
        window.navigationBarColor = android.graphics.Color.BLACK
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                KMShortsScreen()
            }
        }
    }
}

@Composable
private fun KMShortsScreen() {
    val context = LocalContext.current
    var coverUri by remember { mutableStateOf<Uri?>(null) }
    var playing by remember { mutableStateOf(false) }
    var elapsedMs by remember { mutableLongStateOf(0L) }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
        onResult = { uri ->
            if (uri != null) coverUri = uri
        }
    )

    val coverBitmap by produceState<ImageBitmap?>(initialValue = null, coverUri) {
        value = if (coverUri == null) {
            null
        } else {
            withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(coverUri!!)?.use { stream ->
                    BitmapFactory.decodeStream(stream)?.asImageBitmap()
                }
            }
        }
    }

    LaunchedEffect(playing) {
        while (playing) {
            delay(16L)
            elapsedMs = (elapsedMs + 16L).coerceAtMost(DEMO_DURATION_MS)
            if (elapsedMs >= DEMO_DURATION_MS) playing = false
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color(0xFF08080D)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "KM SHORTS · TESTE VISUAL NATIVO",
                color = Color.White.copy(alpha = 0.72f),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(12.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                ShortPreview(
                    cover = coverBitmap,
                    title = "Nome da Música",
                    artist = "Nome do Artista",
                    elapsedMs = elapsedMs,
                    playing = playing
                )
            }

            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { imagePicker.launch("image/*") },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF292532))
                ) {
                    Text("Escolher capa")
                }
                Button(
                    onClick = {
                        if (playing) {
                            playing = false
                        } else {
                            if (elapsedMs >= DEMO_DURATION_MS) elapsedMs = 0L
                            playing = true
                        }
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = Accent)
                ) {
                    Text(if (playing) "Pausar" else "Reproduzir", color = Color(0xFF17111F))
                }
                Button(
                    onClick = {
                        playing = false
                        elapsedMs = 0L
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF292532))
                ) {
                    Text("Reiniciar")
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "A introdução dura 1 segundo. Esta etapa testa apenas a composição visual; o áudio e a exportação serão ligados nas etapas seguintes.",
                color = Color.White.copy(alpha = 0.55f),
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun ShortPreview(
    cover: ImageBitmap?,
    title: String,
    artist: String,
    elapsedMs: Long,
    playing: Boolean
) {
    val transitionTarget = if (elapsedMs >= INTRO_MS) 1f else 0f
    val transition by animateFloatAsState(
        targetValue = transitionTarget,
        animationSpec = tween(durationMillis = 850, easing = FastOutSlowInEasing),
        label = "intro-to-header"
    )
    val progress = (elapsedMs.toFloat() / DEMO_DURATION_MS).coerceIn(0f, 1f)
    val backgroundDrift = sin(elapsedMs.toFloat() / 5_000f)
    val backgroundDriftY = cos(elapsedMs.toFloat() / 6_000f)
    val activeLyric = when {
        elapsedMs < 1_000L -> -1
        elapsedMs < 4_000L -> 0
        elapsedMs < 7_000L -> 1
        elapsedMs < 10_000L -> 2
        elapsedMs < 13_000L -> 3
        elapsedMs < 17_000L -> 4
        else -> 5
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(9f / 16f)
            .clip(RoundedCornerShape(24.dp))
            .background(Color(0xFF0B0A10))
    ) {
        val w = maxWidth
        val h = maxHeight
        val discSize = lerp(w * 0.58f, w * 0.34f, transition)
        val discX = lerp((w - w * 0.58f) / 2f, w * 0.06f, transition)
        val discY = lerp(h * 0.272f, w * 0.14f, transition)

        // O fundo usa sempre a mesma imagem da capa, ampliada, desfocada e escurecida.
        if (cover != null) {
            Image(
                bitmap = cover,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 1.28f
                        scaleY = 1.28f
                        translationX = if (playing) 18f * backgroundDrift else 0f
                        translationY = if (playing) 18f * backgroundDriftY else 0f
                    }
                    .blur(34.dp)
            )
        } else {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            listOf(Color(0xFF54294D), Color(0xFF25204A), Color(0xFF11111B))
                        )
                    )
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.58f),
                        0.52f to Color.Black.copy(alpha = 0.48f),
                        1f to Color.Black.copy(alpha = 0.76f)
                    )
                )
        )

        // Disco único: começa ao centro e desloca-se para a posição superior do HTML.
        Box(
            modifier = Modifier
                .offset(x = discX, y = discY)
                .size(discSize)
                .graphicsLayer {
                    rotationZ = if (playing && transition > 0.98f) elapsedMs / 44.444f else 0f
                }
                .clip(CircleShape)
                .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)), CircleShape)
                .background(Color(0xFF16131D)),
            contentAlignment = Alignment.Center
        ) {
            if (cover != null) {
                Image(
                    bitmap = cover,
                    contentDescription = "Capa da música",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.sweepGradient(
                                listOf(Color(0xFFFF4D6D), Color(0xFFFFB347), Color(0xFF7B2FF7), Color(0xFFFF4D6D))
                            )
                        )
                )
            }
            // Furo central e anéis subtis para que a capa pareça impressa num disco de vinil.
            Box(
                Modifier
                    .fillMaxSize(0.82f)
                    .border(1.dp, Color.White.copy(alpha = 0.15f), CircleShape)
            )
            Box(
                Modifier
                    .size(discSize * 0.105f)
                    .clip(CircleShape)
                    .background(Color(0xFF09090D))
                    .border(1.dp, Color.White.copy(alpha = 0.48f), CircleShape)
            )
        }

        // Título central da introdução; desaparece enquanto o cabeçalho aparece no topo.
        Column(
            modifier = Modifier
                .offset(y = h * 0.272f + w * 0.58f + w * 0.075f)
                .fillMaxWidth()
                .padding(horizontal = w * 0.06f)
                .alpha(1f - transition),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = title,
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = with(androidx.compose.ui.platform.LocalDensity.current) { (w * 0.075f).toSp() },
                textAlign = TextAlign.Center,
                lineHeight = with(androidx.compose.ui.platform.LocalDensity.current) { (w * 0.082f).toSp() }
            )
            Spacer(Modifier.height(w * 0.025f))
            Text(
                text = artist,
                color = Color.White.copy(alpha = 0.78f),
                fontSize = with(androidx.compose.ui.platform.LocalDensity.current) { (w * 0.043f).toSp() },
                textAlign = TextAlign.Center
            )
        }

        // Metadados na posição superior, tal como a composição de referência.
        Column(
            modifier = Modifier
                .offset(x = w * 0.45f, y = w * 0.21f)
                .width(w * 0.49f)
                .alpha(transition),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = title,
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = with(androidx.compose.ui.platform.LocalDensity.current) { (w * 0.082f).toSp() },
                lineHeight = with(androidx.compose.ui.platform.LocalDensity.current) { (w * 0.09f).toSp() }
            )
            Spacer(Modifier.height(w * 0.018f))
            Text(
                text = artist,
                color = Color.White.copy(alpha = 0.76f),
                fontSize = with(androidx.compose.ui.platform.LocalDensity.current) { (w * 0.041f).toSp() }
            )
            Spacer(Modifier.height(w * 0.035f))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.22f))
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(progress)
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                )
            }
        }

        val lyricLines = listOf(
            "A noite chama por nós",
            "E a cidade acende devagar",
            "Deixa a música levar",
            "Cada momento fica aqui",
            "Não quero parar agora",
            "Até o sol voltar a nascer"
        )
        Column(
            modifier = Modifier
                .offset(y = w * 0.58f)
                .fillMaxWidth()
                .height(h - w)
                .padding(horizontal = w * 0.07f)
                .alpha(transition),
            verticalArrangement = Arrangement.Center
        ) {
            lyricLines.forEachIndexed { index, line ->
                Text(
                    text = line,
                    color = when {
                        index == activeLyric -> Color.White
                        index < activeLyric -> Color.White.copy(alpha = 0.22f)
                        else -> Color.White.copy(alpha = 0.38f)
                    },
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = with(androidx.compose.ui.platform.LocalDensity.current) {
                        (w * if (index == activeLyric) 0.066f else 0.061f).toSp()
                    },
                    lineHeight = with(androidx.compose.ui.platform.LocalDensity.current) { (w * 0.073f).toSp() },
                    modifier = Modifier.padding(vertical = w * 0.018f)
                )
            }
        }

        if (elapsedMs < INTRO_MS) {
            Text(
                text = "INTRO · 1,0 s",
                color = Color.White.copy(alpha = 0.42f),
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 14.dp)
            )
        }
    }
}
