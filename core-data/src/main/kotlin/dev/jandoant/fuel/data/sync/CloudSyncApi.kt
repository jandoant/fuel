package dev.jandoant.fuel.data.sync

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.json.Json

class SyncHttpException(val status: Int, message: String) : Exception(message)

/**
 * The Worker's sync API behind Cloudflare Access (decision #50). Each Android device authenticates with its own
 * Access service token (client id + secret), sent as `CF-Access-Client-Id` / `CF-Access-Client-Secret`.
 */
class CloudSyncApi(
    private val config: CloudSyncConfig,
    private val client: HttpClient = HttpClient(OkHttp) { expectSuccess = false; followRedirects = false },
) : SyncTransport {

    private val base get() = config.baseUrl.trimEnd('/')

    override suspend fun push(rows: List<WireRow>): PushResponse {
        val res = client.post("$base/sync/push") {
            auth()
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(PushRequest.serializer(), PushRequest(rows)))
        }
        return json.decodeFromString(PushResponse.serializer(), res.checked())
    }

    override suspend fun pull(since: Long): PullResponse {
        val res = client.get("$base/sync/pull") { auth(); parameter("since", since) }
        return json.decodeFromString(PullResponse.serializer(), res.checked())
    }

    private fun io.ktor.client.request.HttpRequestBuilder.auth() {
        header("CF-Access-Client-Id", config.clientId)
        header("CF-Access-Client-Secret", config.clientSecret)
    }

    private suspend fun HttpResponse.checked(): String {
        val text = bodyAsText()
        if (status.value in 300..399) throw SyncHttpException(status.value, "Not signed in: check the Access service token")
        if (!status.isSuccess()) throw SyncHttpException(status.value, "Server answered ${status.value}: ${text.take(200)}")
        return text
    }

    companion object {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    }
}
