package net.eidas2sandkasse.trustlist.etsi

import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.security.cert.X509Certificate
import javax.xml.XMLConstants
import javax.xml.crypto.dsig.CanonicalizationMethod
import javax.xml.crypto.dsig.Transform
import javax.xml.crypto.dsig.XMLSignature
import javax.xml.crypto.dsig.XMLSignatureFactory
import javax.xml.crypto.dsig.dom.DOMValidateContext
import javax.xml.parsers.DocumentBuilderFactory

internal fun verifyXml(
    bytes: ByteArray,
    signer: X509Certificate,
    roots: Set<Pair<String, String?>>,
): Element {
    val factory = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        isXIncludeAware = false
        setExpandEntityReferences(false)
        setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
        setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        setFeature("http://xml.org/sax/features/external-general-entities", false)
        setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "")
        setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "")
    }
    val document = factory.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
    val root = document.documentElement
    check((root.localName to root.namespaceURI) in roots) {
        "Unexpected trust list root element"
    }
    val signatures = document.getElementsByTagNameNS(XMLSignature.XMLNS, "Signature")
    check(signatures.length == 1 && signatures.item(0).parentNode === root) {
        "Expected one signature on the trust list root"
    }
    val context = DOMValidateContext(signer.publicKey, signatures.item(0))
    context.setProperty("org.jcp.xml.dsig.secureValidation", true)
    val ids = mutableSetOf<String>()
    val all = document.getElementsByTagName("*")
    for (i in 0 until all.length) {
        val element = all.item(i) as Element
        for (name in listOf("Id", "ID", "id")) {
            if (element.hasAttribute(name)) {
                val id = element.getAttribute(name)
                check(id.isNotEmpty() && ids.add(id)) { "Duplicate or empty XML ID" }
                context.setIdAttributeNS(element, null, name)
            }
        }
    }
    val signature = XMLSignatureFactory.getInstance("DOM").unmarshalXMLSignature(context)
    val rootId = listOf("Id", "ID", "id").firstOrNull(root::hasAttribute)?.let(root::getAttribute)
    check(signature.signedInfo.references.count { it.uri.isEmpty() || (rootId != null && it.uri == "#$rootId") } == 1) {
        "Signature must cover the trust list root"
    }
    for (reference in signature.signedInfo.references) {
        check(reference.uri.isEmpty() || reference.uri.startsWith("#") && reference.uri.length > 1) {
            "External XML signature references are not supported"
        }
        check(reference.transforms.all {
            it.algorithm in setOf(Transform.ENVELOPED, CanonicalizationMethod.EXCLUSIVE, CanonicalizationMethod.INCLUSIVE)
        }) { "Unsupported XML signature transform" }
    }
    check(signature.validate(context)) { "Invalid trust list signature" }
    return root
}

internal fun rejectCriticalExtensions(root: Element, namespace: String) {
    val extensions = root.getElementsByTagNameNS(namespace, "Extension")
    for (i in 0 until extensions.length) {
        val extension = extensions.item(i) as Element
        check(extension.getAttribute("Critical") == "false" || extension.getAttribute("Critical") == "0") {
            "Critical or malformed trust list extension is not supported"
        }
    }
}
