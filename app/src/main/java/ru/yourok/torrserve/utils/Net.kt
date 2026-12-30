package ru.yourok.torrserve.utils

import android.os.Build
import org.jsoup.Connection
import org.jsoup.Jsoup
import ru.yourok.torrserve.app.App
import ru.yourok.torrserve.atv.Utils.isBrokenTCL
import ru.yourok.torrserve.settings.Settings
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URL
import java.net.UnknownHostException
import java.nio.charset.Charset
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection

object Net {
    private const val timeout = 5000 // total request timeout duration, in ms
    private val userAgent = "TorrServe/${App.context.packageManager.getPackageInfo(App.context.packageName, 0).versionName} (Android ${Build.VERSION.RELEASE}; ${Build.MODEL})"

    /** For hosts that aren't the user's: the default one below lets every address pass that was ever tried as a server. */
    val systemHostnameVerifier: HostnameVerifier = HttpsURLConnection.getDefaultHostnameVerifier()

    // jsoup has no host name check of its own, it takes the default one
    private val hostnameVerifier = ServerHostnameVerifier(systemHostnameVerifier)

    init {
        HttpsURLConnection.setDefaultHostnameVerifier(hostnameVerifier)
    }

    fun getHostUrl(path: String): String {
        val url = Settings.getHost()
        if (path.isEmpty())
            return url

        return if (url.last() == '/')
            url + path.substring(1)
        else
            url + path
    }

    fun getAuthB64(auth: String = Settings.getServerAuth()): String {
        if (auth.isNotEmpty())
            return "Basic " + android.util.Base64.encode(auth.toByteArray(), android.util.Base64.NO_WRAP).toString(Charset.defaultCharset())
        return ""
    }

    /* the user's own servers are often self-signed, so any certificate is accepted */
    private fun connectToServer(url: String): Connection {
        val conn = Jsoup.connect(url)
            .ignoreHttpErrors(true)
            .ignoreContentType(true)
        hostnameVerifier.addServer(URL(url).host)
        if (!isBrokenTCL) {
            conn.sslSocketFactory(TlsSocketFactory())
        }
        return conn
    }

    fun uploadAuth(url: String, title: String, poster: String, category: String, data: String, file: InputStream, save: Boolean): String {
        val req = connectToServer(url)
            .data("file1", "filename", file)
            .method(Connection.Method.POST)
        if (save)
            req.data("save", "true")
        req.data("title", title)
        req.data("poster", poster)
        req.data("category", category)
        req.data("data", data)

        val auth = getAuthB64()
        if (auth.isNotEmpty())
            req.header("Authorization", auth)

        val response = req.execute()
        return response.body()
    }

    fun postAuth(url: String, req: String): String {
        val conn = connectToServer(url)
            .userAgent(userAgent)
            .requestBody(req)
            .method(Connection.Method.POST)
            .maxBodySize(0) // The default maximum is 2MB, 0 = unlimited body

        val auth = getAuthB64()
        if (auth.isNotEmpty())
            conn.header("Authorization", auth)

        val response = conn.execute()

        return when (response.statusCode()) {
            200 -> {
                response.body()
            }

            302 -> {
                ""
            }

            else -> {
                throw Exception(response.statusMessage())
            }
        }
    }

    fun getAuth(url: String, duration: Int = timeout, authValue: String? = null): String {
        val conn = connectToServer(url)
            .userAgent(userAgent)
            .timeout(duration)

        val auth = getAuthB64(authValue ?: Settings.getServerAuth())
        if (auth.isNotEmpty())
            conn.header("Authorization", auth)

        val response = conn.execute()
        return when (response.statusCode()) {
            200 -> {
                response.body()
            }

            302 -> {
                ""
            }

            else -> {
                throw Exception(response.statusMessage())
            }
        }
    }

    /* the address that an https url redirects to, empty when it doesn't redirect */
    fun getRedirect(url: String, duration: Int = timeout): String {
        val conn = URL(url).openConnection() as HttpsURLConnection
        conn.hostnameVerifier = systemHostnameVerifier
        if (!isBrokenTCL) {
            conn.sslSocketFactory = TlsSocketFactory.verified()
        }
        conn.instanceFollowRedirects = false
        conn.connectTimeout = duration
        conn.readTimeout = duration
        try {
            conn.responseCode // getHeaderField() alone hides connection errors
            return conn.getHeaderField("Location") ?: ""
        } finally {
            conn.disconnect()
        }
    }

    fun isValidPublicIp4(ip: String?): Boolean {
        val address: Inet4Address? = try {
            InetAddress.getByName(ip) as? Inet4Address
        } catch (exception: UnknownHostException) {
            return false // assuming no logging, exception handling required
        }
        if (address != null) {
            return !(address.isSiteLocalAddress ||
                    address.isAnyLocalAddress ||
                    address.isLinkLocalAddress ||
                    address.isLoopbackAddress ||
                    address.isMulticastAddress)
        }
        return false
    }
}
