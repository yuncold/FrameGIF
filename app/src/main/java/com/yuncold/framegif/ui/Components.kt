// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yuncold.framegif.R
import kotlinx.coroutines.delay

@Composable
internal fun PageHeading(title: String, settings: SettingsTrigger, brand: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (brand) {
            Surface(Modifier.size(42.dp), shape = RoundedCornerShape(14.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Image(painterResource(R.drawable.ic_launcher_background), null, Modifier.size(42.dp))
                    Image(
                        painterResource(R.drawable.ic_launcher_foreground), null,
                        Modifier.size(42.dp).graphicsLayer { scaleX = 1.42f; scaleY = 1.42f },
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
        }
        Text(
            title, Modifier.weight(1f).semantics { heading() }, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = if (brand) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineMedium,
        )
        SettingsButton(settings)
    }
}

@Composable
private fun SettingsButton(settings: SettingsTrigger) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.height(48.dp).padding(horizontal = 4.dp), contentAlignment = Alignment.CenterEnd) {
        Surface(
            onClick = settings::open,
            shape = RoundedCornerShape(50),
            color = colors.secondaryContainer,
            contentColor = colors.onSecondaryContainer,
            modifier = Modifier.size(40.dp)
                .onGloballyPositioned { button ->
                    settings.centerInRoot = button.localToRoot(Offset(button.size.width / 2f, button.size.height / 2f))
                },
        ) {
            Box(
                Modifier.clearAndSetSemantics { contentDescription = "设置" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Default.Settings, null,
                    Modifier.size(24.dp),
                )
            }
        }
    }
}

@Composable
internal fun SectionTitle(title: String, action: String? = null, onClick: () -> Unit = {}) {
    BoxWithConstraints(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
        if (action != null && maxWidth < 244.dp * LocalDensity.current.fontScale) {
            Column {
                Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = onClick) { Text(action) }
            }
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f).semantics { heading() }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge)
                if (action != null) TextButton(onClick = onClick) { Text(action, textAlign = TextAlign.Center) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun Busy(modifier: Modifier = Modifier) {
    LoadingIndicator(modifier = modifier.size(40.dp))
}

@Composable
internal fun BlankSlate(title: String, description: String, create: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 30.dp, horizontal = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FrameArt(Modifier.width(170.dp))
        Text(title, textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineSmall)
        Text(
            description, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        ActionButton(onClick = create, modifier = Modifier.heightIn(min = 52.dp)) { Text("去创作") }
    }
}

private val Pop = CubicBezierEasing(.22f, 1.46f, .45f, 1f)

internal class FramePose(private val time: Float) {
    private fun phase(start: Float, span: Float) = ((time - start) / span).coerceIn(0f, 1f)
    val front = Settle.transform(phase(0f, .48f))
    val left = Pop.transform(phase(.08f, .58f))
    val right = Pop.transform(phase(.16f, .56f))
    val play = Pop.transform(phase(.27f, .45f))
    val sparkle = Pop.transform(phase(.43f, .44f))
    val smallSpark = Pop.transform(phase(.53f, .45f))
}

/** Choreograph the frame stack, play button and sparks on one finite clock. */
@Composable
internal fun FrameArt(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val palette = remember(colors) { FramePalette(colors) }
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        reveal.animateTo(1f, tween(820, easing = LinearEasing))
    }
    Canvas(modifier.aspectRatio(260f / 146f)) {
        val factor = size.width / 260f
        with(FramePose(reveal.value)) {
            scale(factor, factor, Offset.Zero) {
                if (!palette.light) {
                    drawCircle(colors.tertiaryContainer, 34f * left, Offset(84f - 18f * left, 70f))
                    drawCircle(colors.secondaryContainer, 46f * right, Offset(162f + 22f * right, 88f))
                }
                rotate(-18f * left, Offset(126f, 93f)) {
                    drawRoundRect(
                        palette.leftSheet, Offset(69f - 20f * left, 35f), Size(118f, 82f), CornerRadius(21f),
                    )
                }
                rotate(14f * right, Offset(129f, 84f)) {
                    drawRoundRect(
                        palette.rightSheet, Offset(69f + 16f * right, 29f), Size(113f, 88f), CornerRadius(21f),
                    )
                }
                rotate(7f - 10.5f * front, Offset(124f, 74f)) {
                    drawRoundRect(palette.border, Offset(61f, 29f), Size(131f, 92f), CornerRadius(24f))
                    drawRoundRect(palette.face, Offset(67f, 35f), Size(119f, 80f), CornerRadius(19f))
                    val center = Offset(126.5f, 75f)
                    if (play > 0f) scale(play, play, center) {
                        drawCircle(palette.disc, if (palette.light) 24f else 21f, center)
                        rotate(28f * (play - 1f), center) {
                            drawPath(
                                Path().apply {
                                    moveTo(-6f, -9f)
                                    quadraticTo(-6f, -12f, -3f, -10f)
                                    lineTo(11f, -2f)
                                    quadraticTo(14f, 0f, 11f, 2f)
                                    lineTo(-3f, 10f)
                                    quadraticTo(-6f, 12f, -6f, 9f)
                                    close()
                                    translate(center)
                                },
                                palette.arrow,
                            )
                        }
                    }
                }
                rotate(70f * sparkle, Offset(198f, 28f)) {
                    drawSpark(198f, 28f, 19f * sparkle, colors.secondary)
                }
                drawSpark(34f, 103f, 12f * smallSpark, colors.tertiary)
                drawCircle(colors.secondary, 4f * sparkle, Offset(206f + 18f * sparkle, 50f), style = Stroke(3f))
                drawCircle(colors.tertiary, 3.5f * sparkle, Offset(42f, 38f - 17f * sparkle))
            }
        }
    }
}

private fun DrawScope.drawSpark(x: Float, y: Float, radius: Float, color: Color) {
    translate(x, y) {
        val d = radius * .16f
        val r = radius
        drawPath(
            Path().apply {
                moveTo(0f, -r)
                cubicTo(d, -d, d, -d, r, 0f)
                cubicTo(d, d, d, d, 0f, r)
                cubicTo(-d, d, -d, d, -r, 0f)
                cubicTo(-d, -d, -d, -d, 0f, -r)
                close()
            },
            color,
        )
    }
}
