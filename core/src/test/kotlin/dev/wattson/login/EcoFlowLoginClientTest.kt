package dev.wattson.login

import java.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EcoFlowLoginClientTest {
    private val successResponse = """{"data":{"user":{"userId":"1234567890123456789"}}}"""

    @Test
    fun theBodyCarriesABase64PasswordAndRoutesEmailVsPhone()  {
        val emailBody = Json.parseToJsonElement(
            EcoFlowLoginClient.buildLoginBody("tim@example.com", "hunter2"),
        ).jsonObject
        val phoneBody = Json.parseToJsonElement(
            EcoFlowLoginClient.buildLoginBody("0612345678", "hunter2"),
        ).jsonObject

        assertEquals("aHVudGVyMg==", emailBody.getValue("password").jsonPrimitive.content)
        assertEquals("tim@example.com", emailBody.getValue("email").jsonPrimitive.content)
        assertEquals("IOT_APP", emailBody.getValue("scene").jsonPrimitive.content)
        assertEquals("0612345678", phoneBody.getValue("phone").jsonPrimitive.content)
        assertTrue("email" !in phoneBody)
    }

    @Test
    fun aSuccessfulLoginReturnsTheUserId() {
        val client = EcoFlowLoginClient { _, _ -> successResponse }

        val result = client.login("tim@example.com", "hunter2")

        assertEquals(LoginResult.Success("1234567890123456789"), result)
    }

    @Test
    fun fallsBackToTheGlobalHostWhenTheEuHostIsUnreachable() {
        val urlsTried = mutableListOf<String>()
        val client = EcoFlowLoginClient { url, _ ->
            urlsTried += url
            if ("api-e." in url) throw IOException("unreachable") else successResponse
        }

        val result = client.login("tim@example.com", "hunter2")

        assertEquals(LoginResult.Success("1234567890123456789"), result)
        assertEquals(
            listOf("https://api-e.ecoflow.com/auth/login", "https://api.ecoflow.com/auth/login"),
            urlsTried,
        )
    }

    @Test
    fun surfacesTheServersMessageOnRejectedCredentials() {
        val client = EcoFlowLoginClient { _, _ -> """{"message":"Password error"}""" }

        val result = client.login("tim@example.com", "wrong")

        assertTrue(result is LoginResult.Failure)
        assertTrue("Password error" in result.reason)
    }

    @Test
    fun survivesNonJsonResponses() {
        val client = EcoFlowLoginClient { _, _ -> "<html>gateway timeout</html>" }

        assertTrue(client.login("tim@example.com", "hunter2") is LoginResult.Failure)
    }

    @Test
    fun reportsAMissingUserIdWhenTheResponseShapeIsUnrecognized() {
        // Valid JSON, no userId, no message: e.g. EcoFlow restructures the success envelope.
        val client = EcoFlowLoginClient { _, _ -> """{"data":{"account":{}}}""" }

        val result = client.login("tim@example.com", "hunter2")

        assertEquals(LoginResult.Failure("Login response carried no userId"), result)
    }
}
