package com.fitfolio.core.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.ColorGroup
import com.fitfolio.core.ui.R
import com.fitfolio.core.ui.theme.FitFolioEditorialText
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.pressableScale

/**
 * Crisp perceptual ink swatch sample (`4.dp` radius) with hairline border so white/cream/black
 * remain distinct against warm alabaster and obsidian surfaces.
 */
@Composable
fun ColorDot(
    colorBucket: ColorBucket,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
) {
    val swatchShape = CircleShape
    Box(
        modifier = modifier
            .size(size)
            .clip(swatchShape)
            .background(Color(colorBucket.argbHex))
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f), swatchShape),
    )
}

/**
 * 1-tap `4.dp` architectural swatch selector representing one bucket in the 20-Color Fashion Vocabulary.
 */
@Composable
fun ColorSwatchChip(
    colorBucket: ColorBucket,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            FitFolioThemeTokens.semantic.studioCard
        },
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
        ),
        shadowElevation = if (selected) 1.dp else 0.dp,
        modifier = modifier
            .defaultMinSize(minHeight = 36.dp)
            .pressableScale(pressedScale = 0.95f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            ColorDot(colorBucket = colorBucket, size = 15.dp)
            Text(
                text = colorBucket.displayName(),
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
            )
            if (selected) {
                Icon(
                    painter = painterResource(R.drawable.ic_fitfolio_check),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

/**
 * 1-tap lighting override strip displaying the top-3 nearest CIELAB [ColorBucket] matches
 * (plus the currently selected color if picked from the full palette) and an "All 20" trigger.
 */
@Composable
fun Top3ColorOverrideBar(
    top3Candidates: List<ColorBucket>,
    selectedPrimary: ColorBucket,
    onSelectPrimary: (ColorBucket) -> Unit,
    onOpenFullPalette: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val chipsToShow = remember(top3Candidates, selectedPrimary) {
        val ordered = LinkedHashSet<ColorBucket>()
        ordered.add(selectedPrimary)
        top3Candidates.take(3).forEach { ordered.add(it) }
        if (ordered.isEmpty()) {
            ordered.addAll(listOf(ColorBucket.BLACK, ColorBucket.WHITE, ColorBucket.NAVY))
        }
        ordered.toList()
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Primary Color (1-tap override)",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            TextButton(onClick = onOpenFullPalette) {
                Icon(
                    painter = painterResource(R.drawable.ic_fitfolio_palette),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.size(4.dp))
                Text("All 20")
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            chipsToShow.forEach { bucket ->
                ColorSwatchChip(
                    colorBucket = bucket,
                    selected = bucket == selectedPrimary,
                    onClick = { onSelectPrimary(bucket) },
                )
            }
        }
    }
}

/**
 * Modal bottom sheet presenting all 20 [ColorBucket] entries grouped by fashion color role.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FullColorPaletteBottomSheet(
    title: String,
    selectedColor: ColorBucket?,
    allowClear: Boolean,
    onSelectColor: (ColorBucket?) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "20-COLOR VOCABULARY",
                        style = FitFolioEditorialText.eyebrow,
                        color = FitFolioThemeTokens.semantic.bronzeAccent,
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineMedium,
                    )
                }
                if (allowClear && selectedColor != null) {
                    OutlinedButton(
                        onClick = {
                            onSelectColor(null)
                            onDismiss()
                        },
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("Clear")
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            ColorGroup.entries.forEach { group ->
                val buckets = remember(group) {
                    ColorBucket.entries.filter { it.group == group }
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = group.displayName(),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        buckets.forEach { bucket ->
                            ColorSwatchChip(
                                colorBucket = bucket,
                                selected = bucket == selectedColor,
                                onClick = {
                                    onSelectColor(bucket)
                                    onDismiss()
                                },
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}
