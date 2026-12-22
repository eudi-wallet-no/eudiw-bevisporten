package net.eidas2sandkasse.trustlist.etsi

import eu.europa.ec.eudi.etsi119602.consultation.defaultCreateTrustAnchors
import eu.europa.ec.eudi.etsi119602.datamodel.PKIObject
import eu.europa.ec.eudi.etsi119602.datamodel.ServiceDigitalIdentity
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.java.Java
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.cache.HttpCache
import kotlinx.coroutines.runBlocking
import net.eidas2sandkasse.trustlist.TrustlistService
import net.eidas2sandkasse.trustlist.TrustlistValidatorConfig
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.security.cert.TrustAnchor
import java.security.cert.X509Certificate
import java.time.Instant
import java.time.Clock
import java.util.Base64
import javax.xml.XMLConstants
import javax.xml.transform.stream.StreamSource
import javax.xml.transform.dom.DOMSource
import javax.xml.validation.SchemaFactory
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.ls.DOMImplementationLS

class Etsi602XmlClient @JvmOverloads constructor(
    private val config: TrustlistValidatorConfig,
    engine: HttpClientEngine = Java.create(),
    private val clock: Clock = Clock.systemUTC(),
) : TrustlistClient {
    private val httpClient = HttpClient(engine) {
        followRedirects = false
        install(HttpTimeout) {
            connectTimeoutMillis = config.connectTimeout().toMillis()
            requestTimeoutMillis = config.readTimeout().toMillis()
        }
        if (config.cacheEnabled()) install(HttpCache)
    }

    override fun validate(chain: List<X509Certificate>, service: TrustlistService): Boolean = runBlocking {
        val root = verifyXml(httpClient.downloadXml(config.uri()), config.listSigningCertificate(),
            setOf("ListOfTrustedEntities" to LOTE, "TrustedEntitiesList" to null))
        if (root.namespaceURI == LOTE) {
            schema.newValidator().apply {
                setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "")
                setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "")
            }.validate(DOMSource(root.ownerDocument))
        } else {
            validateWebuildStructure(root)
        }
        rejectCriticalExtensions(root, LOTE)
        val information = root.singleChild(LOTE, "ListAndSchemeInformation")
        check(information.singleChild(LOTE, "LoTEVersionIdentifier").textOnly() == "1") {
            "Unsupported trust list version"
        }
        check(information.singleChild(LOTE, "LoTEType").textOnly() == config.listType().loteType()) {
            "Trust list has an unexpected type"
        }
        check(information.singleChild(LOTE, "StatusDeterminationApproach").textOnly() ==
            config.listType().statusDeterminationApproach()) { "Unsupported trust list status determination approach" }
        check(information.children(LOTE, "PointersToOtherLists").isEmpty() &&
            information.children(LOTE, "PointersToOtherLoTE").isEmpty()) { "Trust list pointers are not supported" }
        val issued = Instant.parse(information.singleChild(LOTE, "ListIssueDateTime").textOnly())
        val nextUpdate = Instant.parse(information.singleChild(LOTE, "NextUpdate")
            .singleChild(LOTE, "dateTime").textOnly())
        val now = clock.instant()
        check(!issued.isAfter(now) && issued.isBefore(nextUpdate) && now.isBefore(nextUpdate)) {
            "Invalid trust list issue or next update time"
        }
        val lists = root.children(LOTE, "TrustedEntitiesList")
        check(lists.size <= 1) { "Expected at most one trusted entities list" }
        val services = lists.flatMap { it.children(LOTE, "TrustedEntity") }
            .flatMap { it.singleChild(LOTE, "TrustedEntityServices").children(LOTE, "TrustedEntityService") }
            .map {
                check(it.children(LOTE, "ServiceHistory").isEmpty()) { "Trust list service history is not supported" }
                it.singleChild(LOTE, "ServiceInformation")
            }
        val anchors = mutableListOf<TrustAnchor>()
        for (informationElement in services) {
            check(informationElement.children(LOTE, "ServiceStatus").isEmpty() &&
                informationElement.children(LOTE, "StatusStartingTime").isEmpty()) {
                "Trust lists with explicit service statuses are not supported"
            }
            val serviceType = informationElement.singleChild(LOTE, "ServiceTypeIdentifier").textOnly()
            check(serviceType == config.listType().issuanceServiceType() ||
                serviceType == config.listType().revocationServiceType()) { "Unsupported trust list service type" }
            val identity = informationElement.singleChild(LOTE, "ServiceDigitalIdentity")
            val certificates = identity.children(LOTE, "DigitalId").flatMap { digitalId ->
                val children = digitalId.elementChildren()
                val certificateElements = digitalId.children(LOTE, "X509Certificate")
                val placeholders = children.filterNot { it in certificateElements }
                check(certificateElements.size == 1 &&
                    (placeholders.isEmpty() || root.namespaceURI == null &&
                    placeholders.all { it.namespaceURI == LOTE &&
                        it.localName in setOf("X509SubjectName", "X509SKI") && it.textOnly().isEmpty() })) {
                    "Unsupported trust list digital identity"
                }
                certificateElements.map { PKIObject(Base64.getDecoder().decode(it.textOnly().filterNot(Char::isWhitespace))) }
            }
            if (serviceType == config.listType().serviceType(service) && certificates.isNotEmpty()) {
                anchors.addAll(defaultCreateTrustAnchors(ServiceDigitalIdentity(x509Certificates = certificates)))
            }
        }
        validateCertificateChain(chain, anchors)
    }

    private fun validateWebuildStructure(root: Element) {
        val rootElements = root.elementChildren()
        check(rootElements.all {
            it.namespaceURI == "http://www.w3.org/2000/09/xmldsig#" && it.localName == "Signature" ||
                it.namespaceURI == WEBUILD_NAMESPACE && it.localName in setOf("ListAndSchemeInformation", "TrustedEntitiesList")
        }) { "Unsupported Webuild list content" }
        val scheme = root.singleChild(WEBUILD_NAMESPACE, "ListAndSchemeInformation")
        scheme.requireChildren(setOf(
            "LoTEVersionIdentifier", "LoTESequenceNumber", "LoTEType", "SchemeOperatorName", "SchemeOperatorAddress",
            "SchemeName", "SchemeInformationURI", "StatusDeterminationApproach", "SchemeTypeCommunityRules",
            "SchemeTerritory", "PolicyOrLegalNotice", "HistoricalInformationPeriod", "PointersToOtherLoTE",
            "ListIssueDateTime", "NextUpdate", "DistributionPoints", "SchemeExtensions",
        ))
        check(scheme.singleChild(WEBUILD_NAMESPACE, "LoTEVersionIdentifier").textOnly() == "1") {
            "Unsupported trust list version"
        }
        check(scheme.singleChild(WEBUILD_NAMESPACE, "LoTESequenceNumber").textOnly().toBigInteger().signum() > 0) {
            "Invalid trust list sequence number"
        }
        scheme.singleChild(WEBUILD_NAMESPACE, "NextUpdate").requireChildren(setOf("dateTime"))
        val lists = root.children(WEBUILD_NAMESPACE, "TrustedEntitiesList")
        check(lists.size <= 1) { "Expected at most one trusted entities list" }
        lists.forEach { list ->
            list.requireChildren(setOf("TrustedEntity"), setOf("TrustedEntity"))
            list.children(WEBUILD_NAMESPACE, "TrustedEntity").forEach { entity ->
                entity.requireChildren(setOf("TrustedEntityInformation", "TrustedEntityServices"))
                entity.singleChild(WEBUILD_NAMESPACE, "TrustedEntityInformation")
                val services = entity.singleChild(WEBUILD_NAMESPACE, "TrustedEntityServices")
                services.requireChildren(setOf("TrustedEntityService"), setOf("TrustedEntityService"))
                services.children(WEBUILD_NAMESPACE, "TrustedEntityService").forEach { service ->
                    service.requireChildren(setOf("ServiceInformation", "ServiceHistory"))
                    val info = service.singleChild(WEBUILD_NAMESPACE, "ServiceInformation")
                    info.requireChildren(setOf(
                        "ServiceTypeIdentifier", "ServiceName", "ServiceDigitalIdentity", "ServiceStatus",
                        "StatusStartingTime", "SchemeServiceDefinitionURI", "ServiceSupplyPoints",
                        "TEServiceDefinitionURI", "ServiceInformationExtensions",
                    ))
                    info.singleChild(WEBUILD_NAMESPACE, "ServiceName")
                    val identity = info.singleChild(WEBUILD_NAMESPACE, "ServiceDigitalIdentity")
                    identity.requireChildren(setOf("DigitalId"), setOf("DigitalId"))
                    identity.children(WEBUILD_NAMESPACE, "DigitalId").forEach {
                        it.requireChildren(setOf("X509Certificate", "X509SubjectName", "X509SKI"))
                    }
                }
            }
        }
    }

    private fun Element.elementChildren(): List<Element> =
        (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }

    private fun Element.requireChildren(allowed: Set<String>, repeatable: Set<String> = emptySet()) {
        val children = elementChildren()
        check(children.all { it.namespaceURI == WEBUILD_NAMESPACE && it.localName in allowed }) {
            "Unsupported content in $localName"
        }
        check(children.groupBy { it.localName }.all { (name, elements) -> name in repeatable || elements.size == 1 }) {
            "Duplicate content in $localName"
        }
    }

    private fun Element.textOnly(): String {
        check(elementChildren().isEmpty()) { "Expected text in $localName" }
        return textContent.trim()
    }

    override fun close() {
        httpClient.close()
    }

    private companion object {
        private const val LOTE = "http://uri.etsi.org/019602/v1#"
        private const val WEBUILD_NAMESPACE = LOTE
        private val schema by lazy {
            val url = checkNotNull(Etsi602XmlClient::class.java.getResource("/1960201_xsd_schema.xsd"))
            val implementation = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .domImplementation.getFeature("LS", "3.0") as DOMImplementationLS
            val factory = SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI).apply {
                setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "")
                setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "")
                resourceResolver = org.w3c.dom.ls.LSResourceResolver { _, namespace, _, _, _ ->
                    val path = when (namespace) {
                        XMLConstants.XML_NS_URI -> "/xsd/xml.xsd"
                        "http://www.w3.org/2000/09/xmldsig#" -> "/xsd/xmldsig-core-schema.xsd"
                        else -> error("Unsupported schema import: $namespace")
                    }
                    val imported = checkNotNull(Etsi602XmlClient::class.java.getResource(path))
                    implementation.createLSInput().apply {
                        systemId = imported.toExternalForm()
                        stringData = imported.readText()
                    }
                }
            }
            url.openStream().use { factory.newSchema(StreamSource(it, url.toExternalForm())) }
        }
    }
}

private fun Element.children(namespace: String, name: String): List<Element> =
    (0 until childNodes.length).mapNotNull { childNodes.item(it) }
        .filter { it.nodeType == Node.ELEMENT_NODE && it.namespaceURI == namespace && it.localName == name }
        .map { it as Element }

private fun Element.singleChild(namespace: String, name: String): Element =
    children(namespace, name).singleOrNull() ?: error("Expected exactly one $name element")
