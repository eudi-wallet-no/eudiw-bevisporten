package net.eidas2sandkasse.trustlist

import net.eidas2sandkasse.trustlist.etsi.Etsi602XmlClient
import net.eidas2sandkasse.trustlist.etsi.verifyXml
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.xml.sax.InputSource
import java.io.ByteArrayOutputStream
import java.io.StringReader
import java.math.BigInteger
import java.net.URI
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.cert.X509Certificate
import java.security.cert.CertificateFactory
import java.time.Instant
import java.time.Clock
import java.time.ZoneOffset
import java.util.Base64
import java.util.Date
import javax.xml.crypto.dsig.CanonicalizationMethod
import javax.xml.crypto.dsig.DigestMethod
import javax.xml.crypto.dsig.SignatureMethod
import javax.xml.crypto.dsig.Transform
import javax.xml.crypto.dsig.XMLSignatureFactory
import javax.xml.crypto.dsig.dom.DOMSignContext
import javax.xml.crypto.dsig.spec.C14NMethodParameterSpec
import javax.xml.crypto.dsig.spec.TransformParameterSpec
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult

@DisplayName("When validating a signed 602 XML list, then only verified service entries are trusted")
class Etsi602XmlClientTest {
    private val signingKey = keyPair()
    private val signer = certificate(signingKey)
    private val listed = certificate(keyPair())
    private val other = certificate(keyPair())

    @Test
    @DisplayName("When a verified list contains a certificate, then only that certificate is trusted")
    fun verifiesListedCertificate() {
        client(signedList()).use {
            assertTrue(it.validate(listOf(listed), TrustlistService.ISSUANCE))
            assertFalse(it.validate(listOf(other), TrustlistService.ISSUANCE))
            assertFalse(it.validate(listOf(listed), TrustlistService.REVOCATION))
        }
    }

    @Test
    @DisplayName("When a schema-compliant 602 XML list contains a certificate, then trust is expected")
    fun verifiesStandardList() {
        client(signedList(standard = true)).use {
            assertTrue(it.validate(listOf(listed), TrustlistService.ISSUANCE))
        }
    }

    @Test
    @DisplayName("When either provider profile lists issuance or revocation, then only the selected service is trusted")
    fun verifiesBothProfilesAndServices() {
        for (profile in TrustlistType.entries) {
            for (service in TrustlistService.entries) {
                val config = config(profile)
                val xml = signedList(standard = true, profile = profile, service = service)
                Etsi602XmlClient(config, MockEngine { respond(xml) }).use {
                    assertTrue(it.validate(listOf(listed), service))
                    val otherService = if (service == TrustlistService.ISSUANCE) TrustlistService.REVOCATION else TrustlistService.ISSUANCE
                    assertFalse(it.validate(listOf(listed), otherService))
                }
            }
        }
    }

    @Test
    @DisplayName("When a standard list contains multiple digital identities and optional scheme details, then both certificates are trusted")
    fun verifiesMultipleIdentities() {
        val secondId = "<DigitalId><X509Certificate>${Base64.getEncoder().encodeToString(other.encoded)}</X509Certificate></DigitalId>"
        val xml = signedList(standard = true, profile = TrustlistType.WALLET_PROVIDERS,
            extraIdentity = secondId, optionalScheme = "<SchemeTerritory>NO</SchemeTerritory>")
        Etsi602XmlClient(config(TrustlistType.WALLET_PROVIDERS), MockEngine { respond(xml) }).use {
            assertTrue(it.validate(listOf(listed), TrustlistService.ISSUANCE))
            assertTrue(it.validate(listOf(other), TrustlistService.ISSUANCE))
        }
    }

    @Test
    @DisplayName("When a digital identity cannot provide a certificate, then an error is expected")
    fun rejectsUnsupportedDigitalIdentity() {
        val extra = "<DigitalId><X509SubjectName>CN=example</X509SubjectName></DigitalId>"
        client(signedList(standard = true, extraIdentity = extra)).use {
            assertThrows(IllegalStateException::class.java) { it.validate(listOf(listed), TrustlistService.ISSUANCE) }
        }
    }

    @Test
    @DisplayName("When XML is configured on the public validator, then it validates the signed list")
    fun validatesThroughPublicApi() {
        val xml = signedList(standard = true)
        val xmlConfig = TrustlistValidatorConfig(TrustlistType.PID_PROVIDERS, URI.create("https://example.test/list"),
            signer, null, null, false, TrustlistFormat.XML)
        TrustlistValidator(xmlConfig, MockEngine { respond(xml) }).use {
            assertTrue(it.validate(listed, TrustlistService.ISSUANCE))
            assertFalse(it.validate(other, TrustlistService.ISSUANCE))
        }
        TrustlistValidator(xmlConfig, MockEngine { respond(xml.replace("PID/Issuance", "PID/Revocation")) }).use {
            assertThrows(TrustlistException::class.java) { it.validate(listed, TrustlistService.ISSUANCE) }
        }
        TrustlistValidator(config(), MockEngine { respond(xml) }).use {
            assertThrows(TrustlistException::class.java) { it.validate(listed, TrustlistService.ISSUANCE) }
        }
    }

