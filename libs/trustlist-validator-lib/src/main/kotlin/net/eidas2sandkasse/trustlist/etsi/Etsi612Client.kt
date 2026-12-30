package net.eidas2sandkasse.trustlist.etsi

import eu.europa.esig.dss.model.InMemoryDocument
import eu.europa.esig.dss.tsl.parsing.TLParsingTask
import eu.europa.esig.dss.tsl.source.TLSource
import eu.europa.esig.trustedlist.TrustedListUtils
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.java.Java
import io.ktor.client.plugins.HttpTimeout
import kotlinx.coroutines.runBlocking
import net.eidas2sandkasse.trustlist.Trustlist612Config
import net.eidas2sandkasse.trustlist.TrustlistType612
import java.security.cert.TrustAnchor
import java.security.cert.X509Certificate
import java.time.Clock
import javax.xml.XMLConstants
import javax.xml.datatype.DatatypeConstants
import javax.xml.datatype.DatatypeFactory
import javax.xml.transform.dom.DOMSource

class Etsi612Client @JvmOverloads constructor(
    private val config: Trustlist612Config,
    engine: HttpClientEngine = Java.create(),
    private val clock: Clock = Clock.systemUTC(),
) : AutoCloseable {
    private val httpClient = HttpClient(engine) {
        followRedirects = false
        install(HttpTimeout) {
            connectTimeoutMillis = config.connectTimeout().toMillis()
            requestTimeoutMillis = config.readTimeout().toMillis()
        }
    }

    fun validate(chain: List<X509Certificate>): Boolean = runBlocking {
        val bytes = httpClient.downloadXml(config.uri())
        val root = verifyXml(bytes, config.listSigningCertificate(), setOf("TrustServiceStatusList" to TSL_NAMESPACE))
        TrustedListUtils.getInstance().schema.newValidator().apply {
            setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "")
            setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "")
        }.validate(DOMSource(root.ownerDocument))
        val scheme = root.getElementsByTagNameNS(TSL_NAMESPACE, "SchemeInformation").item(0)
        val schemeElements = scheme.childNodes
        fun schemeValue(name: String): String? = (0 until schemeElements.length)
            .map { schemeElements.item(it) }
            .firstOrNull { it.namespaceURI == TSL_NAMESPACE && it.localName == name }
            ?.textContent?.trim()
        val listType = TrustlistType612.EAA
        check(schemeValue("TSLType") == listType.tslType()) { "Unsupported $listType list TSL type" }
        check(schemeValue("StatusDeterminationApproach") == listType.statusDeterminationApproach()) {
            "Unsupported $listType list status determination approach"
        }
        rejectCriticalExtensions(root, TSL_NAMESPACE)
        val dateFactory = DatatypeFactory.newInstance()
        for (name in listOf("ListIssueDateTime", "dateTime", "StatusStartingTime")) {
            val elements = root.getElementsByTagNameNS(TSL_NAMESPACE, name)
            for (i in 0 until elements.length) {
                val value = dateFactory.newXMLGregorianCalendar(elements.item(i).textContent.trim())
                check(value.timezone != DatatypeConstants.FIELD_UNDEFINED) { "Missing time zone in $name" }
            }
        }
        val now = clock.instant()
        val source = TLSource().apply {
            trustServicePredicate = java.util.function.Predicate { item ->
                val info = item.serviceInformation
                val start = info?.statusStartingTime?.toGregorianCalendar()?.toInstant()
                info != null && info.serviceTypeIdentifier == EAA && info.serviceStatus == RECOGNISED &&
                    start != null && !start.isAfter(now)
            }
        }
        val parsing = TLParsingTask(InMemoryDocument(bytes), source).get()
        val plainXmlSignature = root.getElementsByTagNameNS("http://www.w3.org/2000/09/xmldsig#", "Object").length == 0
        // DSS requires XAdES properties; a plain XML signature is verified independently above.
        val structuralErrors = parsing.structureValidationMessages.orEmpty().filterNot {
            plainXmlSignature && it == "No ds:Object elements are present!"
        }
        check(structuralErrors.isEmpty()) {
            "Invalid trusted list structure: $structuralErrors"
        }
        val issued = checkNotNull(parsing.issueDate) { "Missing trusted list issue date" }.toInstant()
        val nextUpdate = checkNotNull(parsing.nextUpdateDate) { "Missing trusted list next update" }.toInstant()
        check(!issued.isAfter(now) && issued.isBefore(nextUpdate) && now.isBefore(nextUpdate)) {
            "Invalid trusted list issue or next update time"
        }
        val anchors = parsing.trustServiceProviders.orEmpty()
            .flatMap { it.services.orEmpty() }
            .flatMap { it.certificates.orEmpty() }
            .map { TrustAnchor(it.certificate, null) }
        validateCertificateChain(chain, anchors, now)
    }

    override fun close() {
        httpClient.close()
    }

    private companion object {
        const val EAA = "http://uri.etsi.org/TrstSvc/Svctype/EAA"
        const val RECOGNISED = "http://uri.etsi.org/TrstSvc/TrustedList/Svcstatus/recognisedatnationallevel"
        const val TSL_NAMESPACE = "http://uri.etsi.org/02231/v2#"
    }
}
