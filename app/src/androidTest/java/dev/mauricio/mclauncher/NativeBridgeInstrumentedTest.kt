package dev.mauricio.mclauncher

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.mauricio.mclauncher.nativebridge.NativeBridge
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeBridgeInstrumentedTest {
    @Test
    fun packagedNativeLibraryLoadsAndAddsTwoIntegers() {
        assertEquals(42, NativeBridge().add(19, 23))
    }
}
