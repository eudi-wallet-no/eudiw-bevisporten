package net.eidas2sandkasse.trustlist.etsi

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import net.eidas2sandkasse.trustlist.Trustlist612Config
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

@DisplayName("When checking a standalone 612 XML list, then only verified EAA services are trusted")
class Etsi612ClientTest {
    private val signingKey = keyPair()
    private val signer = certificate(signingKey)
    private val listed = certificate(keyPair())
    private val other = certificate(keyPair())

    @Test
    @DisplayName("When a verified EAA service contains the certificate, then trust is expected")
    fun verifiesListedEaaCertificate() {
        client(signedList()).use {
            assertTrue(it.validate(listOf(listed)))
            assertFalse(it.validate(listOf(other)))
        }
    }

    @Test
    @DisplayName("When a certificate is valid at the injected time but expired now, then trust is expected")
    fun acceptsCertificateValidAtInjectedTime() {
        val validationInstant = Instant.parse("2001-01-01T00:00:00Z")
        val certificate = certificate(
            keyPair(),
            validationInstant.minusSeconds(3600),
            validationInstant.plusSeconds(3600),
        )
        val xml = signedList(
            nextUpdate = validationInstant.plusSeconds(3600),
            statusStart = validationInstant.minusSeconds(3000),
            issueDate = validationInstant.minusSeconds(3600),
            listedCertificate = certificate,
        )
        val clock = Clock.fixed(validationInstant, ZoneOffset.UTC)

        client(xml, clock = clock).use {
            assertTrue(it.validate(listOf(certificate)))
        }
    }

