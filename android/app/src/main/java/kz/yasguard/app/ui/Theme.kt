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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
 * Exact editorial design tokens from PAUSE.fig:
 * Warm cream paper + deep forest green + warm coral + soft sage + calm tactile motion.
 */
object PauseColors {
    val Paper = Color(0xFFF8F3E7)
    val PaperSubtle = Color(0xFFF2ECDE)
    val PaperInput = Color(0xFFFCF9F2)
    val Forest = Color(0xFF192F25)
    val Coral = Color(0xFFFF7F5C)
    val CoralDark = Color(0xFFC95334)
    val Sage = Color(0xFFD9E6DA)
    val Muted = Color(0xFF666D64)
    val Line = Color(0xFFD4CEC0)
}

private val PauseLightScheme = lightColorScheme(
    primary = PauseColors.Forest,
    onPrimary = PauseColors.Paper,
    background = PauseColors.Paper,
    surface = PauseColors.PaperInput,
    onBackground = PauseColors.Forest,
    onSurface = PauseColors.Forest,
    error = PauseColors.Coral,
)

private val PauseTypography = Typography(
    headlineLarge = TextStyle(
        fontFamily = FontFamily.Serif,
        fontSize = 36.sp,
        lineHeight = 40.sp,
        fontWeight = FontWeight.Bold,
        color = PauseColors.Forest,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Serif,
        fontSize = 30.sp,
        lineHeight = 34.sp,
        fontWeight = FontWeight.Bold,
        color = PauseColors.Forest,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 18.sp,
        fontWeight = FontWeight.SemiBold,
        color = PauseColors.Forest,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 16.sp,
        lineHeight = 23.sp,
        color = PauseColors.Forest,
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

/** Small coral circle with crisp dark pause bars used next to the "Pause." wordmark. */
@Composable
fun PauseDotMark(size: Dp = 24.dp) {
    Box(
        modifier = Modifier
            .size(size)
            .background(PauseColors.Coral, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(size * 0.44f)) {
            val barW = this.size.width * 0.28f
            val barH = this.size.height
            drawRect(PauseColors.Forest, topLeft = Offset(this.size.width * 0.12f, 0f), size = Size(barW, barH))
            drawRect(PauseColors.Forest, topLeft = Offset(this.size.width * 0.60f, 0f), size = Size(barW, barH))
        }
    }
}

/** Calmly breathing coral pause seal inside the Home "Take a breath." hero poster. */
@Composable
fun PauseHeroSeal(size: Dp = 88.dp) {
    val infinite = rememberInfiniteTransition(label = "pause_breath")
    val pulse by infinite.animateFloat(
        initialValue = 0.98f,
        targetValue = 1.05f,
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
            color = PauseColors.Paper.copy(alpha = 0.24f),
            radius = r * 0.96f,
            center = center,
            style = Stroke(width = 1.2.dp.toPx()),
        )
        drawCircle(
            color = PauseColors.Coral.copy(alpha = 0.58f),
            radius = r * 0.82f,
            center = center,
            style = Stroke(
                width = 1.2.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 8f), 0f),
            ),
        )
        drawCircle(color = PauseColors.Coral, radius = r * 0.62f * pulse, center = center)
        val barW = r * 0.14f * pulse
        val barH = r * 0.54f * pulse
        val topY = center.y - barH / 2f
        drawRect(PauseColors.Forest, Offset(center.x - barW * 1.45f, topY), Size(barW, barH))
        drawRect(PauseColors.Forest, Offset(center.x + barW * 0.45f, topY), Size(barW, barH))
    }
}

@Composable
fun EyebrowText(text: String, color: Color = PauseColors.Muted) {
    Text(
        text = text.uppercase(),
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.3.sp,
        color = color,
    )
}

/** Flat deep forest green primary CTA with tactile press scale and arrow glide. */
@Composable
fun PausePrimaryButton(
    text: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.975f else 1f, tween(120), label = "btn_scale")
    val arrowShift by animateFloatAsState(if (pressed) 10f else 0f, tween(140), label = "arrow_shift")

    Button(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interaction,
        shape = RoundedCornerShape(0.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = PauseColors.Forest,
            contentColor = PauseColors.Paper,
        ),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { scaleX = scale; scaleY = scale },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text("→", fontSize = 17.sp, modifier = Modifier.graphicsLayer { translationX = arrowShift })
        }
    }
}

/** Sharp hairline-bordered outline button with tactile press feedback. */
@Composable
fun PauseOutlineButton(
    text: String,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.975f else 1f, tween(120), label = "out_scale")
    val arrowShift by animateFloatAsState(if (pressed) 10f else 0f, tween(140), label = "out_arrow")

    OutlinedButton(
        onClick = onClick,
        interactionSource = interaction,
        shape = RoundedCornerShape(0.dp),
        border = BorderStroke(1.dp, PauseColors.Forest),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = PauseColors.Forest),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 15.dp),
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { scaleX = scale; scaleY = scale },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text("→", fontSize = 16.sp, modifier = Modifier.graphicsLayer { translationX = arrowShift })
        }
    }
}

/** Hairline editorial row with gentle tactile press feedback. */
@Composable
fun PauseListRow(
    title: String,
    subtitle: String? = null,
    leadingTag: String? = null,
    trailingText: String = "→",
    trailingColor: Color = PauseColors.Forest,
    onClick: (() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed && onClick != null) 0.985f else 1f, tween(110), label = "row_scale")

    val rowBg = if (pressed && onClick != null) PauseColors.Forest.copy(alpha = 0.06f) else Color.Transparent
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
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (leadingTag != null) {
                    Text(
                        text = leadingTag,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = PauseColors.CoralDark,
                        modifier = Modifier.width(24.dp).padding(top = 2.dp),
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = PauseColors.Forest)
                    if (!subtitle.isNullOrBlank()) {
                        Text(subtitle, fontSize = 13.sp, color = PauseColors.Muted, lineHeight = 18.sp)
                    }
                }
            }
            if (trailingText.isNotEmpty()) {
                Text(trailingText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = trailingColor)
            }
        }
        HorizontalDivider(color = PauseColors.Line, thickness = 1.dp)
    }
}

/** Soft sage advice callout block. */
@Composable
fun PauseSageCallout(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(PauseColors.Sage)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Text(
            text = text,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = PauseColors.Forest,
            lineHeight = 20.sp,
        )
    }
}
