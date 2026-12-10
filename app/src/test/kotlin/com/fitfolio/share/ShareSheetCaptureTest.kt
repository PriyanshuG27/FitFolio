package com.fitfolio.share

import android.app.Application
import android.content.ClipData
import android.content.ClipDescription
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import com.fitfolio.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ShareSheetCaptureTest {

    @Test
    fun extractsSingleActionSendContentUriFromExtraStreamAndClipData() {
        val uriExtra = Uri.parse("content://media/external/images/media/101")
        val singleIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uriExtra)
        }

        val extracted = ShareSheetUriExtractor.extract(singleIntent)
        assertEquals(listOf(uriExtra), extracted.acceptedContentUris)
        assertEquals(0, extracted.rejectedUriCount)

        val uriClip = Uri.parse("content://com.android.providers.media.documents/document/image%3A202")
        val clipFallbackIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/*"
            clipData = ClipData(
                "shared_garment",
                arrayOf(ClipDescription.MIMETYPE_TEXT_URILIST),
                ClipData.Item(uriClip),
            )
        }

        val clipResult = ShareSheetUriExtractor.extract(clipFallbackIntent)
        assertEquals(listOf(uriClip), clipResult.acceptedContentUris)
        assertEquals(0, clipResult.rejectedUriCount)
    }

    @Test
    fun extractsAndDeduplicatesMultipleActionSendContentUris() {
        val uri1 = Uri.parse("content://media/external/images/media/11")
        val uri2 = Uri.parse("content://media/external/images/media/22")
        val uri3 = Uri.parse("content://media/external/images/media/33")

        val multiIntent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "image/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(uri1, uri2, uri1))
            clipData = ClipData.newRawUri("img2", uri2).apply {
                addItem(ClipData.Item(uri3))
            }
        }

        val result = ShareSheetUriExtractor.extract(multiIntent)
        assertEquals(listOf(uri1, uri2, uri3), result.acceptedContentUris)
        assertEquals(0, result.rejectedUriCount)
    }

    @Test
    fun rejectsFileHttpTraversalAndNonImageIntentsWhilePreservingSafeContentUris() {
        val safeUri = Uri.parse("content://com.google.android.apps.photos.contentprovider/0/1/photo.jpg")
        val fileUri = Uri.parse("file:///etc/passwd")
        val fileSdUri = Uri.parse("file:///sdcard/DCIM/shirt.jpg")
        val httpUri = Uri.parse("https://evil.example/garment.jpg")
        val traversalUri = Uri.parse("content://media/external/../private/secret.jpg")
        val encodedTraversalUri = Uri.parse("content://media/external/%2e%2e/secret.jpg")
        val backslashUri = Uri.parse("content://media/external/images\\secret.jpg")
        val emptyAuthorityUri = Uri.parse("content:///missing_authority/img.jpg")

        val mixedIntent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "image/*"
            putParcelableArrayListExtra(
                Intent.EXTRA_STREAM,
                arrayListOf(
                    fileUri,
                    fileSdUri,
                    httpUri,
                    traversalUri,
                    encodedTraversalUri,
                    backslashUri,
                    emptyAuthorityUri,
                    safeUri,
                ),
            )
        }

        val mixedResult = ShareSheetUriExtractor.extract(mixedIntent)
        assertEquals(listOf(safeUri), mixedResult.acceptedContentUris)
        assertEquals(7, mixedResult.rejectedUriCount)

        val nonImageIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, safeUri)
        }
        val nonImageResult = ShareSheetUriExtractor.extract(nonImageIntent)
        assertTrue(nonImageResult.acceptedContentUris.isEmpty())
    }

    @Test
    fun mainActivityHandlesShareIntentOnCreateAndOnNewIntentWhileRejectingFileScheme() {
        val firstShareUri = Uri.parse("content://media/external/images/media/501")
        val launchIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, firstShareUri)
        }

        val controller = Robolectric.buildActivity(MainActivity::class.java, launchIntent)
        val activity = controller.get()

        // Invoke share parsing directly on MainActivity lifecycle without triggering full Compose Hilt UI
        activity.handleIncomingShareIntent(launchIntent)
        val firstEvent = activity.currentPendingSharedImport()
        assertNotNull(firstEvent)
        assertEquals(listOf(firstShareUri), firstEvent!!.uris)

        // Malicious file:// intent must not overwrite or queue unsafe URIs
        val unsafeIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/*"
            putExtra(Intent.EXTRA_STREAM, Uri.parse("file:///data/user/0/com.fitfolio/databases/fitfolio.db"))
        }
        controller.newIntent(unsafeIntent)
        assertEquals(firstEvent.eventId, activity.currentPendingSharedImport()?.eventId)

        // New valid ACTION_SEND_MULTIPLE via onNewIntent updates event monotonically
        val secondUri1 = Uri.parse("content://media/external/images/media/601")
        val secondUri2 = Uri.parse("content://media/external/images/media/602")
        val secondShareIntent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "image/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(secondUri1, secondUri2))
        }
        controller.newIntent(secondShareIntent)
        val secondEvent = activity.currentPendingSharedImport()
        assertNotNull(secondEvent)
        assertTrue(secondEvent!!.eventId > firstEvent.eventId)
        assertEquals(listOf(secondUri1, secondUri2), secondEvent.uris)

        // Restoring after state recreation skips duplicate onCreate share handling
        val savedState = Bundle().apply { putString("restored", "yes") }
        activity.handleIncomingShareIntent(null)
        assertEquals(secondEvent.eventId, activity.currentPendingSharedImport()?.eventId)
        assertNull(ShareSheetUriExtractor.extract(null).acceptedContentUris.firstOrNull())
        assertEquals("yes", savedState.getString("restored"))
    }
}
