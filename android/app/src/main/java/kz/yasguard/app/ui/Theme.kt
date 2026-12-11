package kz.yasguard.app.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Exact design tokens from PAUSE1.2.fig:
 * Soft lavender canvas (#F5F3FF) + deep indigo (#211E5B / #171640) + luminous yellow (#F5F887)
 * + lilac medallions (#DCD8FD) + editorial crimson (#842E2C) + deep emerald (#23604C).
 */
object PauseColors {
    val Bg = Color(0xFFF5F3FF)
    val Surface = Color(0xFFFFFFFF)
    val Navy = Color(0xFF211E5B)
    val Ink = Color(0xFF171640)
    val Muted = Color(0xFF524E70)
    val Indigo = Color(0xFF4134B0)
    val Yellow = Color(0xFFF5F887)
    val Lilac = Color(0xFFDCD8FD)
    val Border = Color(0xFFD9D5EE)
    val InputBorder = Color(0xFFA49CF4)
    val Danger = Color(0xFF842E2C)
    val Peach = Color(0xFFFFE3D9)
    val CoralMark = Color(0xFFFFAA94)
    val Safe = Color(0xFF23604C)
    val SealRing = Color(0xFF8577EA)
    val EngravingIndigo = Color(0xFFB8AEF1)
    val EngravingViolet = Color(0xFF7567DC)
    val EngravingDanger = Color(0xFFEA8B79)
    val EngravingSafe = Color(0xFF94C9AF)
}

private val PauseLightScheme = lightColorScheme(
    primary = PauseColors.Navy,
    onPrimary = Color.White,
    background = PauseColors.Bg,
    surface = PauseColors.Surface,
    onBackground = PauseColors.Ink,
    onSurface = PauseColors.Ink,
    error = PauseColors.Danger,
)

private val PauseTypography = Typography(
    headlineLarge = TextStyle(
        fontFamily = FontFamily.Serif,
        fontSize = 40.sp,
        lineHeight = 43.sp,
        fontWeight = FontWeight.Normal,
        color = PauseColors.Ink,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Serif,
        fontSize = 34.sp,
        lineHeight = 37.sp,
        fontWeight = FontWeight.Normal,
        color = PauseColors.Ink,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 18.sp,
        fontWeight = FontWeight.SemiBold,
        color = PauseColors.Ink,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 16.sp,
        lineHeight = 23.sp,
        color = PauseColors.Ink,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = PauseColors.Muted,
    ),
)

@Composable
fun PauseTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = PauseLightScheme,
        typography = PauseTypography,
        content = content,
    )
}

/** Squircle brand mark (#F5F887 on Home/Welcome, #FFAA94 on Live Call) with crisp #171640 pause bars. */
@Composable
fun PauseDotMark(
    size: Dp = 31.dp,
    cornerRadius: Dp = 12.dp,
    background: Color = PauseColors.Yellow,
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .background(background),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(size * 0.42f)) {
            val barW = this.size.width * 0.27f
            val barH = this.size.height
            val r = CornerRadius(2.dp.toPx(), 2.dp.toPx())
            drawRoundRect(
                color = PauseColors.Ink,
                topLeft = Offset(this.size.width * 0.12f, 0f),
                size = Size(barW, barH),
                cornerRadius = r,
            )
            drawRoundRect(
                color = PauseColors.Ink,
                topLeft = Offset(this.size.width * 0.61f, 0f),
                size = Size(barW, barH),
                cornerRadius = r,
            )
        }
    }
}

