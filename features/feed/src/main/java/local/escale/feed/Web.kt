package local.escale.feed

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.request
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.charset
import io.ktor.http.isSuccess
import io.ktor.utils.io.readRemaining
import kotlinx.io.readByteArray
import java.io.IOException

/** One download. [body] is null when the server said that nothing changed. */
internal class Download(val url: String, val body: ByteArray?, val charset: String?, val etag: String?, val modified: String?)

/** Any answer that is not a page: [status] is the HTTP one. */
class HttpError(val status: Int) : IOException("HTTP $status")

internal class Web {
    private val client = HttpClient(OkHttp) {
        install(HttpTimeout) {
            connectTimeoutMillis = 10_000
            requestTimeoutMillis = 30_000
        }
    }

    suspend fun get(url: String, etag: String? = null, modified: String? = null): Download =
        client.prepareGet(url) {
            header(HttpHeaders.UserAgent, "Mozilla/5.0 (Android) Escale feed reader")
            header(HttpHeaders.Accept, "application/rss+xml, application/atom+xml, application/xml;q=0.9, text/html;q=0.8, */*;q=0.5")
            etag?.let { header(HttpHeaders.IfNoneMatch, it) }
            modified?.let { header(HttpHeaders.IfModifiedSince, it) }
        }.execute { response ->
            if (!response.status.isSuccess() && response.status.value != 304) throw HttpError(response.status.value)
            Download(
                url = response.request.url.toString(), // where the redirects led
                body = if (response.status.value == 304) null else response.bodyAsChannel().readRemaining(MAX_SIZE).readByteArray(),
                charset = runCatching { response.contentType()?.charset()?.name() }.getOrNull(),
                etag = response.headers[HttpHeaders.ETag],
                modified = response.headers[HttpHeaders.LastModified],
            )
        }

    private companion object {
        const val MAX_SIZE = 12L * 1024 * 1024
    }
}
