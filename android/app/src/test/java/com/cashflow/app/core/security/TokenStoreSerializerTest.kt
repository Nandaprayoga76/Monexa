/**
 * Unit test enkripsi/dekripsi sesi auth dengan DataStore Tink AeadSerializer.
 */
package com.cashflow.app.core.security

import androidx.datastore.core.CorruptionException
import androidx.datastore.tink.AeadSerializer
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.aead.AesGcmParameters
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.GeneralSecurityException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TokenStoreSerializerTest {
    private lateinit var aead: Aead
    private val associatedData = "cashflow_auth_session_v1".toByteArray(Charsets.UTF_8)

    @Before
    fun setUp() {
        AeadConfig.register()
        val parameters = AesGcmParameters.builder()
            .setKeySizeBytes(32)
            .setIvSizeBytes(12)
            .setTagSizeBytes(16)
            .setVariant(AesGcmParameters.Variant.TINK)
            .build()
        aead = KeysetHandle.generateNew(parameters, RegistryConfiguration.get())
            .getPrimitive(RegistryConfiguration.get(), Aead::class.java)
    }

    @Test
    fun roundTrip_encryptsAndDecryptsStoredAuthSession() = runTest {
        val serializer = AeadSerializer(
            aead = aead,
            wrappedSerializer = StoredAuthSessionSerializer,
            associatedData = associatedData
        )
        val original = StoredAuthSession(
            accessToken = "acc_123",
            refreshToken = "ref_456",
            username = "demo_f01",
            isDemo = true
        )

        val out = ByteArrayOutputStream()
        serializer.writeTo(original, out)
        val cipherBytes = out.toByteArray()
        val cipherText = cipherBytes.toString(Charsets.ISO_8859_1)

        assertFalse(cipherText.contains("acc_123"))
        assertFalse(cipherText.contains("ref_456"))

        val decoded = serializer.readFrom(ByteArrayInputStream(cipherBytes))
        assertEquals(original, decoded)
        assertTrue(decoded.isDemo)
    }

    @Test
    fun readFrom_legacyPayloadWithoutIsDemo_defaultsToFalse() = runTest {
        val legacyJson = """{"accessToken":"acc_1","refreshToken":"ref_1","username":"user_a"}"""
        val decoded = StoredAuthSessionSerializer.readFrom(
            ByteArrayInputStream(legacyJson.toByteArray(Charsets.UTF_8))
        )
        assertEquals("user_a", decoded.username)
        assertFalse(decoded.isDemo)
    }

    @Test
    fun readFrom_tamperedCiphertext_throwsCorruptionOrSecurityError() = runTest {
        val serializer = AeadSerializer(
            aead = aead,
            wrappedSerializer = StoredAuthSessionSerializer,
            associatedData = associatedData
        )
        val out = ByteArrayOutputStream()
        serializer.writeTo(
            StoredAuthSession(accessToken = "acc_123", refreshToken = "ref_456", username = "demo_f01"),
            out
        )
        val tampered = out.toByteArray().also { bytes ->
            bytes[bytes.lastIndex] = (bytes[bytes.lastIndex].toInt() xor 0xFF).toByte()
        }

        val threw = try {
            serializer.readFrom(ByteArrayInputStream(tampered))
            false
        } catch (_: CorruptionException) {
            true
        } catch (_: GeneralSecurityException) {
            true
        }
        assertTrue("Ciphertext yang dimodifikasi harus ditolak.", threw)
    }

    @Test
    fun readFrom_mismatchedAssociatedData_throwsCorruptionOrSecurityError() = runTest {
        val writer = AeadSerializer(
            aead = aead,
            wrappedSerializer = StoredAuthSessionSerializer,
            associatedData = associatedData
        )
        val reader = AeadSerializer(
            aead = aead,
            wrappedSerializer = StoredAuthSessionSerializer,
            associatedData = "wrong_context".toByteArray(Charsets.UTF_8)
        )
        val out = ByteArrayOutputStream()
        writer.writeTo(
            StoredAuthSession(accessToken = "acc_123", refreshToken = "ref_456", username = "demo_f01"),
            out
        )

        val threw = try {
            reader.readFrom(ByteArrayInputStream(out.toByteArray()))
            false
        } catch (_: CorruptionException) {
            true
        } catch (_: GeneralSecurityException) {
            true
        }
        assertTrue("Associated data yang tidak cocok harus ditolak.", threw)
    }
}
