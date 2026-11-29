package com.example.network

import com.example.data.FloorplanJsonMapper
import com.example.domain.ServerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.HeaderMap
import retrofit2.http.POST
import retrofit2.http.Url
import java.util.concurrent.TimeUnit

interface DesktopFloorplanApi {
    @POST
    suspend fun uploadFloorplan(
        @Url fullUrl: String,
        @HeaderMap headers: Map<String, String>,
        @Body payload: DesktopFloorplanPayload
    ): Response<ResponseBody>

    @GET
    suspend fun pingServer(
        @Url fullUrl: String,
        @HeaderMap headers: Map<String, String>
    ): Response<ResponseBody>
}

data class DesktopSyncResult(
    val success: Boolean,
    val statusCode: Int,
    val message: String,
    val targetUrl: String,
    val latencyMs: Long
)

class DesktopSyncService {

    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val retrofit: Retrofit = Retrofit.Builder()
        .baseUrl("http://localhost/")
        .client(okHttpClient)
        .addConverterFactory(MoshiConverterFactory.create(FloorplanJsonMapper.moshi))
        .build()

    private val api: DesktopFloorplanApi = retrofit.create(DesktopFloorplanApi::class.java)

    private val payloadAdapter = FloorplanJsonMapper.moshi.adapter(DesktopFloorplanPayload::class.java).indent("  ")

    fun serializePayloadPretty(payload: DesktopFloorplanPayload): String =
        payloadAdapter.toJson(payload)

    fun buildTargetUrl(baseUrl: String, path: String): String {
        val cleanBase = baseUrl.trim().trimEnd('/')
        val cleanPath = path.trim().let { if (it.startsWith("/")) it else "/$it" }
        return "$cleanBase$cleanPath"
    }

    private fun buildHeaders(apiKey: String): Map<String, String> {
        val map = mutableMapOf(
            "Accept" to "application/json",
            "X-DraftAR-Client" to "Android-1.0"
        )
        val trimmedKey = apiKey.trim()
        if (trimmedKey.isNotEmpty()) {
            map["Authorization"] = if (trimmedKey.startsWith("Bearer ", ignoreCase = true)) {
                trimmedKey
            } else {
                "Bearer $trimmedKey"
            }
            map["X-API-Key"] = trimmedKey
        }
        return map
    }

    suspend fun testConnection(config: ServerConfig): DesktopSyncResult = withContext(Dispatchers.IO) {
        val url = buildTargetUrl(config.baseUrl, config.healthPath.ifBlank { "/health" })
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            return@withContext DesktopSyncResult(
                success = false,
                statusCode = 0,
                message = "URL must start with http:// or https://",
                targetUrl = url,
                latencyMs = 0
            )
        }
        val start = System.currentTimeMillis()
        try {
            val response = api.pingServer(url, buildHeaders(config.apiKey))
            val latency = System.currentTimeMillis() - start
            val bodySnippet = response.body()?.string()?.take(120)?.trim().orEmpty()
            if (response.isSuccessful) {
                DesktopSyncResult(
                    success = true,
                    statusCode = response.code(),
                    message = if (bodySnippet.isNotEmpty()) "Connected (${response.code()}): $bodySnippet" else "Server reachable (HTTP ${response.code()})",
                    targetUrl = url,
                    latencyMs = latency
                )
            } else {
                DesktopSyncResult(
                    success = false,
                    statusCode = response.code(),
                    message = "HTTP ${response.code()} ${response.message()}",
                    targetUrl = url,
                    latencyMs = latency
                )
            }
        } catch (e: Exception) {
            val latency = System.currentTimeMillis() - start
            DesktopSyncResult(
                success = false,
                statusCode = 0,
                message = e.localizedMessage ?: "Connection failed",
                targetUrl = url,
                latencyMs = latency
            )
        }
    }

    suspend fun uploadFloorplan(
        config: ServerConfig,
        payload: DesktopFloorplanPayload
    ): DesktopSyncResult = withContext(Dispatchers.IO) {
        val url = buildTargetUrl(config.baseUrl, config.endpointPath.ifBlank { "/api/v1/floorplans" })
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            return@withContext DesktopSyncResult(
                success = false,
                statusCode = 0,
                message = "Server URL must begin with http:// or https://",
                targetUrl = url,
                latencyMs = 0
            )
        }
        val start = System.currentTimeMillis()
        try {
            val response = api.uploadFloorplan(url, buildHeaders(config.apiKey), payload)
            val latency = System.currentTimeMillis() - start
            val bodyText = (response.body()?.string() ?: response.errorBody()?.string()).orEmpty().take(160).trim()
            if (response.isSuccessful) {
                DesktopSyncResult(
                    success = true,
                    statusCode = response.code(),
                    message = if (bodyText.isNotEmpty()) "Synced (${response.code()}): $bodyText" else "Plan received by desktop server (HTTP ${response.code()})",
                    targetUrl = url,
                    latencyMs = latency
                )
            } else {
                DesktopSyncResult(
                    success = false,
                    statusCode = response.code(),
                    message = "Rejected (HTTP ${response.code()}): ${bodyText.ifEmpty { response.message() }}",
                    targetUrl = url,
                    latencyMs = latency
                )
            }
        } catch (e: Exception) {
            val latency = System.currentTimeMillis() - start
            DesktopSyncResult(
                success = false,
                statusCode = 0,
                message = e.localizedMessage ?: "Unable to reach desktop server",
                targetUrl = url,
                latencyMs = latency
            )
        }
    }
}