    @Test
    @DisplayName("When the format is omitted, then the public validator continues to validate JSON")
    fun validatesJsonThroughPublicApi() {
        fun readCertificate(path: String) = checkNotNull(javaClass.getResourceAsStream(path)).use {
            CertificateFactory.getInstance("X.509").generateCertificate(it) as X509Certificate
        }
        val list = checkNotNull(javaClass.getResourceAsStream("/eidas2sandkasse-pid-lote.jwt"))
            .bufferedReader().use { it.readText().trim() }
        val listSigner = readCertificate("/eidas2sandkasse-lote-signing-cert.pem")
        val listedCertificate = readCertificate("/eidas2sandkasse-pid-cert.pem")
        val config = TrustlistValidatorConfig.of(TrustlistType.PID_PROVIDERS, URI.create("https://example.test/list"), listSigner)
        TrustlistValidator(config, MockEngine { respond(list) }).use {
            assertTrue(it.validate(listedCertificate, TrustlistService.ISSUANCE))
        }
    }

    @Test
    @DisplayName("When the response is cacheable, then cached XML is rechecked for expiration")
    fun rechecksCachedList() {
        val now = Instant.now()
        var current = now
        val clock = object : Clock() {
            override fun getZone() = ZoneOffset.UTC
            override fun withZone(zone: java.time.ZoneId): Clock = this
            override fun instant() = current
        }
        var requests = 0
        val xml = signedList(standard = true, nextUpdate = now.plusSeconds(60))
        val engine = MockEngine {
            requests++
            respond(xml, headers = headersOf(HttpHeaders.CacheControl, "public, max-age=3600"))
        }
        Etsi602XmlClient(config(), engine, clock).use {
            assertTrue(it.validate(listOf(listed), TrustlistService.ISSUANCE))
            current = now.plusSeconds(61)
            assertThrows(IllegalStateException::class.java) { it.validate(listOf(listed), TrustlistService.ISSUANCE) }
            assertEquals(1, requests)
        }
    }

    @Test
    @DisplayName("When caching is disabled, then each validation downloads the list")
    fun disablesCache() {
        var requests = 0
        val xml = signedList(standard = true)
        val noCache = TrustlistValidatorConfig(TrustlistType.PID_PROVIDERS, URI.create("https://example.test/list"),
            signer, null, null, false)
        val engine = MockEngine {
            requests++
            respond(xml, headers = headersOf(HttpHeaders.CacheControl, "public, max-age=3600"))
        }
        Etsi602XmlClient(noCache, engine).use {
            assertTrue(it.validate(listOf(listed), TrustlistService.ISSUANCE))
            assertTrue(it.validate(listOf(listed), TrustlistService.ISSUANCE))
        }
        assertEquals(2, requests)
    }

    @Test
    @DisplayName("When the list is tampered or signed by another key, then an error is expected")
    fun rejectsInvalidSignature() {
        val xml = signedList()
        client(xml.replace("PID/Issuance", "PID/Revocation")).use {
            assertThrows(IllegalStateException::class.java) { it.validate(listOf(listed), TrustlistService.ISSUANCE) }
        }
        client(signedList(key = keyPair())).use {
            assertThrows(IllegalStateException::class.java) { it.validate(listOf(listed), TrustlistService.ISSUANCE) }
        }
    }

    @Test
    @DisplayName("When the list is expired or has an unsupported status, then an error is expected")
    fun rejectsExpiredOrUnsupportedLists() {
        client(signedList(nextUpdate = Instant.now().minusSeconds(1))).use {
            assertThrows(IllegalStateException::class.java) { it.validate(listOf(listed), TrustlistService.ISSUANCE) }
        }
        client(signedList(extraService = "<ServiceStatus>inactive</ServiceStatus>")).use {
            assertThrows(IllegalStateException::class.java) { it.validate(listOf(listed), TrustlistService.ISSUANCE) }
        }
        client(signedList(extraScheme = "<PointersToOtherLists/>")).use {
            assertThrows(IllegalStateException::class.java) { it.validate(listOf(listed), TrustlistService.ISSUANCE) }
        }
        client(signedList(listType = TrustlistType.WALLET_PROVIDERS.loteType())).use {
            assertThrows(IllegalStateException::class.java) { it.validate(listOf(listed), TrustlistService.ISSUANCE) }
        }
        client(signedList(extraService = """<ServiceInformationExtensions><Extension Critical="true"/></ServiceInformationExtensions>""")).use {
            assertThrows(IllegalStateException::class.java) { it.validate(listOf(listed), TrustlistService.ISSUANCE) }
        }
        client(signedList(extraService = "<UnrecognisedServiceConstraint/>")).use {
            assertThrows(IllegalStateException::class.java) { it.validate(listOf(listed), TrustlistService.ISSUANCE) }
        }
        client(signedList(standard = true, issueDate = Instant.now().plusSeconds(120))).use {
            assertThrows(IllegalStateException::class.java) { it.validate(listOf(listed), TrustlistService.ISSUANCE) }
        }
    }

