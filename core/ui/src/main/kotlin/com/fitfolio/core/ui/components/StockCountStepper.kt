package com.fitfolio.core.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.fitfolio.core.ui.R
import com.fitfolio.core.ui.theme.AtelierHaptics
import com.fitfolio.core.ui.theme.EditorialRollingCounter
import com.fitfolio.core.ui.theme.FitFolioEditorialText
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.pressableScale

/**
 * Stepper for multi-pack staple stock count (e.g., 4x identical black crewneck tees),
 * clamped strictly to `[min, max]` (`1..10`).
 */
@Composable
fun StockCountStepper(
    stockCount: Int,
    onStockCountChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    min: Int = 1,
    max: Int = 10,
    wearLimit: Int = 1,
) {
    val clamped = stockCount.coerceIn(min, max)
    val semantic = FitFolioThemeTokens.semantic
    val view = LocalView.current
    AtelierStudioCard(
        modifier = modifier,
        containerColor = semantic.studioCard,
        cornerRadius = 18.dp,
        shadowElevation = 1.dp,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "Multi-pack stock count",
                    style = MaterialTheme.typography.titleSmall,
                )
                val rotationText = when {
                    wearLimit <= 0 -> "Unlimited clean wears"
                    clamped == 1 -> "1 item · $wearLimit clean wear${if (wearLimit == 1) "" else "s"} before wash"
                    else -> "${clamped}x duplicates · ${clamped * wearLimit} clean wears before laundry"
                }
                Text(
                    text = rotationText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(
                    onClick = {
                        val next = (clamped - 1).coerceIn(min, max)
                        if (next == min) AtelierHaptics.confirm(view) else AtelierHaptics.segmentTick(view)
                        onStockCountChange(next)
                    },
                    enabled = clamped > min,
                    shape = CircleShape,
                    color = semantic.cutoutStage,
                    border = BorderStroke(1.dp, semantic.cutoutBorder),
                    shadowElevation = 0.dp,
                    modifier = Modifier
                        .size(38.dp)
                        .pressableScale(enabled = clamped > min, pressedScale = 0.9f),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = "-",
                            style = MaterialTheme.typography.titleMedium,
                            color = if (clamped > min) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                            },
                        )
                    }
                }
                EditorialRollingCounter(
                    value = clamped,
                    suffix = "x",
                    style = FitFolioEditorialText.tabularSpec,
                    modifier = Modifier.widthIn(min = 36.dp),
                )
                Surface(
                    onClick = {
                        val next = (clamped + 1).coerceIn(min, max)
                        if (next == max) AtelierHaptics.confirm(view) else AtelierHaptics.segmentTick(view)
                        onStockCountChange(next)
                    },
                    enabled = clamped < max,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    shadowElevation = 1.dp,
                    modifier = Modifier
                        .size(38.dp)
                        .pressableScale(enabled = clamped < max, pressedScale = 0.9f),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_fitfolio_plus),
                            contentDescription = "Increase stock count",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}
