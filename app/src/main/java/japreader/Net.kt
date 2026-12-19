package japreader

import java.net.HttpURLConnection
import java.net.URL

/** An HTTP(S) request with the app's timeouts. Callers read the response and disconnect. */
fun openHttp(url: String, readTimeoutMs: Int = 20_000): HttpURLConnection =
    (URL(url).openConnection() as HttpURLConnection).apply {
        instanceFollowRedirects = true
        connectTimeout = 15_000
        readTimeout = readTimeoutMs
    }
