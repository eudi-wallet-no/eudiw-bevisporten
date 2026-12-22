package net.eidas2sandkasse.trustlist.etsi

import net.eidas2sandkasse.trustlist.TrustlistService
import java.security.cert.X509Certificate

interface TrustlistClient : AutoCloseable {
    fun validate(chain: List<X509Certificate>, service: TrustlistService): Boolean
    override fun close()
}