    @Test
    @DisplayName("When a valid standard list has unsupported statuses, history or pointers, then each is rejected")
    fun rejectsUnsupportedStandardFeatures() {
        val pointer = "<PointersToOtherLoTE><OtherLoTEPointer><LoTELocation>https://example.test/other</LoTELocation></OtherLoTEPointer></PointersToOtherLoTE>"
        val cases = listOf(
            signedList(standard = true, optionalScheme = pointer) to "Trust list pointers are not supported",
            signedList(standard = true, status = "<ServiceStatus>https://example.test/active</ServiceStatus>") to
                "Trust lists with explicit service statuses are not supported",
            signedList(standard = true, history = "<ServiceHistory/>") to "Trust list service history is not supported",
        )
        for ((xml, message) in cases) {
            client(xml).use {
                val error = assertThrows(IllegalStateException::class.java) {
                    it.validate(listOf(listed), TrustlistService.ISSUANCE)
                }
                assertEquals(message, error.message)
            }
        }
    }

    @Test
    @DisplayName("When a standard list is signed but violates the 602 schema, then an error is expected")
    fun rejectsInvalidStandardList() {
        client(signedList(standard = true, extraScheme = "<Unknown/>")).use {
            assertThrows(Exception::class.java) { it.validate(listOf(listed), TrustlistService.ISSUANCE) }
        }
    }

