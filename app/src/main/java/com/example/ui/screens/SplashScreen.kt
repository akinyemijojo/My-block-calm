package com.example.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R

@Composable
fun SplashScreen() {
    val iconScale = remember { Animatable(1f) }
    val contentAlpha = remember { Animatable(1f) }

    val bgColor = Color(0xFF090A0F)
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val mutedColor = Color(0xFF94A3B8)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("splash_screen_root")
    ) {
        // Subtle ambient architectural glow behind center logo
        Box(
            modifier = Modifier
                .size(260.dp)
                .align(Alignment.Center)
                .background(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            primaryColor.copy(alpha = 0.16f),
                            secondaryColor.copy(alpha = 0.05f),
                            Color.Transparent
                        )
                    )
                )
        )

        // Centered app icon logo (mirrors WhatsApp-style centered app mark)
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .alpha(contentAlpha.value)
                .scale(iconScale.value),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                modifier = Modifier.size(104.dp),
                shape = RoundedCornerShape(28.dp),
                shadowElevation = 14.dp,
                border = BorderStroke(1.5.dp, primaryColor.copy(alpha = 0.28f))
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_launcher_background),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Image(
                        painter = painterResource(id = R.drawable.ic_launcher_foreground),
                        contentDescription = stringResource(R.string.splash_icon_cd),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .scale(1.18f)
                    )
                }
            }
        }

        // Bottom "from AJO" footer (styled like WhatsApp's "from Meta")
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 36.dp)
                .alpha(contentAlpha.value)
                .testTag("splash_ajo_branding"),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = stringResource(R.string.splash_from_label),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 1.2.sp,
                color = mutedColor
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AjoStudioLogoMark(
                    primaryColor = primaryColor,
                    secondaryColor = secondaryColor,
                    description = stringResource(R.string.splash_ajo_logo_cd)
                )
                Text(
                    text = stringResource(R.string.splash_ajo_brand),
                    style = TextStyle(
                        brush = Brush.linearGradient(
                            colors = listOf(primaryColor, secondaryColor)
                        ),
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 3.2.sp
                    )
                )
            }
        }
    }
}

@Composable
private fun AjoStudioLogoMark(
    primaryColor: Color,
    secondaryColor: Color,
    description: String,
    modifier: Modifier = Modifier
) {
    Canvas(
        modifier = modifier
            .size(28.dp)
            .semantics { contentDescription = description }
    ) {
        val w = size.width
        val h = size.height
        val strokeWidth = w * 0.11f
        val gradientBrush = Brush.linearGradient(
            colors = listOf(primaryColor, secondaryColor),
            start = Offset(0f, 0f),
            end = Offset(w, h)
        )

        // Outer architectural diamond/hex shield
        val outerPath = Path().apply {
            moveTo(w * 0.50f, h * 0.06f)
            lineTo(w * 0.90f, h * 0.28f)
            lineTo(w * 0.90f, h * 0.72f)
            lineTo(w * 0.50f, h * 0.94f)
            lineTo(w * 0.10f, h * 0.72f)
            lineTo(w * 0.10f, h * 0.28f)
            close()
        }
        drawPath(
            path = outerPath,
            brush = gradientBrush,
            style = Stroke(
                width = strokeWidth,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )

        // Precision A-apex + crossbar engineering monogram inside
        val apexPath = Path().apply {
            moveTo(w * 0.30f, h * 0.68f)
            lineTo(w * 0.50f, h * 0.26f)
            lineTo(w * 0.70f, h * 0.68f)
        }
        drawPath(
            path = apexPath,
            brush = gradientBrush,
            style = Stroke(
                width = strokeWidth,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )

        drawLine(
            brush = gradientBrush,
            start = Offset(w * 0.38f, h * 0.55f),
            end = Offset(w * 0.62f, h * 0.55f),
            strokeWidth = strokeWidth * 0.85f,
            cap = StrokeCap.Round
        )
    }
}
