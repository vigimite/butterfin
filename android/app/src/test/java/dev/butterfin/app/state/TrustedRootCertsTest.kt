package dev.butterfin.app.state

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.security.Key
import java.security.KeyStore
import java.security.KeyStoreException
import java.security.KeyStoreSpi
import java.security.Principal
import java.security.PublicKey
import java.security.cert.Certificate
import java.security.cert.CertificateEncodingException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.Collections
import java.util.Date
import java.util.Enumeration

private const val TEST_SYSTEM_CA_B64 =
    "MIIBrzCCAVWgAwIBAgIUHFO1ZeEcMeQAw7OXEzFiXwGKJZcwCgYIKoZIzj0EAwIw" +
        "JDEiMCAGA1UEAwwZQnV0dGVyZmluIFRlc3QgUHJpdmF0ZSBDQTAgFw0yNjEyMDky" +
        "MTE3MDVaGA8yMTI2MTExNTIxMTcwNVowJDEiMCAGA1UEAwwZQnV0dGVyZmluIFRl" +
        "c3QgUHJpdmF0ZSBDQTBZMBMGByqGSM49AgEGCCqGSM49AwEHA0IABP0qxMiNZFdj" +
        "imE5FG4G+jM2HeO952KHH1PaQHespTVabAAYrsdZWPhzPSeNbyxtTaXippD3wpT9" +
        "Snb9LQKcoI2jYzBhMB0GA1UdDgQWBBQ2AQ1HQEwy/JVRhoAb7xFP4l90qDAfBgNV" +
        "HSMEGDAWgBQ2AQ1HQEwy/JVRhoAb7xFP4l90qDAPBgNVHRMBAf8EBTADAQH/MA4G" +
        "A1UdDwEB/wQEAwIBBjAKBggqhkjOPQQDAgNIADBFAiAbkAu3nFm1TkC+F1YgfwY9" +
        "yYh0X1FV8kM7SQlF5NbdywIhAM29DEO7oyByhLlV3OLeN4+rdSvrD01PMjnltjWY" +
        "nv0D"

private const val TEST_USER_CA_B64 =
    "MIIBqjCCAU+gAwIBAgIUUJSqYF/bPlCKSqayl5zY9BZQowUwCgYIKoZIzj0EAwIw" +
        "ITEfMB0GA1UEAwwWQnV0dGVyZmluIFRlc3QgVXNlciBDQTAgFw0yNjEyMDkyMTE5" +
        "MzFaGA8yMTI2MTExNTIxMTkzMVowITEfMB0GA1UEAwwWQnV0dGVyZmluIFRlc3Qg" +
        "VXNlciBDQTBZMBMGByqGSM49AgEGCCqGSM49AwEHA0IABM/Px9xcEVXV4apCkRwR" +
        "l90oNaPO0ONwV4KiHlfjYK46/IssTjXE6jIPyfpuR0G8q/rS0TDrDhVshfKxJB6y" +
        "KjijYzBhMB0GA1UdDgQWBBSIWqY1YvQNGP8zLfXw9kSNFWMwqTAfBgNVHSMEGDAW" +
        "gBSIWqY1YvQNGP8zLfXw9kSNFWMwqTAPBgNVHRMBAf8EBTADAQH/MA4GA1UdDwEB" +
        "/wQEAwIBBjAKBggqhkjOPQQDAgNJADBGAiEA7v1hXFke+vzqErlsATNJeTD5RPBG" +
        "adhswwVhi/f7Xd0CIQC7tPfL5JtVDETkiLpzSKzN/tuP88uBoOSjdKxkAcKSUw=="

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TrustedRootCertsTest {
    @Test
    fun defaultLoaderHandlesAbsentAndroidCaStoreAndProviderErrorsSafely() {
        assertTrue(loadPlatformTrustedRootCertsDer().isEmpty())
        assertTrue(loadPlatformTrustedRootCertsDer { throw KeyStoreException("AndroidCAStore unavailable") }.isEmpty())
        assertTrue(loadPlatformTrustedRootCertsDer { throw IOException("keystore unreadable") }.isEmpty())
        assertTrue(loadPlatformTrustedRootCertsDer { throw SecurityException("keystore denied") }.isEmpty())
        val uninitializedKeyStore = KeyStore.getInstance(KeyStore.getDefaultType())
        assertTrue(loadPlatformTrustedRootCertsDer { uninitializedKeyStore }.isEmpty())
    }

    @Test
    fun extractsValidX509DerFromStandardKeyStore() {
        val systemCaDer = Base64.getDecoder().decode(TEST_SYSTEM_CA_B64)
        val userCaDer = Base64.getDecoder().decode(TEST_USER_CA_B64)
        val systemCert = parseX509Certificate(systemCaDer)
        val userCert = parseX509Certificate(userCaDer)

        val keyStore =
            KeyStore.getInstance(KeyStore.getDefaultType()).apply {
                load(null, null)
                setCertificateEntry("system:root-ca", systemCert)
                setCertificateEntry("user:private-ca", userCert)
            }

        val extracted = loadPlatformTrustedRootCertsDer { keyStore }
        assertEquals(2, extracted.size)
        assertTrue(extracted.any { it.contentEquals(systemCaDer) })
        assertTrue(extracted.any { it.contentEquals(userCaDer) })
    }

    @Test
    fun skipsEmptyNonX509AndFailingAliasesWhilePreservingValidCerts() {
        val systemCaDer = Base64.getDecoder().decode(TEST_SYSTEM_CA_B64)
        val userCaDer = Base64.getDecoder().decode(TEST_USER_CA_B64)
        val systemCert = parseX509Certificate(systemCaDer)
        val userCert = parseX509Certificate(userCaDer)

        val emptyCert = OverrideEncodedX509Certificate(userCert) { ByteArray(0) }
        val failingEncodingCert =
            OverrideEncodedX509Certificate(userCert) {
                throw CertificateEncodingException("corrupt encoding")
            }
        val failingAliasEntry: () -> Certificate? = { throw IllegalStateException("corrupt alias") }
        val nonX509Cert = NonX509Certificate()

        val fakeKeyStore =
            FakeKeyStore(
                linkedMapOf(
                    "system:valid" to { systemCert },
                    "user:empty-encoded" to { emptyCert },
                    "user:encoding-error" to { failingEncodingCert },
                    "user:entry-runtime-error" to failingAliasEntry,
                    "user:non-x509" to { nonX509Cert },
                    "user:null-cert" to { null },
                    "user:valid" to { userCert },
                ),
            )

        val extracted = loadPlatformTrustedRootCertsDer { fakeKeyStore }
        assertEquals(2, extracted.size)
        assertArrayEquals(systemCaDer, extracted[0])
        assertArrayEquals(userCaDer, extracted[1])
    }
}

