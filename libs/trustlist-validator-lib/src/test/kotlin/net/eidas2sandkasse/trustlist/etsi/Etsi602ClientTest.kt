package net.eidas2sandkasse.trustlist.etsi

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.JWSObject
import com.nimbusds.jose.Payload
import com.nimbusds.jose.crypto.RSASSASigner
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import io.ktor.http.HttpHeaders
import net.eidas2sandkasse.trustlist.TrustlistValidatorConfig
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.BasicConstraints
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.KeyUsage
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPrivateKey
import java.time.Instant
import java.util.Base64
import java.util.Date

@DisplayName("When validating a PID trust list, then signed entries are checked")
class Etsi602ClientTest {
    private val signingKey = keyPair()
    private val certificate = certificate(keyPair())
    private val config = TrustlistValidatorConfig.defaults()

    @Test
    @DisplayName("When a signed list contains the certificate, then trust is expected")
    fun trustedCertificate() {
        client(signed(listJson())).use {
            assertTrue(it.validate(URL, listOf(certificate)))
            assertFalse(it.validate(URL, listOf(certificate(keyPair()))))
        }
    }

    @Test
    @DisplayName("When the signature is made by another signer, then an error is expected")
    fun rejectsUntrustedSigner() {
        client(signed(listJson(), keyPair())).use {
            assertThrows(IllegalStateException::class.java) { it.validate(URL, listOf(certificate)) }
        }
    }

    @Test
    @DisplayName("When the list has expired, then an error is expected")
    fun rejectsExpiredList() {
        client(signed(listJson(nextUpdate = Instant.now().minusSeconds(10)))).use {
            assertThrows(IllegalStateException::class.java) { it.validate(URL, listOf(certificate)) }
        }
    }

    @Test
    @DisplayName("When the list issue time is in the future, then an error is expected")
    fun rejectsFutureList() {
        client(signed(listJson(issueDate = Instant.now().plusSeconds(120)))).use {
            assertThrows(IllegalStateException::class.java) { it.validate(URL, listOf(certificate)) }
        }
    }

