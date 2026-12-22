package com.example.update

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class AppUpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val downloadUrl: String,
    val releaseUrl: String,
    val notes: String = "",
    val publishedAt: String = ""
)

sealed interface AppUpdateState {
    data object Idle : AppUpdateState
    data object Checking : AppUpdateState
    data object UpToDate : AppUpdateState
    data object NotConfigured : AppUpdateState
    data class UpdateAvailable(val info: AppUpdateInfo) : AppUpdateState
    data class Error(val message: String) : AppUpdateState
}

object AppUpdateChecker {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /**
     * Checks remote version.json over HTTPS. Returns null when up to date or not newer.
     */
    suspend fun checkForUpdate(
        updateCheckUrl: String,
        currentVersionCode: Int
    ): Result<AppUpdateInfo?> = withContext(Dispatchers.IO) {
        val cleanUrl = updateCheckUrl.trim()
        if (!isSafeHttpsUrl(cleanUrl)) {
            return@withContext Result.failure(IllegalStateException("URL de actualización no configurada."))
        }
        try {
            val request = Request.Builder()
                .url(cleanUrl)
                .header("Cache-Control", "no-cache")
                .header("Accept", "application/json")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val msg = if (response.code == 404) {
                        "No se encontró version.json (HTTP 404). Verifica que el repo sea público y que exista en Releases."
                    } else {
                        "Servidor respondió HTTP ${response.code}"
                    }
                    return@withContext Result.failure(IllegalStateException(msg))
                }
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) {
                    return@withContext Result.failure(IllegalStateException("Respuesta vacía del servidor."))
                }
                val info = parseUpdateJson(body, currentVersionCode)
                Result.success(info)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Pure JSON parser returning [AppUpdateInfo] only if remote versionCode > [currentVersionCode]
     * and at least one safe https:// URL is present.
     */
    fun parseUpdateJson(rawJson: String, currentVersionCode: Int): AppUpdateInfo? {
        val json = JSONObject(rawJson.trim().trimStart('\uFEFF'))
        val remoteCode = json.optInt("versionCode", 0)
        if (remoteCode <= currentVersionCode) return null

        val remoteName = json.optString("versionName", "1.0.$remoteCode").trim()
            .ifEmpty { "1.0.$remoteCode" }
        val downloadUrl = json.optString("downloadUrl", "").trim()
            .takeIf { isSafeHttpsUrl(it) }.orEmpty()
        val releaseUrl = json.optString("releaseUrl", "").trim()
            .takeIf { isSafeHttpsUrl(it) }.orEmpty()

        if (downloadUrl.isEmpty() && releaseUrl.isEmpty()) return null

        val notes = if (json.has("notes") && !json.isNull("notes")) {
            json.optString("notes", "").trim()
        } else {
            ""
        }
        val publishedAt = if (json.has("publishedAt") && !json.isNull("publishedAt")) {
            json.optString("publishedAt", "").trim()
        } else {
            ""
        }

        return AppUpdateInfo(
            versionCode = remoteCode,
            versionName = remoteName,
            downloadUrl = downloadUrl.ifEmpty { releaseUrl },
            releaseUrl = releaseUrl.ifEmpty { downloadUrl },
            notes = notes,
            publishedAt = publishedAt
        )
    }

    fun isSafeHttpsUrl(url: String): Boolean {
        val trimmed = url.trim()
        return trimmed.startsWith("https://", ignoreCase = true) && trimmed.length > 10
    }

    fun openDownloadUrl(context: Context, info: AppUpdateInfo): Boolean {
        val target = info.downloadUrl.takeIf { isSafeHttpsUrl(it) }
            ?: info.releaseUrl.takeIf { isSafeHttpsUrl(it) }
            ?: return false
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(target)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: Exception) {
            false
        }
    }
}
