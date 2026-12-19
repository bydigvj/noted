package com.briefradar.app.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Flat matte Nothing OS modular card:
 * - Zero glow, zero drop shadow, razor-thin 1.dp solid border
 * - 22.dp corner radius by default
 */
@Composable
fun Modifier.nothingCard(
    cornerRadius: Dp = 22.dp,
    backgroundColor: Color = NothingTheme.colors.card,
    borderColor: Color = NothingTheme.colors.border
): Modifier {
    val shape = RoundedCornerShape(cornerRadius)
    return this
        .clip(shape)
        .background(backgroundColor, shape)
        .border(width = 1.dp, color = borderColor, shape = shape)
}

@Composable
fun Modifier.nothingPill(
    backgroundColor: Color = NothingTheme.colors.innerControl,
    borderColor: Color? = null
): Modifier {
    val shape = RoundedCornerShape(50)
    return this
        .clip(shape)
        .background(backgroundColor, shape)
        .then(
            if (borderColor != null) Modifier.border(1.dp, borderColor, shape)
            else Modifier
        )
}

/**
 * Group opacity modifier using Offscreen compositing so overlapping badges,
 * icons, and nested surfaces fade cleanly as one unified layer.
 */
fun Modifier.nothingGroupOpacity(alpha: Float): Modifier =
    this.graphicsLayer {
        compositingStrategy = CompositingStrategy.Offscreen
        this.alpha = alpha
    }

/**
 * Single-line non-wrapping pill button enforcing zero text wrap on narrow screens.
 */
@Composable
fun NothingPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    backgroundColor: Color = NothingTheme.colors.innerControl,
    textColor: Color = NothingTheme.colors.textPrimary,
    borderColor: Color? = null,
    fontWeight: FontWeight = FontWeight.Medium,
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 9.dp)
) {
    Box(
        modifier = modifier
            .nothingPill(backgroundColor = backgroundColor, borderColor = borderColor)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(contentPadding),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = fontWeight,
            color = textColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Segmented dotted/block progress indicator inspired by Nothing OS widgets.
 */
@Composable
fun NothingSegmentedProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    segments: Int = 12,
    activeColor: Color = NothingTheme.colors.textPrimary,
    trackColor: Color = NothingTheme.colors.innerControl
) {
    val clamped = progress.coerceIn(0f, 1f)
    val filledCount = (clamped * segments).toInt().let {
        if (clamped > 0f && it == 0) 1 else it
    }
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        repeat(segments) { idx ->
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(6.dp)
                    .clip(RoundedCornerShape(50))
                    .background(if (idx < filledCount) activeColor else trackColor)
            )
        }
    }
}
