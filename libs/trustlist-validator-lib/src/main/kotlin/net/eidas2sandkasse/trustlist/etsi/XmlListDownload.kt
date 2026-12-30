package net.eidas2sandkasse.trustlist.etsi

import io.ktor.client.HttpClient
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpStatusCode
import io.ktor.utils.io.readAvailable
import java.io.ByteArrayOutputStream
import java.net.URI

private const val MAX_XML_BYTES = 32 * 1024 * 1024

internal suspend fun HttpClient.downloadXml(uri: URI): ByteArray = prepareGet(uri.toString()).execute { response ->
    check(response.status == HttpStatusCode.OK) { "Unexpected trust list response status: ${response.status}" }
    val channel = response.bodyAsChannel()
    val bytes = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = channel.readAvailable(buffer, 0, buffer.size)
        if (count < 0) break
        check(count <= MAX_XML_BYTES - bytes.size()) { "Trust list exceeds the XML size limit" }
        bytes.write(buffer, 0, count)
    }
    bytes.toByteArray()
}