/** Calmly breathing luminous yellow pause seal with concentric violet rings on Home (01). */
@Composable
fun PauseHeroSeal(size: Dp = 118.dp) {
    val infinite = rememberInfiniteTransition(label = "pause_breath")
    val pulse by infinite.animateFloat(
        initialValue = 0.98f,
        targetValue = 1.045f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulse",
    )

    Canvas(modifier = Modifier.size(size)) {
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = this.size.minDimension / 2f
        drawCircle(
            color = PauseColors.SealRing,
            radius = r * 0.97f,
            center = center,
            style = Stroke(width = 1.dp.toPx()),
        )
        drawCircle(
            color = PauseColors.InputBorder,
            radius = r * 0.85f,
            center = center,
            style = Stroke(
                width = 1.2.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 8f), 0f),
            ),
        )
        drawCircle(color = PauseColors.Yellow, radius = r * 0.72f * pulse, center = center)
        drawCircle(
            color = PauseColors.SealRing,
            radius = r * 0.63f * pulse,
            center = center,
            style = Stroke(width = 1.dp.toPx()),
        )
        val barW = r * 0.14f * pulse
        val barH = r * 0.60f * pulse
        val topY = center.y - barH / 2f
        val barCorner = CornerRadius(3.dp.toPx(), 3.dp.toPx())
        drawRoundRect(
            color = PauseColors.Navy,
            topLeft = Offset(center.x - barW * 1.48f, topY),
            size = Size(barW, barH),
            cornerRadius = barCorner,
        )
        drawRoundRect(
            color = PauseColors.Navy,
            topLeft = Offset(center.x + barW * 0.48f, topY),
            size = Size(barW, barH),
            cornerRadius = barCorner,
        )
    }
}

/** Delicate concentric arc "Signal engraving" rendered behind top-right headers (PAUSE 1.2 signature). */
@Composable
fun SignalEngravingBackdrop(
    strokeColor: Color = PauseColors.EngravingIndigo,
    alpha: Float = 0.36f,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val center = Offset(size.width * 0.88f, size.height * 0.50f)
        val step = 15.dp.toPx()
        val strokeW = 1.dp.toPx()
        val c = strokeColor.copy(alpha = alpha)
        for (i in 1..6) {
            drawCircle(
                color = c,
                radius = step * i,
                center = center,
                style = Stroke(width = strokeW),
            )
        }
        drawCircle(color = c, radius = 3.5.dp.toPx(), center = center)
    }
}

/** Open editorial header wrapper with right-edge Signal engraving. */
@Composable
fun PauseHeroStage(
    engravingColor: Color = PauseColors.EngravingIndigo,
    engravingAlpha: Float = 0.36f,
    content: @Composable () -> Unit,
) {
    Box(modifier = Modifier.fillMaxWidth()) {
        SignalEngravingBackdrop(
            strokeColor = engravingColor,
            alpha = engravingAlpha,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .size(width = 156.dp, height = 164.dp),
        )
        Column(modifier = Modifier.fillMaxWidth()) {
            content()
        }
    }
}

/** IBM Plex Mono-style uppercase eyebrow label. */
@Composable
fun EyebrowText(text: String, color: Color = PauseColors.Indigo) {
    Text(
        text = text.uppercase(),
        fontFamily = FontFamily.Monospace,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 1.0.sp,
        color = color,
    )
}

/** Top-right rounded descriptor pill ("SCAM SAFETY" / "LIVE CALL GUARD"). */
@Composable
fun HeaderPillBadge(
    text: String,
    background: Color = PauseColors.Lilac,
    onClick: (() -> Unit)? = null,
) {
    val base = Modifier
        .clip(RoundedCornerShape(7.dp))
        .background(background)
    val mod = if (onClick != null) base.clickable(onClick = onClick) else base
    Box(modifier = mod.padding(horizontal = 10.dp, vertical = 6.dp)) {
        Text(
            text = text.uppercase(),
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.8.sp,
            color = PauseColors.Ink,
        )
    }
}

/** 37dp rounded squircle icon medallion (#DCD8FD, #FFE3D9, or #FFFFFF bordered). */
@Composable
fun IconMedallion(
    symbol: String,
    background: Color = PauseColors.Lilac,
    bordered: Boolean = false,
) {
    val shape = RoundedCornerShape(12.dp)
    val mod = Modifier
        .size(37.dp)
        .clip(shape)
        .background(background)
        .let { if (bordered) it.border(1.dp, PauseColors.Border, shape) else it }
    Box(modifier = mod, contentAlignment = Alignment.Center) {
        Text(
            text = symbol,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            color = PauseColors.Ink,
        )
    }
}

