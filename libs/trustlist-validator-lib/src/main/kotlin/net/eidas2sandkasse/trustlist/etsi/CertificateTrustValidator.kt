package net.eidas2sandkasse.trustlist.etsi

import eu.europa.ec.eudi.etsi1196x2.consultation.CertificationChainValidation
import eu.europa.ec.eudi.etsi1196x2.consultation.NonEmptyList
import eu.europa.ec.eudi.etsi1196x2.consultation.ValidateCertificateChainUsingDirectTrustJvm
import eu.europa.ec.eudi.etsi1196x2.consultation.ValidateCertificateChainUsingPKIXJvm
import eu.europa.ec.eudi.etsi1196x2.consultation.trusted
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import java.security.cert.TrustAnchor
import java.security.cert.X509Certificate
import java.time.Instant
import java.util.Date

internal suspend fun validateCertificateChain(
    chain: List<X509Certificate>,
    anchors: List<TrustAnchor>,
    validationInstant: Instant,
): Boolean {
    val nonEmptyAnchors = NonEmptyList.nelOrNull(anchors) ?: return false
    val validationDate = Date.from(validationInstant)
    try {
        chain.first().checkValidity(validationDate)
    } catch (_: CertificateException) {
        return false
    }
    if (ValidateCertificateChainUsingDirectTrustJvm(chain, nonEmptyAnchors).trusted) {
        return true
    }
    val caAnchors = NonEmptyList.nelOrNull(anchors.filter { it.trustedCert.basicConstraints >= 0 })
        ?: return false
    val pkix = ValidateCertificateChainUsingPKIXJvm(
        customization = {
            date = validationDate
            isRevocationEnabled = true
        },
    )(chain, caAnchors)
    if (pkix is CertificationChainValidation.NotTrusted &&
        (pkix.cause as? CertPathValidatorException)?.reason == CertPathValidatorException.BasicReason.UNDETERMINED_REVOCATION_STATUS) {
        throw IllegalStateException("Certificate revocation status could not be determined", pkix.cause)
    }
    return pkix.trusted
}