private fun parseX509Certificate(der: ByteArray): X509Certificate {
    val factory = CertificateFactory.getInstance("X.509")
    return factory.generateCertificate(ByteArrayInputStream(der)) as X509Certificate
}

private class FakeKeyStore(
    entries: Map<String, () -> Certificate?>,
) : KeyStore(FakeKeyStoreSpi(entries), null, "FakeCAStore") {
    init {
        load(null)
    }
}

private class FakeKeyStoreSpi(
    private val entries: Map<String, () -> Certificate?>,
) : KeyStoreSpi() {
    override fun engineGetKey(
        alias: String?,
        password: CharArray?,
    ): Key? = null

    override fun engineGetCertificateChain(alias: String?): Array<Certificate>? = null

    override fun engineGetCertificate(alias: String?): Certificate? = entries[alias]?.invoke()

    override fun engineGetCreationDate(alias: String?): Date? = null

    override fun engineSetKeyEntry(
        alias: String?,
        key: Key?,
        password: CharArray?,
        chain: Array<out Certificate>?,
    ) = Unit

    override fun engineSetKeyEntry(
        alias: String?,
        key: ByteArray?,
        chain: Array<out Certificate>?,
    ) = Unit

    override fun engineSetCertificateEntry(
        alias: String?,
        cert: Certificate?,
    ) = Unit

    override fun engineDeleteEntry(alias: String?) = Unit

    override fun engineAliases(): Enumeration<String> = Collections.enumeration(entries.keys)

    override fun engineContainsAlias(alias: String?): Boolean = alias != null && alias in entries

    override fun engineSize(): Int = entries.size

    override fun engineIsKeyEntry(alias: String?): Boolean = false

    override fun engineIsCertificateEntry(alias: String?): Boolean = alias != null && alias in entries

    override fun engineGetCertificateAlias(cert: Certificate?): String? = null

    override fun engineStore(
        stream: OutputStream?,
        password: CharArray?,
    ) = Unit

    override fun engineLoad(
        stream: InputStream?,
        password: CharArray?,
    ) = Unit
}

private class NonX509Certificate : Certificate("CUSTOM") {
    override fun getEncoded(): ByteArray = byteArrayOf(0x01, 0x02, 0x03)

    override fun verify(key: PublicKey?) = Unit

    override fun verify(
        key: PublicKey?,
        sigProvider: String?,
    ) = Unit

    override fun toString(): String = "NonX509Certificate"

    override fun getPublicKey(): PublicKey = throw UnsupportedOperationException()
}

private class OverrideEncodedX509Certificate(
    private val delegate: X509Certificate,
    private val encodedProvider: () -> ByteArray,
) : X509Certificate() {
    override fun getEncoded(): ByteArray = encodedProvider()

    override fun hasUnsupportedCriticalExtension(): Boolean = delegate.hasUnsupportedCriticalExtension()

    override fun getCriticalExtensionOIDs(): Set<String>? = delegate.criticalExtensionOIDs

    override fun getNonCriticalExtensionOIDs(): Set<String>? = delegate.nonCriticalExtensionOIDs

    override fun getExtensionValue(oid: String?): ByteArray? = delegate.getExtensionValue(oid)

    override fun checkValidity() = delegate.checkValidity()

    override fun checkValidity(date: Date?) = delegate.checkValidity(date)

    override fun getVersion(): Int = delegate.version

    override fun getSerialNumber(): BigInteger = delegate.serialNumber

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun getIssuerDN(): Principal = delegate.issuerDN

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun getSubjectDN(): Principal = delegate.subjectDN

    override fun getNotBefore(): Date = delegate.notBefore

    override fun getNotAfter(): Date = delegate.notAfter

    override fun getTBSCertificate(): ByteArray = delegate.tbsCertificate

    override fun getSignature(): ByteArray = delegate.signature

    override fun getSigAlgName(): String = delegate.sigAlgName

    override fun getSigAlgOID(): String = delegate.sigAlgOID

    override fun getSigAlgParams(): ByteArray? = delegate.sigAlgParams

    override fun getIssuerUniqueID(): BooleanArray? = delegate.issuerUniqueID

    override fun getSubjectUniqueID(): BooleanArray? = delegate.subjectUniqueID

    override fun getKeyUsage(): BooleanArray? = delegate.keyUsage

    override fun getBasicConstraints(): Int = delegate.basicConstraints

    override fun verify(key: PublicKey?) = delegate.verify(key)

    override fun verify(
        key: PublicKey?,
        sigProvider: String?,
    ) = delegate.verify(key, sigProvider)

    override fun toString(): String = delegate.toString()

    override fun getPublicKey(): PublicKey = delegate.publicKey
}