/** Deep indigo (#211E5B) rounded pill CTA with 38dp yellow (#F5F887) arrow medallion. */
@Composable
fun PausePrimaryButton(
    text: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.975f else 1f, tween(120), label = "btn_scale")
    val arrowShift by animateFloatAsState(if (pressed) 6f else 0f, tween(140), label = "arrow_shift")

    Button(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interaction,
        shape = RoundedCornerShape(17.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = PauseColors.Navy,
            contentColor = Color.White,
            disabledContainerColor = PauseColors.Navy.copy(alpha = 0.55f),
            disabledContentColor = Color.White.copy(alpha = 0.85f),
        ),
        contentPadding = PaddingValues(start = 18.dp, end = 10.dp, top = 0.dp, bottom = 0.dp),
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(PauseColors.Yellow)
                    .graphicsLayer { translationX = arrowShift },
                contentAlignment = Alignment.Center,
            ) {
                Text("→", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = PauseColors.Ink)
            }
        }
    }
}

/** White bordered (#D9D5EE) rounded pill CTA with 38dp lilac (#DCD8FD) arrow medallion. */
@Composable
fun PauseOutlineButton(
    text: String,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.975f else 1f, tween(120), label = "out_scale")
    val arrowShift by animateFloatAsState(if (pressed) 6f else 0f, tween(140), label = "out_arrow")

    OutlinedButton(
        onClick = onClick,
        interactionSource = interaction,
        shape = RoundedCornerShape(17.dp),
        border = BorderStroke(1.dp, PauseColors.Border),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = PauseColors.Surface,
            contentColor = PauseColors.Ink,
        ),
        contentPadding = PaddingValues(start = 18.dp, end = 10.dp, top = 0.dp, bottom = 0.dp),
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = PauseColors.Ink)
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(PauseColors.Lilac)
                    .graphicsLayer { translationX = arrowShift },
                contentAlignment = Alignment.Center,
            ) {
                Text("→", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = PauseColors.Ink)
            }
        }
    }
}

/** Hairline row with optional mono number tag ("01") or lilac icon medallion + indigo arrow. */
@Composable
fun PauseListRow(
    title: String,
    subtitle: String? = null,
    leadingTag: String? = null,
    leadingMedallion: String? = null,
    trailingText: String = "→",
    trailingColor: Color = PauseColors.Indigo,
    onClick: (() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed && onClick != null) 0.985f else 1f, tween(110), label = "row_scale")

    val rowBg = if (pressed && onClick != null) PauseColors.Indigo.copy(alpha = 0.06f) else Color.Transparent
    val mod = if (onClick != null) {
        Modifier
            .fillMaxWidth()
            .background(rowBg)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(vertical = 14.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
    } else {
        Modifier.fillMaxWidth().padding(vertical = 13.dp)
    }

    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = mod,
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f).padding(end = 10.dp),
                verticalAlignment = if (leadingMedallion != null) Alignment.CenterVertically else Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (leadingMedallion != null) {
                    IconMedallion(leadingMedallion)
                } else if (leadingTag != null) {
                    Text(
                        text = leadingTag,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = PauseColors.Danger,
                        modifier = Modifier.width(24.dp).padding(top = 2.dp),
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = PauseColors.Ink)
                    if (!subtitle.isNullOrBlank()) {
                        Text(subtitle, fontSize = 13.5.sp, color = PauseColors.Muted, lineHeight = 19.sp)
                    }
                }
            }
            if (trailingText.isNotEmpty()) {
                Text(trailingText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = trailingColor)
            }
        }
        HorizontalDivider(color = PauseColors.Border, thickness = 1.dp)
    }
}

/** Clean inline advice strip matching PAUSE 1.2 (open on canvas with leading symbol). */
@Composable
fun PauseInlineCallout(
    text: String,
    leadingSymbol: String = "✓",
    muted: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = leadingSymbol,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = PauseColors.Ink,
            modifier = Modifier.padding(top = 1.dp),
        )
        Text(
            text = text,
            fontSize = if (muted) 15.sp else 16.sp,
            fontWeight = if (muted) FontWeight.Normal else FontWeight.SemiBold,
            color = if (muted) PauseColors.Muted else PauseColors.Ink,
            lineHeight = 22.sp,
        )
    }
}
