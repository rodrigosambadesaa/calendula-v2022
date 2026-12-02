package es.usc.citius.servando.calendula.util.security

import android.app.Application
import android.os.Build
import devliving.online.securedpreferencestore.EncryptionManager
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.M], application = Application::class)
class LibraryEncryptionProviderTest {

    private val manager = mock(EncryptionManager::class.java)
    private val provider = LibraryEncryptionProvider(manager)

    @Test
    fun acceptsExistingTwoFieldEnvelope() {
        val decoded = provider.decodeEncryptedText("AQI=]AwQ=")
        assertArrayEquals(byteArrayOf(1, 2), decoded.iv)
        assertArrayEquals(byteArrayOf(3, 4), decoded.encryptedData)
        assertNull(decoded.mac)
    }

    @Test
    fun acceptsExistingThreeFieldEnvelope() {
        val decoded = provider.decodeEncryptedText("AQI=]AwQ=]BQY=")
        assertArrayEquals(byteArrayOf(1, 2), decoded.iv)
        assertArrayEquals(byteArrayOf(3, 4), decoded.encryptedData)
        assertArrayEquals(byteArrayOf(5, 6), decoded.mac)
    }

    @Test
    fun rejectsMalformedEnvelopesBeforeCallingCrypto() {
        val malformed = listOf(
            "", "AQI=", "]AwQ=", "AQI=]", "AQI=]AwQ=]",
            "AQI=]AwQ=]]", "AQI=]AwQ=]BQY=]Bw==",
            "AQI=]AwQ=]BQY=]", "AQI=]AwQ", "AQI=]AwQ=!",
            "AQI=]AwQ=]!", "AQI=]AwQ=] "
        )
        for (value in malformed) {
            try {
                provider.decrypt(value)
                fail("Malformed envelope accepted")
            } catch (expected: IllegalArgumentException) {
                // Invalid input is rejected without sending it to the library.
            }
        }
        verifyNoInteractions(manager)
    }

    @Test
    fun uninitializedProviderRemainsAvailableAcrossRepeatedCalls() {
        assertFalse(SecurityProvider.isAvailable())
        val initial = SecurityProvider.getEncryptionProvider()
        assertTrue(initial is NoopEncryptionProvider)
        repeat(100) {
            assertSame(initial, SecurityProvider.getEncryptionProvider())
        }
    }
}
