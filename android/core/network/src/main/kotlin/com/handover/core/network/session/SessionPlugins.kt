package com.handover.core.network.session

import io.ktor.client.call.save
import io.ktor.client.plugins.api.ClientPlugin
import io.ktor.client.plugins.api.Send
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.request
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.encodedPath
import io.ktor.http.isSuccess
import java.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * supabase-kt ends the session on every answer to a token refresh that it does not count as a
 * network problem, such as "too many requests" or the page of a hotel network. Only a refusal by
 * the Auth server may do that: anything else is reported as a network problem, and tried again.
 */
internal val KeepSessionOnTrouble: ClientPlugin<Unit> = createClientPlugin("KeepSessionOnTrouble") {
    on(Send) { request ->
        val call = proceed(request)
        if (!request.isTokenRefresh || call.response.status.isSuccess()) {
            call
        } else {
            val saved = call.save()
            val status = saved.response.status
            if (!isRefusal(status, saved.response.bodyAsText())) throw IOException("Token refresh answered with HTTP ${status.value}")
            saved
        }
    }
}

/** Reports the access token of every request the server answers with 401. */
internal fun reportRefusedToken(onRefused: (String) -> Unit): ClientPlugin<Unit> = createClientPlugin("ReportRefusedToken") {
    onResponse { response ->
        if (response.status == HttpStatusCode.Unauthorized) {
            response.request.headers[HttpHeaders.Authorization]?.removePrefix("Bearer ")?.let(onRefused)
        }
    }
}

private val HttpRequestBuilder.isTokenRefresh: Boolean
    get() = url.encodedPath.endsWith("/auth/v1/token") && url.parameters["grant_type"] == "refresh_token"

/** About the moment and not the token. "Conflict" is the answer to refreshes that get in each other's way. */
private val TRY_AGAIN = setOf(HttpStatusCode.RequestTimeout, HttpStatusCode.Conflict, HttpStatusCode.TooManyRequests)

/** The Auth server names the reason in `error_code`, `code` or `error`, depending on its version. */
internal fun isRefusal(status: HttpStatusCode, body: String): Boolean {
    if (status.value !in 400..499 || status in TRY_AGAIN) return false
    val json = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return false
    return listOf("error_code", "code", "error").any { (json[it] as? JsonPrimitive)?.isString == true }
}