    @Test
    @DisplayName("When a service has an explicit status, then an error is expected")
    fun rejectsUnknownStatus() {
        client(signed(listJson(serviceStatus = ""","ServiceStatus":"https://example.test/inactive""""))).use {
            assertThrows(IllegalStateException::class.java) { it.validate(URL, listOf(certificate)) }
        }
    }

    @Test
    @DisplayName("When the list is malformed or unavailable, then an error is expected")
    fun rejectsMalformedOrUnavailableList() {
        client("invalid").use {
            assertThrows(IllegalStateException::class.java) { it.validate(URL, listOf(certificate)) }
        }
        Etsi602Client(signingKey.public, config, MockEngine { respond("", HttpStatusCode.NotFound) }).use {
            assertThrows(IllegalStateException::class.java) { it.validate(URL, listOf(certificate)) }
        }
    }

    @Test
    @DisplayName("When a list contains a different service type, then no issuance trust is expected")
    fun rejectsRevocationServiceForIssuance() {
        client(signed(listJson(serviceType = "http://uri.etsi.org/19602/SvcType/PID/Revocation"))).use {
            assertFalse(it.validate(URL, listOf(certificate)))
        }
    }

    @Test
    @DisplayName("When certificate revocation cannot be determined, then an error is expected")
    fun rejectsUndeterminedRevocation() {
        val caKey = keyPair()
        val ca = certificate(caKey, isCa = true)
        val leaf = certificate(keyPair(), caKey)
        client(signed(listJson(listedCertificate = ca))).use {
            assertThrows(IllegalStateException::class.java) { it.validate(URL, listOf(leaf)) }
        }
    }

    @Test
    @DisplayName("When the at PID issuer is trusted, then trust is expected")
    fun validatesAtPid() {
        val lote = requireNotNull(javaClass.getResourceAsStream("/launchpadLote.txt"))
            .bufferedReader()
            .use { it.readText().trim() }

        val certificateFactory = java.security.cert.CertificateFactory.getInstance("X.509")

        fun readCertificate(resource: String): java.security.cert.X509Certificate =
            requireNotNull(javaClass.getResourceAsStream(resource)) {
                "Missing test resource: $resource"
            }.use {
                certificateFactory.generateCertificate(it) as java.security.cert.X509Certificate
            }

        val pidCertificate = readCertificate("/at-pid.pem")
        val listSigningKey = readCertificate("/lote-signing-cert.pem").publicKey
        val payload = JWSObject.parse(lote).payload.toString()
        val encodedCert = Base64.getEncoder().encodeToString(pidCertificate.encoded)

        Etsi602Client(listSigningKey, config, MockEngine { respond(lote) }).use { client ->
            assertTrue(client.validate(URL, listOf(pidCertificate)))
        }
    }


    @Test
    @DisplayName("When the at PID issuer eidas2sandkasse is trusted, then trust is expected")
    fun validatesAtPidNo() {
        val loteNo = requireNotNull(javaClass.getResourceAsStream("/eidas2sandkasse-pid-lote.jwt"))
            .bufferedReader()
            .use { it.readText().trim() }

        val certificateFactory = java.security.cert.CertificateFactory.getInstance("X.509")

        fun readCertificate(resource: String): java.security.cert.X509Certificate =
            requireNotNull(javaClass.getResourceAsStream(resource)) {
                "Missing test resource: $resource"
            }.use {
                certificateFactory.generateCertificate(it) as java.security.cert.X509Certificate
            }

        val pidCertificateNo = readCertificate("/eidas2sandkasse-pid-cert.pem")
        val listSigningKeyNo = readCertificate("/eidas2sandkasse-lote-signing-cert.pem").publicKey
        val payload = JWSObject.parse(loteNo).payload.toString()
        val encodedCert = Base64.getEncoder().encodeToString(pidCertificateNo.encoded)

        Etsi602Client(listSigningKeyNo, config, MockEngine { respond(loteNo) }).use { client ->
            assertTrue(client.validate(URL, listOf(pidCertificateNo)))
        }
    }


    private fun client(body: String) = Etsi602Client(signingKey.public, config, MockEngine { request ->
        assertTrue(request.headers.getAll(HttpHeaders.Accept).orEmpty().any { it.contains("application/vnd.lote+json") })
        respond(body)
    })

    private fun signed(payload: String, key: KeyPair = signingKey): String =
        JWSObject(JWSHeader(JWSAlgorithm.RS256), Payload(payload)).apply {
            sign(RSASSASigner(key.private as RSAPrivateKey))
        }.serialize()

    private fun listJson(
        nextUpdate: Instant = Instant.now().plusSeconds(3600),
        issueDate: Instant = Instant.now().minusSeconds(7200),
        serviceStatus: String = "",
        serviceType: String = "http://uri.etsi.org/19602/SvcType/PID/Issuance",
        listedCertificate: java.security.cert.X509Certificate = certificate,
    ): String {
        val cert = Base64.getEncoder().encodeToString(listedCertificate.encoded)
        return """
            {"LoTE":{"ListAndSchemeInformation":{
              "LoTEVersionIdentifier":1,"LoTESequenceNumber":1,
              "LoTEType":"http://uri.etsi.org/19602/LoTEType/EUPIDProvidersList",
              "SchemeOperatorName":[{"lang":"en","value":"Test"}],
              "SchemeOperatorAddress":{"SchemeOperatorPostalAddress":[{"lang":"en","StreetAddress":"Test","Locality":"Oslo","PostalCode":"0001","Country":"NO"}],"SchemeOperatorElectronicAddress":[{"lang":"en","uriValue":"https://example.test"}]},
              "SchemeName":[{"lang":"en","value":"Test"}],
              "SchemeInformationURI":[{"lang":"en","uriValue":"https://example.test"}],
              "StatusDeterminationApproach":"http://uri.etsi.org/19602/PIDProvidersList/StatusDetn/EU",
              "SchemeTerritory":"NO","ListIssueDateTime":"$issueDate","NextUpdate":"$nextUpdate"
            },"TrustedEntitiesList":[{
              "TrustedEntityInformation":{
                "TEName":[{"lang":"en","value":"Test"}],
                "TEAddress":{"TEPostalAddress":[{"lang":"en","StreetAddress":"Test","Locality":"Oslo","PostalCode":"0001","Country":"NO"}],"TEElectronicAddress":[{"lang":"en","uriValue":"https://example.test"}]},
                "TEInformationURI":[{"lang":"en","uriValue":"https://example.test"}]
              },
              "TrustedEntityServices":[{"ServiceInformation":{
                "ServiceName":[{"lang":"en","value":"Test"}],
                "ServiceDigitalIdentity":{"X509Certificates":[{"val":"$cert"}]},
                "ServiceTypeIdentifier":"$serviceType"$serviceStatus
              }}]
            }]}}
        """.trimIndent()
    }

    private fun keyPair(): KeyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()

    private fun certificate(
        key: KeyPair,
        issuer: KeyPair = key,
        isCa: Boolean = false,
    ): java.security.cert.X509Certificate {
        val name = X500Name("CN=Test")
        val now = Instant.now()
        val builder = JcaX509v3CertificateBuilder(
            name, BigInteger.ONE, Date.from(now.minusSeconds(60)), Date.from(now.plusSeconds(3600)), name, key.public,
        )
        builder.addExtension(Extension.basicConstraints, true, BasicConstraints(isCa))
        if (isCa) builder.addExtension(Extension.keyUsage, true, KeyUsage(KeyUsage.keyCertSign))
        return JcaX509CertificateConverter().getCertificate(
            builder.build(JcaContentSignerBuilder("SHA256withRSA").build(issuer.private)),
        )
    }

    companion object {
        private const val URL = "https://example.test/pid.jws"
    }
}
