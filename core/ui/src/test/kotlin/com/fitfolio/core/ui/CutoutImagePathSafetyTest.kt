package com.fitfolio.core.ui

import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.ui.components.displayName
import com.fitfolio.core.ui.components.resolveSafeCutoutFile
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class CutoutImagePathSafetyTest {

    @Test
    fun `resolveSafeCutoutFile permits valid existing webp and blocks traversal or missing files`(
        @TempDir tempDir: File,
    ) {
        val validFile = File(tempDir, "g_abc123.webp").apply { writeBytes(byteArrayOf(1, 2, 3)) }

        val resolved = resolveSafeCutoutFile(tempDir, "g_abc123.webp")
        assertNotNull(resolved)
        assertEquals(validFile.canonicalFile, resolved)

        assertNull(resolveSafeCutoutFile(tempDir, ""))
        assertNull(resolveSafeCutoutFile(tempDir, "missing.webp"))
        assertNull(resolveSafeCutoutFile(tempDir, "../g_abc123.webp"))
        assertNull(resolveSafeCutoutFile(tempDir, "sub/g_abc123.webp"))
        assertNull(resolveSafeCutoutFile(tempDir, "sub\\g_abc123.webp"))
        assertNull(resolveSafeCutoutFile(tempDir, "g_abc123.png"))
        assertNull(resolveSafeCutoutFile(tempDir, "g_abc\u0000.webp"))
    }

    @Test
    fun `color and fit display formatting produce readable labels`() {
        assertEquals("Off-White / Cream", ColorBucket.OFF_WHITE_CREAM.displayName())
        assertEquals("White", ColorBucket.WHITE.displayName())
        assertEquals("Relaxed / Oversized", GarmentFit.RELAXED_OVERSIZED.displayName())
    }
}
