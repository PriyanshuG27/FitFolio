package com.fitfolio

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import com.fitfolio.widget.FitFolioWidgetReceiver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FitFolioAppPhase3Test {

    @Test
    fun manifestPrivacyFlagsAndGlanceWidgetReceiverAreConfiguredSafely() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pm = context.packageManager
        val appInfo = pm.getApplicationInfo(context.packageName, 0)
        assertEquals(0, appInfo.flags and android.content.pm.ApplicationInfo.FLAG_ALLOW_BACKUP)

        val packageInfo = pm.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS or PackageManager.GET_RECEIVERS,
        )
        val permissions = packageInfo.requestedPermissions?.toSet().orEmpty()
        assertFalse(permissions.contains(android.Manifest.permission.READ_MEDIA_IMAGES))
        assertFalse(permissions.contains(android.Manifest.permission.ACCESS_FINE_LOCATION))
        assertFalse(permissions.contains(android.Manifest.permission.RECORD_AUDIO))

        val receiverComponent = ComponentName(context, FitFolioWidgetReceiver::class.java)
        val receiverInfo = pm.getReceiverInfo(receiverComponent, PackageManager.GET_META_DATA)
        assertTrue(receiverInfo.exported)
        assertTrue(receiverInfo.metaData?.containsKey(AppWidgetManager.META_DATA_APPWIDGET_PROVIDER) == true)

        val updateResolve = pm.queryBroadcastReceivers(
            Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE).setPackage(context.packageName),
            0,
        )
        assertTrue(updateResolve.any { it.activityInfo.name == FitFolioWidgetReceiver::class.java.name })
    }
}
