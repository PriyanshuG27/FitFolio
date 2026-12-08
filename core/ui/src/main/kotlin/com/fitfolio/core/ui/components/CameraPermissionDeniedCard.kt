package com.fitfolio.core.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.fitfolio.core.ui.R
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.pressableScale

/**
 * Clean camera permission denied-state UX offering zero-permission System Photo Picker
 * import alongside camera permission retry or App Settings navigation.
 */
@Composable
fun CameraPermissionDeniedCard(
    isPermanentlyDenied: Boolean,
    onRequestPermissionAgain: () -> Unit,
    onPickFromGallery: () -> Unit,
    onOpenAppSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = FitFolioThemeTokens.semantic
    EditorialSection(
        modifier = modifier,
        containerColor = semantic.studioCard,
        showTopDivider = true,
        showBottomDivider = true,
        contentPadding = PaddingValues(20.dp),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = semantic.cutoutStage,
                    border = BorderStroke(1.dp, semantic.cutoutBorder),
                    shadowElevation = 0.dp,
                    modifier = Modifier.size(44.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(R.drawable.ic_fitfolio_camera),
                            contentDescription = null,
                            tint = semantic.bronzeAccent,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Text(
                    text = if (isPermanentlyDenied) {
                        "Camera access is turned off"
                    } else {
                        "Camera is optional"
                    },
                    style = MaterialTheme.typography.titleMedium,
                )
            }

            Text(
                text = if (isPermanentlyDenied) {
                    "You can import wardrobe flat-lays right now with the Android Photo Picker (no gallery permission required), or enable Camera in App Settings for live capture."
                } else {
                    "FitFolio only uses the camera when you snap a garment live. You can also batch-import photos directly via Android Photo Picker without granting storage access."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Button(
                onClick = onPickFromGallery,
                shape = RoundedCornerShape(4.dp),
                elevation = ButtonDefaults.buttonElevation(
                    defaultElevation = 0.dp,
                    pressedElevation = 0.dp,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .pressableScale(),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_fitfolio_photo_library),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Import via Photo Picker")
            }

            OutlinedButton(
                onClick = if (isPermanentlyDenied) onOpenAppSettings else onRequestPermissionAgain,
                shape = RoundedCornerShape(4.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .pressableScale(),
            ) {
                if (isPermanentlyDenied) {
                    Icon(
                        painter = painterResource(R.drawable.ic_fitfolio_settings),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Open App Settings")
                } else {
                    Icon(
                        painter = painterResource(R.drawable.ic_fitfolio_camera),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Allow Camera")
                }
            }
        }
    }
}

/**
 * Opens this app's Android system details screen so the user can manually re-enable Camera.
 */
fun openAppSettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null),
    ).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(intent)
}
