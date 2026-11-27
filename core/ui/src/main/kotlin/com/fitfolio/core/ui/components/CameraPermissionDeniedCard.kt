package com.fitfolio.core.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.fitfolio.core.ui.R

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
    ElevatedCard(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_fitfolio_camera),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                )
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
                modifier = Modifier.fillMaxWidth(),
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
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (isPermanentlyDenied) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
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
