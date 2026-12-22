package com.apitester

import kotlinx.serialization.Serializable
import java.util.UUID

val HTTP_METHODS = listOf("GET", "POST", "PUT", "PATCH", "DELETE", "HEAD", "OPTIONS")

fun newId(): String = UUID.randomUUID().toString()

@Serializable
data class KeyValue(
    val name: String = "",
    val value: String = "",
    val enabled: Boolean = true,
    val id: String = newId(),
) {
    val isActive get() = enabled && name.isNotBlank()
}

enum class BodyType(val label: String) { NONE("None"), JSON("JSON"), TEXT("Text"), FORM("Form") }

enum class AuthType(val label: String) {
    NONE("None"), BEARER("Bearer"), BASIC("Basic"), API_KEY("API key")
}

@Serializable
data class Auth(
    val type: AuthType = AuthType.NONE,
    val token: String = "",
    val username: String = "",
    val password: String = "",
    val keyName: String = "X-API-Key",
    val keyValue: String = "",
)

@Serializable
data class ApiRequest(
    val method: String = "GET",
    val url: String = "",
    val params: List<KeyValue> = emptyList(),
    val headers: List<KeyValue> = emptyList(),
    val auth: Auth = Auth(),
    val bodyType: BodyType = BodyType.NONE,
    val body: String = "",
    val form: List<KeyValue> = emptyList(),
    val followRedirects: Boolean = true,
    val timeoutSeconds: Int = 30,
    val allowUntrustedCertificates: Boolean = false,
) {
    /** HTTP libraries, OkHttp included, refuse to send a body with these. */
    val allowsBody get() = method != "GET" && method != "HEAD"
}

@Serializable
data class SavedRequest(val name: String, val request: ApiRequest, val id: String = newId())

@Serializable
data class HistoryEntry(
    val request: ApiRequest,
    /** Null when no response arrived. */
    val status: Int?,
    val timestamp: Long,
    val id: String = newId(),
)

data class ApiResponse(
    val status: Int,
    val reason: String,
    val protocol: String,
    val finalUrl: String,
    val headers: List<Pair<String, String>>,
    /** Null when the body is binary. */
    val text: String?,
    val prettyText: String?,
    val sizeBytes: Long,
    val truncated: Boolean,
    val durationMs: Long,
)

sealed interface ResponseState {
    data object Idle : ResponseState
    data object Loading : ResponseState
    data class Success(val response: ApiResponse) : ResponseState
    data class Failure(val message: String, val untrustedCertificate: Boolean = false) : ResponseState
}
