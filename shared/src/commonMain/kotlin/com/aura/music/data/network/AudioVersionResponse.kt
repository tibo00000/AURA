package com.aura.music.data.network

import io.ktor.client.call.body
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private val audioVersionJson = Json { ignoreUnknownKeys = true }

/** These endpoints may return either the AURA envelope or FastAPI's HTTP detail. */
internal suspend inline fun <reified T> HttpResponse.audioVersionBody(): AuraResponse<T> {
    if (status.isSuccess()) return body()
    val payload = bodyAsText()
    val canonical = runCatching { audioVersionJson.decodeFromString<AuraResponse<T>>(payload).error }.getOrNull()
    if (canonical != null) return AuraResponse(error = canonical)
    val detail = runCatching {
        (audioVersionJson.parseToJsonElement(payload) as? JsonObject)?.get("detail") as? JsonPrimitive
    }.getOrNull()?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }
    return AuraResponse(error = ApiError(
        code = "http_${status.value}",
        message = detail ?: "La demande de version audio a échoué (HTTP ${status.value}).",
        retryable = status.value == 429 || status.value >= 500,
    ))
}
