package net.eidas2sandkasse.trustlist.etsi

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import net.eidas2sandkasse.trustlist.TrustlistService
import net.eidas2sandkasse.trustlist.TrustlistType
import net.eidas2sandkasse.trustlist.TrustlistValidatorConfig
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.xml.sax.InputSource
import java.io.ByteArrayOutputStream
import java.io.ByteArrayInputStream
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
import javax.xml.crypto.dsig.XMLSignature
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
        val document = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(ByteArrayInputStream(xml))
        val signature = document.getElementsByTagNameNS(XMLSignature.XMLNS, "Signature").item(0) as org.w3c.dom.Element
        val encoded = signature.getElementsByTagNameNS(XMLSignature.XMLNS, "X509Certificate").item(0).textContent
        val certificate = CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(Base64.getMimeDecoder().decode(encoded))) as X509Certificate
        verifyXml(xml, certificate, setOf("TrustedEntitiesList" to null))
        val config = TrustlistValidatorConfig.of(TrustlistType.PID_PROVIDERS, URI.create("https://example.test/list.xml"), certificate)
        val clock = Clock.fixed(Instant.parse("2026-10-01T00:00:00Z"), ZoneOffset.UTC)
        Etsi602XmlClient(config, MockEngine { respond(xml) }, clock).use {
            assertFalse(it.validate(listOf(other), TrustlistService.ISSUANCE))
        }
    }

    private fun client(xml: String): Etsi602XmlClient {
        val config = TrustlistValidatorConfig.of(TrustlistType.PID_PROVIDERS, URI.create("https://example.test/list.xml"), signer)
        return Etsi602XmlClient(config, MockEngine { respond(xml) })
    }

    private fun signedList(
        key: KeyPair = signingKey,
        nextUpdate: Instant = Instant.now().plusSeconds(3600),
        extraService: String = "",
        extraScheme: String = "",
        listType: String = TrustlistType.PID_PROVIDERS.loteType(),
        rootAttributes: String = "",
        standard: Boolean = false,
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
                <StatusDeterminationApproach>${TrustlistType.PID_PROVIDERS.statusDeterminationApproach()}</StatusDeterminationApproach>
                <ListIssueDateTime>${Instant.now().minusSeconds(3600)}</ListIssueDateTime>
                <NextUpdate><dateTime>$nextUpdate</dateTime></NextUpdate>
                $extraScheme
              </ListAndSchemeInformation>
              <TrustedEntitiesList xmlns="http://uri.etsi.org/019602/v1#"><TrustedEntity>$entityDetails<TrustedEntityServices><TrustedEntityService><ServiceInformation>
                <ServiceTypeIdentifier>${TrustlistType.PID_PROVIDERS.issuanceServiceType()}</ServiceTypeIdentifier>
                <ServiceName>$name</ServiceName>
                $extraService
                <ServiceDigitalIdentity><DigitalId><X509Certificate>$encoded</X509Certificate></DigitalId></ServiceDigitalIdentity>
              </ServiceInformation></TrustedEntityService></TrustedEntityServices></TrustedEntity></TrustedEntitiesList>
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
