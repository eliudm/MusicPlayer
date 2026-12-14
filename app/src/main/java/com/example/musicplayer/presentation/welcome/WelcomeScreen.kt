package com.example.musicplayer.presentation.welcome

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.Image
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.musicplayer.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun WelcomeScreen(onFinished: () -> Unit) {
    // The disc starts exactly where the system splash left it (same size, screen center),
    // so the handoff is seamless; everything else animates in around it.
    val glowAlpha    = remember { Animatable(0f) }
    val titleAlpha   = remember { Animatable(0f) }
    val taglineAlpha = remember { Animatable(0f) }
    val noteAlpha    = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        // Glow and pulse ring fade in around the disc
        launch { glowAlpha.animateTo(1f, tween(400)) }
        delay(300)
        // Title fades in
        launch { titleAlpha.animateTo(1f, tween(500, easing = FastOutSlowInEasing)) }
        delay(500)
        // Tagline fades in
        launch { taglineAlpha.animateTo(1f, tween(500, easing = FastOutSlowInEasing)) }
        delay(300)
        // Note particles fade in
        launch { noteAlpha.animateTo(1f, tween(400)) }
        // Hold, then exit
        delay(1800)
        onFinished()
    }

    // Infinite pulse ring around the icon (0 → 1, mapped to a radius in dp when drawn)
    val pulse = rememberInfiniteTransition(label = "pulse")
    val pulseProgress by pulse.animateFloat(
        initialValue = 0f,
        targetValue  = 1f,
        animationSpec = infiniteRepeatable(tween(1200, easing = LinearEasing), RepeatMode.Restart),
        label = "pulseProgress"
    )
    val pulseAlpha by pulse.animateFloat(
        initialValue = 0.6f,
        targetValue  = 0f,
        animationSpec = infiniteRepeatable(tween(1200, easing = LinearEasing), RepeatMode.Restart),
        label = "pulseAlpha"
    )

    // Floating note rotation
    val noteRotation by pulse.animateFloat(
        initialValue = 0f,
        targetValue  = 360f,
        animationSpec = infiniteRepeatable(tween(8000, easing = LinearEasing), RepeatMode.Restart),
        label = "noteRotation"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                // Same gradient as the launcher icon background
                Brush.linearGradient(listOf(IconOrange, IconPink))
            ),
        contentAlignment = Alignment.Center
    ) {
        // App icon, with notes, pulse ring and glow all centered on the disc
        Box(modifier = Modifier.size(320.dp), contentAlignment = Alignment.Center) {
            // Floating music notes orbiting the icon
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(noteAlpha.value)
            ) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val orbitR = size.width * 0.44f
                val unit = 1.dp.toPx()
                val notePositions = listOf(0f, 72f, 144f, 216f, 288f)
                notePositions.forEachIndexed { i, base ->
                    val angle = Math.toRadians((base + noteRotation).toDouble())
                    val nx = cx + orbitR * cos(angle).toFloat()
                    val ny = cy + orbitR * sin(angle).toFloat()
                    val noteScale = (if (i % 2 == 0) 1f else 0.65f) * unit
                    drawCircle(
                        color = VinylBlack.copy(alpha = 0.45f),
                        radius = 5f * noteScale,
                        center = Offset(nx, ny)
                    )
                    // simple note stem
                    drawLine(
                        color = VinylBlack.copy(alpha = 0.45f),
                        start = Offset(nx + 4.5f * noteScale, ny - 13f * noteScale),
                        end   = Offset(nx + 4.5f * noteScale, ny),
                        strokeWidth = 2f * noteScale,
                        cap = StrokeCap.Round
                    )
                }
            }

            // Pulse ring: grows outward from the disc edge (disc radius = 80dp)
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(
                    color = Color.White.copy(alpha = pulseAlpha * glowAlpha.value),
                    radius = (82 + 50 * pulseProgress).dp.toPx(),
                    center = Offset(size.width / 2f, size.height / 2f),
                    style = Stroke(width = 2.dp.toPx())
                )
            }

            // Glowing circle behind icon
            Canvas(
                modifier = Modifier
                    .size(250.dp)
                    .alpha(glowAlpha.value)
            ) {
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(LabelYellow.copy(alpha = 0.45f), Color.Transparent),
                        center = Offset(size.width / 2f, size.height / 2f),
                        radius = size.width / 2f
                    )
                )
            }
            // Launcher icon foreground at the system splash size (288dp → 160dp disc)
            Image(
                painter = painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = null,
                modifier = Modifier.size(288.dp)
            )
        }

        // Name and tagline sit below the disc without moving it off center
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.offset(y = 170.dp)
        ) {
            // App name
            Text(
                text = "Music Player",
                fontSize = 34.sp,
                fontWeight = FontWeight.ExtraBold,
                color = VinylBlack,
                letterSpacing = 1.sp,
                modifier = Modifier.alpha(titleAlpha.value)
            )

            Spacer(Modifier.height(10.dp))

            // Tagline
            Text(
                text = "Your music · Your world",
                style = MaterialTheme.typography.bodyLarge,
                color = VinylBlack.copy(alpha = 0.75f),
                textAlign = TextAlign.Center,
                letterSpacing = 0.5.sp,
                modifier = Modifier
                    .alpha(taglineAlpha.value)
                    .padding(horizontal = 32.dp)
            )
        }
    }
}

// Colors from the launcher icon
private val IconOrange  = Color(0xFFFFB347)
private val IconPink    = Color(0xFFFF5F6D)
private val VinylBlack  = Color(0xFF141414)
private val LabelYellow = Color(0xFFFFC93C)
