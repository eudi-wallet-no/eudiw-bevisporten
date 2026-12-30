package net.eidas2sandkasse.trustlist.etsi

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.net.URI

@DisplayName("When downloading an XML list, then the response size is bounded")
class XmlListDownloadTest {
    private val uri = URI.create("https://example.test/list.xml")
    private val limit = 32 * 1024 * 1024

    @Test
    @DisplayName("When the response is exactly the size limit, then the complete body is returned")
    fun acceptsSizeLimit() {
        HttpClient(MockEngine { respond(ByteArray(limit)) }).use { client ->
            assertEquals(limit, runBlocking { client.downloadXml(uri) }.size)
        }
    }

    @Test
    @DisplayName("When the response exceeds the size limit, then an error is expected")
    fun rejectsAboveSizeLimit() {
        HttpClient(MockEngine { respond(ByteArray(limit + 1)) }).use { client ->
            val error = assertThrows(IllegalStateException::class.java) {
                runBlocking { client.downloadXml(uri) }
            }
            assertEquals("Trust list exceeds the XML size limit", error.message)
        }
    }
}
