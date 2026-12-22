package local.escale.dav

import at.bitfire.dav4jvm.ktor.DomainAuthProvider
import at.bitfire.dav4jvm.ktor.PreemptiveBasicDigestAuthProvider
import at.bitfire.dav4jvm.ktor.UrlUtils
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.UserAgent
import io.ktor.client.plugins.auth.Auth
import io.ktor.client.plugins.compression.ContentEncoding
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.http.Url

internal object DavClient {

    /** A client that sends the login, but only to the domain of [server]. */
    fun forAccount(user: String, password: String, server: Url) = create {
        // Redirects are followed by dav4jvm: a client would turn a PROPFIND into a GET.
        followRedirects = false
        install(HttpCookies)
        install(Auth) {
            providers += DomainAuthProvider(UrlUtils.hostToDomain(server.host), PreemptiveBasicDigestAuthProvider(user, password))
        }
    }

    /** A client without any login, for subscriptions and for pictures on other servers. */
    fun plain() = create { followRedirects = true }

    private fun create(more: io.ktor.client.HttpClientConfig<*>.() -> Unit) = HttpClient(OkHttp) {
        expectSuccess = false
        install(HttpTimeout) {
            connectTimeoutMillis = 15_000
            socketTimeoutMillis = 120_000
        }
        install(UserAgent) { agent = "Escale" }
        install(ContentEncoding) {
            deflate()
            gzip()
        }
        more()
    }
}
