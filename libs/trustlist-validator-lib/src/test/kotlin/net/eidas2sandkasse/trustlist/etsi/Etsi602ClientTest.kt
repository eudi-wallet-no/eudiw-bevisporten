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
import net.eidas2sandkasse.trustlist.TrustlistService
import net.eidas2sandkasse.trustlist.TrustlistType602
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

@DisplayName("When validating a PID or wallet providers trust list, then signed entries are checked")
class Etsi602ClientTest {
    private val signingKey = keyPair()
    private val certificate = certificate(keyPair())
    private val signingCertificate = certificate(signingKey)

    @Test
    @DisplayName("When a signed list contains the certificate, then trust is expected")
    fun trustedCertificate() {
        client(signed(listJson())).use {
            assertTrue(it.validate(listOf(certificate)))
            assertFalse(it.validate(listOf(certificate(keyPair()))))
        }
    }

    @Test
    @DisplayName("When the signature is made by another signer, then an error is expected")
    fun rejectsUntrustedSigner() {
        client(signed(listJson(), keyPair())).use {
            assertThrows(IllegalStateException::class.java) { it.validate(listOf(certificate)) }
        }
    }

    @Test
    @DisplayName("When the list has expired, then an error is expected")
    fun rejectsExpiredList() {
        client(signed(listJson(nextUpdate = Instant.now().minusSeconds(10)))).use {
            assertThrows(IllegalStateException::class.java) { it.validate(listOf(certificate)) }
        }
    }

    @Test
    @DisplayName("When the list issue time is in the future, then an error is expected")
    fun rejectsFutureList() {
        client(signed(listJson(issueDate = Instant.now().plusSeconds(120)))).use {
            assertThrows(IllegalStateException::class.java) { it.validate(listOf(certificate)) }
        }
    }