    @Test
    @DisplayName("When the repository 612 fixture has a plain XML signature, then parsing is expected")
    fun verifiesRepositoryFixture() {
        val xml = checkNotNull(javaClass.getResourceAsStream("/testdata/trustlist.xtsl")).use { it.readBytes() }
        val document = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(ByteArrayInputStream(xml))
        val signature = document.getElementsByTagNameNS(XMLSignature.XMLNS, "Signature").item(0) as org.w3c.dom.Element
        val encoded = signature.getElementsByTagNameNS(XMLSignature.XMLNS, "X509Certificate").item(0).textContent
        val certificate = CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(Base64.getMimeDecoder().decode(encoded))) as X509Certificate
        val config = Trustlist612Config(URI.create("https://example.test/list.xml"), certificate, null, null)
        val clock = Clock.fixed(Instant.parse("2026-07-01T00:00:00Z"), ZoneOffset.UTC)
        Etsi612Client(config, MockEngine { respond(xml) }, clock).use {
            assertFalse(it.validate(listOf(other)))
        }
    }

    @Test
    @DisplayName("When a valid list has no providers, then no trust is expected")
    fun rejectsUnlistedCertificateInEmptyList() {
        client(signedList(empty = true)).use {
            assertFalse(it.validate(listOf(listed)))
        }
    }

    @Test
    @DisplayName("When an EAA service is inactive or is a different type, then no trust is expected")
    fun rejectsOtherServices() {
        client(signedList(status = "http://uri.etsi.org/TrstSvc/TrustedList/Svcstatus/withdrawn")).use {
            assertFalse(it.validate(listOf(listed)))
        }
        client(signedList(type = "http://uri.etsi.org/TrstSvc/Svctype/PID")).use {
            assertFalse(it.validate(listOf(listed)))
        }
        client(signedList(statusStart = Instant.now().plusSeconds(3600))).use {
            assertFalse(it.validate(listOf(listed)))
        }
    }

    @Test
    @DisplayName("When a signed list is missing required schema elements, then an error is expected")
    fun rejectsInvalidStructure() {
        client(signedList(includeSchemeOperator = false)).use {
            assertThrows(Exception::class.java) { it.validate(listOf(listed)) }
        }
    }

    @Test
    @DisplayName("When a signed list has a different TSL type, then an error is expected")
    fun rejectsDifferentTslType() {
        client(signedList(tslType = "http://uri.etsi.org/TrstSvc/TrustedList/TSLType/EUlistofthelists")).use {
            val error = assertThrows(IllegalStateException::class.java) { it.validate(listOf(listed)) }
            assertEquals("Unsupported EAA list TSL type", error.message)
        }
    }

    @Test
    @DisplayName("When a signed list has a different status determination approach, then an error is expected")
    fun rejectsDifferentStatusDeterminationApproach() {
        client(signedList(statusDeterminationApproach = "http://example.test/other-status")).use {
            val error = assertThrows(IllegalStateException::class.java) { it.validate(listOf(listed)) }
            assertEquals("Unsupported EAA list status determination approach", error.message)
        }
    }

    @Test
    @DisplayName("When a service has a critical extension, then an error is expected")
    fun rejectsCriticalExtensions() {
        val extension = """<ServiceInformationExtensions><Extension Critical="true"/></ServiceInformationExtensions>"""
        client(signedList(extraService = extension)).use {
            assertThrows(IllegalStateException::class.java) { it.validate(listOf(listed)) }
        }
    }

    @Test
    @DisplayName("When a service status time has no time zone, then an error is expected")
    fun rejectsStatusWithoutTimezone() {
        client(signedList(statusStartText = "2026-01-01T00:00:00")).use {
            assertThrows(IllegalStateException::class.java) { it.validate(listOf(listed)) }
        }
    }

    @Test
    @DisplayName("When the list signature or validity is incorrect, then an error is expected")
    fun rejectsInvalidList() {
        client(signedList().replace("Svctype/EAA", "Svctype/PID")).use {
            assertThrows(IllegalStateException::class.java) { it.validate(listOf(listed)) }
        }
        client(signedList(nextUpdate = Instant.now().minusSeconds(1))).use {
            assertThrows(IllegalStateException::class.java) { it.validate(listOf(listed)) }
        }
        client(signedList(), certificate(keyPair())).use {
            assertThrows(IllegalStateException::class.java) { it.validate(listOf(listed)) }
        }
    }

    private fun client(
        xml: String,
        trustedSigner: X509Certificate = signer,
        clock: Clock = Clock.systemUTC(),
    ): Etsi612Client {
        val config = Trustlist612Config(URI.create("https://example.test/list.xml"), trustedSigner, null, null)
        return Etsi612Client(config, MockEngine { respond(xml) }, clock)
    }

    private fun signedList(
        type: String = "http://uri.etsi.org/TrstSvc/Svctype/EAA",
        status: String = "http://uri.etsi.org/TrstSvc/TrustedList/Svcstatus/recognisedatnationallevel",
        tslType: String = "http://uri.etsi.org/TrstSvc/TrustedList/TSLType/EUgeneric",
        statusDeterminationApproach: String = "http://uri.etsi.org/TrstSvc/TrustedList/StatusDetn/EUappropriate",
        nextUpdate: Instant = Instant.now().plusSeconds(3600),
        statusStart: Instant = Instant.now().minusSeconds(3000),
        issueDate: Instant = Instant.now().minusSeconds(3600),
        statusStartText: String = statusStart.toString(),
        includeSchemeOperator: Boolean = true,
        extraService: String = "",
        empty: Boolean = false,
        listedCertificate: X509Certificate = listed,
    ): String {
        val encoded = Base64.getEncoder().encodeToString(listedCertificate.encoded)
        val xml = """
            <TrustServiceStatusList xmlns="http://uri.etsi.org/02231/v2#" Id="tsl" TSLTag="http://uri.etsi.org/19612/TSLTag">
              <SchemeInformation>
                <TSLVersionIdentifier>6</TSLVersionIdentifier><TSLSequenceNumber>1</TSLSequenceNumber>
                <TSLType>$tslType</TSLType>
                ${if (includeSchemeOperator) "<SchemeOperatorName><Name xml:lang=\"en\">Example</Name></SchemeOperatorName>" else ""}
                <SchemeOperatorAddress><PostalAddresses><PostalAddress xml:lang="en"><StreetAddress>Street</StreetAddress>
                  <Locality>Oslo</Locality><CountryName>NO</CountryName></PostalAddress></PostalAddresses>
                  <ElectronicAddress><URI xml:lang="en">https://example.test</URI></ElectronicAddress></SchemeOperatorAddress>
                <SchemeName><Name xml:lang="en">Example</Name></SchemeName>
                <SchemeInformationURI><URI xml:lang="en">https://example.test</URI></SchemeInformationURI>
                <StatusDeterminationApproach>$statusDeterminationApproach</StatusDeterminationApproach>
                <SchemeTypeCommunityRules><URI xml:lang="en">http://uri.etsi.org/TrstSvc/TrustedList/schemerules/EUcommon</URI></SchemeTypeCommunityRules>
                <SchemeTerritory>NO</SchemeTerritory><HistoricalInformationPeriod>65534</HistoricalInformationPeriod>
                <ListIssueDateTime>$issueDate</ListIssueDateTime><NextUpdate><dateTime>$nextUpdate</dateTime></NextUpdate>
              </SchemeInformation>
              <TrustServiceProviderList><TrustServiceProvider>
                <TSPInformation><TSPName><Name xml:lang="en">Example</Name></TSPName>
                  <TSPAddress><PostalAddresses><PostalAddress xml:lang="en"><StreetAddress>Street</StreetAddress>
                    <Locality>Oslo</Locality><CountryName>NO</CountryName></PostalAddress></PostalAddresses>
                    <ElectronicAddress><URI xml:lang="en">https://example.test</URI></ElectronicAddress></TSPAddress>
                  <TSPInformationURI><URI xml:lang="en">https://example.test</URI></TSPInformationURI></TSPInformation>
                <TSPServices><TSPService><ServiceInformation><ServiceTypeIdentifier>$type</ServiceTypeIdentifier>
                  <ServiceName><Name xml:lang="en">Example</Name></ServiceName>
                  <ServiceDigitalIdentity><DigitalId><X509Certificate>$encoded</X509Certificate></DigitalId></ServiceDigitalIdentity>
                  <ServiceStatus>$status</ServiceStatus><StatusStartingTime>$statusStartText</StatusStartingTime>
                  $extraService
                </ServiceInformation></TSPService></TSPServices>
              </TrustServiceProvider></TrustServiceProviderList>
            </TrustServiceStatusList>
        """.trimIndent().let {
            if (empty) it.replace(Regex("<TrustServiceProviderList>.*</TrustServiceProviderList>", RegexOption.DOT_MATCHES_ALL), "")
            else it
        }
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
        val keyInfoFactory = factory.keyInfoFactory
        val keyInfo = keyInfoFactory.newKeyInfo(listOf(keyInfoFactory.newX509Data(listOf(signer))))
        factory.newXMLSignature(signedInfo, keyInfo).sign(DOMSignContext(signingKey.private, document.documentElement))
        val output = ByteArrayOutputStream()
        TransformerFactory.newInstance().newTransformer().transform(DOMSource(document), StreamResult(output))
        return output.toString(Charsets.UTF_8)
    }

    private fun keyPair(): KeyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()

    private fun certificate(
        key: KeyPair,
        notBefore: Instant = Instant.now().minusSeconds(60),
        notAfter: Instant = Instant.now().plusSeconds(7200),
    ): X509Certificate {
        val name = X500Name("CN=test")
        return JcaX509CertificateConverter().getCertificate(
            JcaX509v3CertificateBuilder(name, BigInteger.ONE, Date.from(notBefore),
                Date.from(notAfter), name, key.public)
                .build(JcaContentSignerBuilder("SHA256withRSA").build(key.private)),
        )
    }
}
