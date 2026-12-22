package net.eidas2sandkasse.trustlist.etsi

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSObject
import com.nimbusds.jose.crypto.factories.DefaultJWSVerifierFactory
import eu.europa.ec.eudi.etsi119602.consultation.LoadLoTE
import eu.europa.ec.eudi.etsi119602.consultation.LoadLoTEAndPointers
import eu.europa.ec.eudi.etsi119602.consultation.LoTELoadResult
import eu.europa.ec.eudi.etsi119602.consultation.VerifyJwtSignature
import eu.europa.ec.eudi.etsi119602.consultation.defaultCreateTrustAnchors
import eu.europa.ec.eudi.etsi119602.datamodel.Uri
import eu.europa.ec.eudi.etsi1196x2.consultation.NonEmptyList
import eu.europa.ec.eudi.etsi1196x2.consultation.CertificationChainValidation
import eu.europa.ec.eudi.etsi1196x2.consultation.ValidateCertificateChainUsingDirectTrustJvm
import eu.europa.ec.eudi.etsi1196x2.consultation.ValidateCertificateChainUsingPKIXJvm
import eu.europa.ec.eudi.etsi1196x2.consultation.trusted
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.java.Java
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.cache.HttpCache
import io.ktor.client.request.accept
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.runBlocking
import net.eidas2sandkasse.trustlist.TrustlistService
import net.eidas2sandkasse.trustlist.TrustlistType602
import net.eidas2sandkasse.trustlist.TrustlistValidatorConfig
import java.security.PublicKey
import java.security.cert.CertPathValidatorException
import java.security.cert.X509Certificate
import kotlin.time.Clock

class Etsi602Client @JvmOverloads constructor(
    config: TrustlistValidatorConfig,
    engine: HttpClientEngine = Java.create(),
) : AutoCloseable {
    private val signingKey: PublicKey = config.listSigningCertificate().publicKey
    private val listType: TrustlistType602 = config.listType()
    private val uri: Uri = Uri.parse(config.uri().toString())

    private val httpClient = HttpClient(engine) {
        followRedirects = false
        install(HttpTimeout) {
            connectTimeoutMillis = config.connectTimeout().toMillis()
            requestTimeoutMillis = config.readTimeout().toMillis()
        }
        if (config.cacheEnabled()) install(HttpCache)
    }

    private val loader = LoadLoTEAndPointers(
        constraints = LoadLoTEAndPointers.Constraints.DoNotLoadOtherPointers,
        verifyJwtSignature = VerifyJwtSignature { jwt ->
            try {
                val jws = JWSObject.parse(jwt)
                require(jws.header.algorithm in allowedAlgorithms) { "Unsupported trust list signature algorithm" }
                val verifier = DefaultJWSVerifierFactory().createJWSVerifier(jws.header, signingKey)
                require(jws.verify(verifier)) { "Invalid trust list signature" }
                VerifyJwtSignature.Outcome.Verified(jwt)
            } catch (e: Exception) {
                VerifyJwtSignature.Outcome.NotVerified(e)
            }
        },
        loadLoTE = LoadLoTE { uri ->
            val response = httpClient.get(uri.value) {
                accept(ContentType.parse("application/vnd.lote+json"))
                accept(ContentType.parse("application/jose+json"))
                accept(ContentType.parse("application/jwt"))
            }
            when (response.status) {
                HttpStatusCode.OK -> LoadLoTE.Outcome.Loaded(response.bodyAsText())
                HttpStatusCode.NotFound -> LoadLoTE.Outcome.NotFound(null)
                else -> error("Unexpected trust list response status: ${response.status}")
            }
        },
    )

    fun validate(
        chain: List<X509Certificate>,
        service: TrustlistService = TrustlistService.ISSUANCE,
    ): Boolean = runBlocking {
        val result = LoTELoadResult.collect(loader(uri))
        val loaded = result.list
        if (result.problems.isNotEmpty() || loaded == null) {
            val problem = result.problems.firstOrNull()
            val cause = when (problem) {
                is LoadLoTEAndPointers.Event.InvalidJWTSignature -> problem.cause
                is LoadLoTEAndPointers.Event.FailedToParseJwt -> problem.cause
                is LoadLoTEAndPointers.Event.LoTEExpired -> problem.cause
                is LoadLoTEAndPointers.Event.ResourceNotFound -> problem.cause
                is LoadLoTEAndPointers.Event.Error -> problem.cause
                else -> null
            }
            throw IllegalStateException("Could not load or verify trust list: $problem", cause)
        }
        val list = loaded.lote
        check(list.schemeInformation.listIssueDateTime <= Clock.System.now() &&
            list.schemeInformation.listIssueDateTime < list.schemeInformation.nextUpdate) {
            "Invalid trust list issue or next update time"
        }
        check(list.schemeInformation.pointersToOtherLists.isNullOrEmpty()) {
            "Trust list pointers are not supported"
        }
        check(list.schemeInformation.type?.value == listType.loteType()) {
            "Trust list is not a $listType list"
        }
        check(list.schemeInformation.statusDeterminationApproach?.value == listType.statusDeterminationApproach()) {
            "Unsupported $listType list status determination approach"
        }
        val services = list.entities.orEmpty().flatMap { it.services }
        check(services.all { it.information.status == null && it.information.statusStartingTime == null }) {
            "Trust lists with explicit service statuses are not supported"
        }
        check(services.all {
            it.information.typeIdentifier?.value in setOf(listType.issuanceServiceType(), listType.revocationServiceType())
        }) { "Unsupported $listType service type" }
        val anchors = services
            .filter { it.information.typeIdentifier?.value == listType.serviceType(service) }
            .flatMap { defaultCreateTrustAnchors(it.information.digitalIdentity) }
        val nonEmptyAnchors = NonEmptyList.nelOrNull(anchors) ?: return@runBlocking false
        try {
            chain.first().checkValidity()
        } catch (_: java.security.cert.CertificateException) {
            return@runBlocking false
        }
        if (ValidateCertificateChainUsingDirectTrustJvm(chain, nonEmptyAnchors).trusted) {
            return@runBlocking true
        }
        val caAnchors = NonEmptyList.nelOrNull(anchors.filter { it.trustedCert.basicConstraints >= 0 })
            ?: return@runBlocking false
        val pkix = ValidateCertificateChainUsingPKIXJvm()(chain, caAnchors)
        if (pkix is CertificationChainValidation.NotTrusted &&
            (pkix.cause as? CertPathValidatorException)?.reason == CertPathValidatorException.BasicReason.UNDETERMINED_REVOCATION_STATUS) {
            throw IllegalStateException("Certificate revocation status could not be determined", pkix.cause)
        }
        pkix.trusted
    }

    override fun close() {
        httpClient.close()
    }

    companion object {
        private val allowedAlgorithms = setOf(
            JWSAlgorithm.RS256, JWSAlgorithm.RS384, JWSAlgorithm.RS512,
            JWSAlgorithm.PS256, JWSAlgorithm.PS384, JWSAlgorithm.PS512,
            JWSAlgorithm.ES256, JWSAlgorithm.ES384, JWSAlgorithm.ES512,
        )
    }
}