    @Test
    @DisplayName("When a service has an explicit status, then an error is expected")
    fun rejectsUnknownStatus() {
        client(signed(listJson(serviceStatus = ""","ServiceStatus":"https://example.test/inactive""""))).use {
            assertThrows(IllegalStateException::class.java) { it.validate(listOf(certificate)) }
        }
    }

    @Test
    @DisplayName("When the list is malformed or unavailable, then an error is expected")
    fun rejectsMalformedOrUnavailableList() {
        client("invalid").use {
            assertThrows(IllegalStateException::class.java) { it.validate(listOf(certificate)) }
        }
        Etsi602Client(config(signingCertificate), MockEngine { respond("", HttpStatusCode.NotFound) }).use {
            assertThrows(IllegalStateException::class.java) { it.validate(listOf(certificate)) }
        }
    }

    @Test
    @DisplayName("When a list contains a different service type, then no issuance trust is expected")
    fun rejectsRevocationServiceForIssuance() {
        client(signed(listJson(serviceType = "http://uri.etsi.org/19602/SvcType/PID/Revocation"))).use {
            assertFalse(it.validate(listOf(certificate)))
        }
    }

    @Test
    @DisplayName("When certificate revocation cannot be determined, then an error is expected")
    fun rejectsUndeterminedRevocation() {
        val caKey = keyPair()
        val ca = certificate(caKey, isCa = true)
        val leaf = certificate(keyPair(), caKey)
        client(signed(listJson(listedCertificate = ca))).use {
            assertThrows(IllegalStateException::class.java) { it.validate(listOf(leaf)) }
        }
    }

    @Test
    @DisplayName("When the at PID issuer is trusted, then trust is expected")
    fun validatesAtPid() {
        val lote = requireNotNull(javaClass.getResourceAsStream("/launchpadLote.jwt"))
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
        val listSigningCertificate = readCertificate("/lote-signing-cert.pem")
        val payload = JWSObject.parse(lote).payload.toString()
        val encodedCert = Base64.getEncoder().encodeToString(pidCertificate.encoded)

        Etsi602Client(config(listSigningCertificate), MockEngine { respond(lote) }).use { client ->
            assertTrue(client.validate(listOf(pidCertificate)))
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
        val listSigningCertificateNo = readCertificate("/eidas2sandkasse-lote-signing-cert.pem")
        val payload = JWSObject.parse(loteNo).payload.toString()
        val encodedCert = Base64.getEncoder().encodeToString(pidCertificateNo.encoded)

        Etsi602Client(config(listSigningCertificateNo), MockEngine { respond(loteNo) }).use { client ->
            assertTrue(client.validate(listOf(pidCertificateNo)))
        }
    }


    @Test
    @DisplayName("When a signed wallet providers list contains the certificate, then trust is expected")
    fun trustedWalletProviderCertificate() {
        client(signed(listJson(listType = TrustlistType602.WALLET_PROVIDERS)), TrustlistType602.WALLET_PROVIDERS).use {
            assertTrue(it.validate(listOf(certificate)))
            assertFalse(it.validate(listOf(certificate(keyPair()))))
        }
    }

    @Test
    @DisplayName("When the list type differs from the expected type, then an error is expected")
    fun rejectsOtherListType() {
        client(signed(listJson(listType = TrustlistType602.WALLET_PROVIDERS))).use {
            assertThrows(IllegalStateException::class.java) { it.validate(listOf(certificate)) }
        }
        client(signed(listJson()), TrustlistType602.WALLET_PROVIDERS).use {
            assertThrows(IllegalStateException::class.java) { it.validate(listOf(certificate)) }
        }
    }

    @Test
    @DisplayName("When a wallet providers list contains a revocation service, then no issuance trust is expected")
    fun rejectsWalletRevocationServiceForIssuance() {
        val list = listJson(listType = TrustlistType602.WALLET_PROVIDERS, serviceType = TrustlistType602.WALLET_PROVIDERS.revocationServiceType())
        client(signed(list), TrustlistType602.WALLET_PROVIDERS).use {
            assertFalse(it.validate(listOf(certificate)))
        }
    }

    @Test
    @DisplayName("When validating against revocation services, then only revocation service certificates are trusted")
    fun trustsRevocationServiceForRevocation() {
        val revocationList = listJson(listType = TrustlistType602.WALLET_PROVIDERS, serviceType = TrustlistType602.WALLET_PROVIDERS.revocationServiceType())
        client(signed(revocationList), TrustlistType602.WALLET_PROVIDERS).use {
            assertTrue(it.validate(listOf(certificate), TrustlistService.REVOCATION))
            assertFalse(it.validate(listOf(certificate), TrustlistService.ISSUANCE))
        }
        client(signed(listJson(listType = TrustlistType602.WALLET_PROVIDERS)), TrustlistType602.WALLET_PROVIDERS).use {
            assertFalse(it.validate(listOf(certificate), TrustlistService.REVOCATION))
        }
    }

    @Test
    @DisplayName("When the eidas2sandkasse wallet provider is trusted, then trust is expected")
    fun validatesEidas2sandkasseWalletProvider() {
        val lote = requireNotNull(javaClass.getResourceAsStream("/eidas2sandkasse-wallet-lote.jwt"))
            .bufferedReader()
            .use { it.readText().trim() }
        val walletProviderCertificate = readCertificate("/eidas2sandkasse-wallet-provider-cert.pem")
        val listSigningCertificate = readCertificate("/eidas2sandkasse-lote-signing-cert.pem")

        Etsi602Client(config(listSigningCertificate, TrustlistType602.WALLET_PROVIDERS), MockEngine { respond(lote) }).use { client ->
            assertTrue(client.validate(listOf(walletProviderCertificate)))
            assertTrue(client.validate(listOf(walletProviderCertificate), TrustlistService.REVOCATION))
        }
    }

    private fun readCertificate(resource: String): java.security.cert.X509Certificate =
        requireNotNull(javaClass.getResourceAsStream(resource)) { "Missing test resource: $resource" }.use {
            java.security.cert.CertificateFactory.getInstance("X.509").generateCertificate(it) as java.security.cert.X509Certificate
        }

    private fun config(
        listSigningCertificate: java.security.cert.X509Certificate,
        listType: TrustlistType602 = TrustlistType602.PID_PROVIDERS,
    ) = TrustlistValidatorConfig.of(listType, java.net.URI.create(URL), listSigningCertificate)

    private fun client(body: String, listType: TrustlistType602 = TrustlistType602.PID_PROVIDERS) = Etsi602Client(config(signingCertificate, listType), MockEngine { request ->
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
        listType: TrustlistType602 = TrustlistType602.PID_PROVIDERS,
        serviceType: String = listType.issuanceServiceType(),
        listedCertificate: java.security.cert.X509Certificate = certificate,
    ): String {
        val cert = Base64.getEncoder().encodeToString(listedCertificate.encoded)
        return """
            {"LoTE":{"ListAndSchemeInformation":{
              "LoTEVersionIdentifier":1,"LoTESequenceNumber":1,
              "LoTEType":"${listType.loteType()}",
              "SchemeOperatorName":[{"lang":"en","value":"Test"}],
              "SchemeOperatorAddress":{"SchemeOperatorPostalAddress":[{"lang":"en","StreetAddress":"Test","Locality":"Oslo","PostalCode":"0001","Country":"NO"}],"SchemeOperatorElectronicAddress":[{"lang":"en","uriValue":"https://example.test"}]},
              "SchemeName":[{"lang":"en","value":"Test"}],
              "SchemeInformationURI":[{"lang":"en","uriValue":"https://example.test"}],
              "StatusDeterminationApproach":"${listType.statusDeterminationApproach()}",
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
        private const val URL = "https://lote.junit.eidas2sandkasse.dev/pid.jws"
    }
}
