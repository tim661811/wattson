package dev.wattson.app

import java.net.HttpURLConnection
import java.net.URL

/**
 * The one HTTPS POST in the app (EcoFlowLoginClient's injected transport).
 * HttpURLConnection on purpose: one call does not justify an HTTP client
 * dependency. Reads the error stream too, since EcoFlow returns its failure
 * JSON ("Password error") with non-2xx status codes.
 */
object HttpJsonPoster {
    fun post(url: String, body: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        return try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Accept", "application/json")
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val stream = if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream
            stream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally {
            connection.disconnect()
        }
    }
}