    @Test
    @DisplayName("When a signed list contains duplicate IDs, then rejection is expected")
    fun rejectsDuplicateIds() {
        client(signedList(rootAttributes = """Id="duplicate"""", extraScheme = """<Other Id="duplicate"/>""")).use {
            assertThrows(IllegalStateException::class.java) { it.validate(listOf(listed), TrustlistService.ISSUANCE) }
        }
    }

    @Test
    @DisplayName("When XML contains a document type, then parsing is rejected")
    fun rejectsDocumentType() {
        client("""<!DOCTYPE root [<!ENTITY x SYSTEM "file:///test">]><root>&x;</root>""").use {
            assertThrows(Exception::class.java) { it.validate(listOf(listed), TrustlistService.ISSUANCE) }
        }
    }

    @Test
    @DisplayName("When the Webuild fixture has an XAdES signature, then its root signature is verified")
    fun verifiesWebuildSignature() {
        val xml = checkNotNull(javaClass.getResourceAsStream("/testdata/trustlistWebuildPid.xml")).use { it.readBytes() }
        val certificate = checkNotNull(javaClass.getResourceAsStream("/testdata/webuild-signing-cert.pem")).use {
            CertificateFactory.getInstance("X.509").generateCertificate(it) as X509Certificate
        }
        verifyXml(xml, certificate, setOf("TrustedEntitiesList" to null))
        val config = TrustlistValidatorConfig.of(TrustlistType.PID_PROVIDERS, URI.create("https://example.test/list.xml"), certificate)
        val clock = Clock.fixed(Instant.parse("2026-10-01T00:00:00Z"), ZoneOffset.UTC)
        Etsi602XmlClient(config, MockEngine { respond(xml) }, clock).use {
            assertFalse(it.validate(listOf(other), TrustlistService.ISSUANCE))
        }
    }

    private fun config(type: TrustlistType = TrustlistType.PID_PROVIDERS) =
        TrustlistValidatorConfig.of(type, URI.create("https://example.test/list.xml"), signer)

    private fun client(xml: String) = Etsi602XmlClient(config(), MockEngine { respond(xml) })

    private fun signedList(
        key: KeyPair = signingKey,
        nextUpdate: Instant = Instant.now().plusSeconds(3600),
        extraService: String = "",
        extraScheme: String = "",
        profile: TrustlistType = TrustlistType.PID_PROVIDERS,
        service: TrustlistService = TrustlistService.ISSUANCE,
        listType: String = profile.loteType(),
        rootAttributes: String = "",
        standard: Boolean = false,
        issueDate: Instant = Instant.now().minusSeconds(3600),
        extraIdentity: String = "",
        optionalScheme: String = "",
        status: String = "",
        history: String = "",
    ): String {
        val encoded = Base64.getEncoder().encodeToString(listed.encoded)
        val name = """<Name xml:lang="en">Example</Name>"""
        val address = """
            <PostalAddresses><PostalAddress xml:lang="en"><StreetAddress>Street</StreetAddress>
            <Locality>Oslo</Locality><CountryName>NO</CountryName></PostalAddress></PostalAddresses>
            <ElectronicAddress><URI xml:lang="en">https://example.test</URI></ElectronicAddress>
        """.trimIndent()
        val schemeDetails = if (standard) """
            <SchemeOperatorName>$name</SchemeOperatorName><SchemeOperatorAddress>$address</SchemeOperatorAddress>
            <SchemeName>$name</SchemeName><SchemeInformationURI><URI xml:lang="en">https://example.test</URI></SchemeInformationURI>
        """.trimIndent() else ""
        val entityDetails = if (standard) """
            <TrustedEntityInformation><TEName>$name</TEName><TEAddress>$address</TEAddress>
            <TEInformationURI><URI xml:lang="en">https://example.test</URI></TEInformationURI></TrustedEntityInformation>
        """.trimIndent() else "<TrustedEntityInformation/>"
        val root = if (standard) """ListOfTrustedEntities xmlns="http://uri.etsi.org/019602/v1#" LOTETag="https://example.test"""" else "TrustedEntitiesList $rootAttributes"
        val rootName = if (standard) "ListOfTrustedEntities" else "TrustedEntitiesList"
        val xml = """
            <$root>
              <ListAndSchemeInformation xmlns="http://uri.etsi.org/019602/v1#">
                <LoTEVersionIdentifier>1</LoTEVersionIdentifier><LoTESequenceNumber>1</LoTESequenceNumber>
                <LoTEType>$listType</LoTEType>
                $schemeDetails
                <StatusDeterminationApproach>${profile.statusDeterminationApproach()}</StatusDeterminationApproach>
                $optionalScheme
                <ListIssueDateTime>$issueDate</ListIssueDateTime>
                <NextUpdate><dateTime>$nextUpdate</dateTime></NextUpdate>
                $extraScheme
              </ListAndSchemeInformation>
              <TrustedEntitiesList xmlns="http://uri.etsi.org/019602/v1#"><TrustedEntity>$entityDetails<TrustedEntityServices><TrustedEntityService><ServiceInformation>
                <ServiceTypeIdentifier>${profile.serviceType(service)}</ServiceTypeIdentifier>
                <ServiceName>$name</ServiceName>
                $extraService
                <ServiceDigitalIdentity><DigitalId><X509Certificate>$encoded</X509Certificate></DigitalId>$extraIdentity</ServiceDigitalIdentity>
                $status
              </ServiceInformation>$history</TrustedEntityService></TrustedEntityServices></TrustedEntity></TrustedEntitiesList>
            </$rootName>
        """.trimIndent()
        val builder = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder()
        val document = builder.parse(InputSource(StringReader(xml)))
        val factory = XMLSignatureFactory.getInstance("DOM")
        val transforms = listOf(
            factory.newTransform(Transform.ENVELOPED, null as TransformParameterSpec?),
            factory.newTransform(CanonicalizationMethod.EXCLUSIVE, null as TransformParameterSpec?),
        )
        val reference = factory.newReference("", factory.newDigestMethod(DigestMethod.SHA256, null), transforms, null, null)
        val signedInfo = factory.newSignedInfo(
            factory.newCanonicalizationMethod(CanonicalizationMethod.EXCLUSIVE, null as C14NMethodParameterSpec?),
            factory.newSignatureMethod(SignatureMethod.RSA_SHA256, null),
            listOf(reference),
        )
        factory.newXMLSignature(signedInfo, null).sign(DOMSignContext(key.private, document.documentElement))
        val output = ByteArrayOutputStream()
        TransformerFactory.newInstance().newTransformer().transform(DOMSource(document), StreamResult(output))
        return output.toString(Charsets.UTF_8)
    }

    private fun keyPair(): KeyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()

    private fun certificate(key: KeyPair): X509Certificate {
        val name = X500Name("CN=test")
        val now = Instant.now()
        return JcaX509CertificateConverter().getCertificate(
            JcaX509v3CertificateBuilder(name, BigInteger.ONE, Date.from(now.minusSeconds(60)),
                Date.from(now.plusSeconds(7200)), name, key.public)
                .build(JcaContentSignerBuilder("SHA256withRSA").build(key.private)),
        )
    }
}
