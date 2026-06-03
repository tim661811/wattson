package dev.wattson.login

import java.io.IOException
import java.util.Base64
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

sealed interface LoginResult {
    data class Success(val userId: String) : LoginResult

    data class Failure(val reason: String) : LoginResult
}

/**
 * The one-time EcoFlow login that yields the account User ID (the only cloud
 * interaction Wattson ever performs; everything after it is offline BLE).
 * Ported from ha-ef-ble's login flow via tools/phase0/fetch_user_id.py.
 *
 * [postJson] performs one HTTPS POST and returns the response body; it is
 * injected so the protocol logic is JVM-testable and the Android side only
 * supplies a thin HttpURLConnection implementation. Contract: the function
 * must return the response body for error statuses too (read the error
 * stream on non-2xx), because EcoFlow sends its rejection reasons, like
 * "Password error", as a JSON body on error responses. The HTTP status code
 * deliberately does not cross this boundary in v1; classification is
 * body-only.
 */
class EcoFlowLoginClient(
    private val postJson: (url: String, body: String) -> String,
) {
    fun login(identifier: String, password: String): LoginResult {
        val body = buildLoginBody(identifier, password)
        var lastFailure: LoginResult.Failure? = null
        for (host in LOGIN_HOSTS) {
            val responseText = try {
                postJson("https://$host/auth/login", body)
            } catch (networkError: IOException) {
                lastFailure = LoginResult.Failure("Could not reach $host: ${networkError.message}")
                continue
            }
            when (val result = parseLoginResponse(responseText)) {
                is LoginResult.Success -> return result
                is LoginResult.Failure -> lastFailure = result
            }
        }
        return lastFailure ?: LoginResult.Failure("No login hosts configured")
    }

    companion object {
        /** EU host first (the account's region); the global host is the fallback. */
        private val LOGIN_HOSTS = listOf("api-e.ecoflow.com", "api.ecoflow.com")

        fun buildLoginBody(identifier: String, password: String): String {
            val encodedPassword = Base64.getEncoder().encodeToString(password.toByteArray(Charsets.UTF_8))
            val body = buildJsonObject {
                put("scene", "IOT_APP")
                put("appVersion", "1.0.0")
                put("password", encodedPassword)
                putJsonObject("oauth") { put("bundleId", "com.ef.EcoFlow") }
                put("userType", "ECOFLOW")
                if ("@" in identifier) put("email", identifier) else put("phone", identifier)
            }
            return body.toString()
        }

        fun parseLoginResponse(responseText: String): LoginResult {
            // Two catches on purpose: parseToJsonElement throws SerializationException on
            // malformed JSON, and .jsonObject throws IllegalArgumentException when the
            // response parses to a non-object (e.g. a bare string).
            val root = try {
                Json.parseToJsonElement(responseText).jsonObject
            } catch (parseError: SerializationException) {
                return LoginResult.Failure("Unexpected response from EcoFlow (not JSON)")
            } catch (parseError: IllegalArgumentException) {
                return LoginResult.Failure("Unexpected response from EcoFlow (not JSON)")
            }
            val userId = root["data"]?.jsonObject?.get("user")?.jsonObject
                ?.get("userId")?.jsonPrimitive?.content
            if (userId != null) return LoginResult.Success(userId)
            val serverMessage = root["message"]?.jsonPrimitive?.content
            return LoginResult.Failure(serverMessage ?: "Login response carried no userId")
        }
    }
}
