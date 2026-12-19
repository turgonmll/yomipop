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

/** No connection: say so plainly instead of the system's wording ("Unable to resolve host …"). */
fun isOffline(e: Throwable): Boolean =
    e is java.net.UnknownHostException || e is java.net.ConnectException || e is java.net.NoRouteToHostException

const val OFFLINE_MESSAGE = "No internet connection."

/** WebView's error codes for the same thing. */
fun isOfflineWebError(code: Int) = code == android.webkit.WebViewClient.ERROR_HOST_LOOKUP ||
    code == android.webkit.WebViewClient.ERROR_CONNECT || code == android.webkit.WebViewClient.ERROR_TIMEOUT
