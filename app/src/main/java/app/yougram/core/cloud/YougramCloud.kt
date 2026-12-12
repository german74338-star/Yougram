package app.yougram.core.cloud

import android.content.Context
import app.yougram.core.settings.SettingsBackup
import app.yougram.core.telegram.TelegramClient
import dev.g000sha256.tdl.TdlResult
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Клиент Yougram Cloud (Cloudflare Worker + R2): фото-баннеры и копии настроек.
 * Без авторизации: запросы идут от id текущего аккаунта, поэтому нужна активная сессия Telegram.
 */
class YougramCloud(
    private val telegram: TelegramClient,
    private val context: Context,
) {
    private val client get() = telegram.client
    private val bannerDir = File(context.cacheDir, "cloud_banners").apply { mkdirs() }

    /** Id текущего аккаунта; без входа в Telegram — ошибка. */
    suspend fun myId(): Long =
        when (val me = client.getMe()) {
            is TdlResult.Success -> me.result.id
            is TdlResult.Failure -> throw IOException("Нет активной сессии Telegram")
        }

    // ------------------------------------------------------------ баннеры

    suspend fun putBanner(jpeg: File) {
        val uid = myId()
        val resp = http("PUT", "/banner", uid, jpeg.readBytes(), "image/jpeg")
        if (resp.code != 200) throw IOException("banner ${resp.code}: ${resp.text()}")
        jpeg.copyTo(File(bannerDir, "$uid.jpg"), overwrite = true)
    }

    suspend fun deleteBanner() {
        val uid = myId()
        http("DELETE", "/banner", uid)
        File(bannerDir, "$uid.jpg").delete()
        File(bannerDir, "$uid.etag").delete()
    }

    /** Баннер пользователя: из кэша, обновляется по ETag. null — баннера нет. */
    suspend fun banner(userId: Long): File? = withContext(Dispatchers.IO) {
        val file = File(bannerDir, "$userId.jpg")
        val etagFile = File(bannerDir, "$userId.etag")
        val conn = open("GET", "/banner/$userId")
        if (file.exists() && etagFile.exists()) conn.setRequestProperty("If-None-Match", etagFile.readText())
        try {
            when (conn.responseCode) {
                200 -> {
                    val tmp = File(bannerDir, "$userId.tmp")
                    conn.inputStream.use { input -> tmp.outputStream().use { input.copyTo(it) } }
                    tmp.renameTo(file)
                    conn.getHeaderField("ETag")?.let { etagFile.writeText(it) }
                    file
                }
                304 -> file
                404 -> { file.delete(); etagFile.delete(); null }
                else -> file.takeIf { it.exists() } // сервер недоступен — показываем старое
            }
        } catch (e: IOException) {
            file.takeIf { it.exists() }
        } finally {
            conn.disconnect()
        }
    }

    // ------------------------------------------------------------ настройки

    suspend fun uploadSettings() {
        val uid = myId()
        val tmp = File(context.cacheDir, "cloud-settings.zip")
        tmp.outputStream().use { SettingsBackup.export(context, it) }
        val resp = http("PUT", "/settings", uid, tmp.readBytes(), "application/zip")
        tmp.delete()
        if (resp.code != 200) throw IOException("settings ${resp.code}: ${resp.text()}")
    }

    /** Скачивает и применяет копию. После успеха — SettingsBackup.restart(context). */
    suspend fun restoreSettings(): Result<Unit> = runCatching {
        val resp = http("GET", "/settings", myId())
        if (resp.code == 404) error("В облаке нет копии")
        if (resp.code != 200) error("Ошибка сервера ${resp.code}")
        resp.bytes.inputStream().use { SettingsBackup.import(context, it).getOrThrow() }
    }

    // ------------------------------------------------------------ http

    private class Resp(val code: Int, val bytes: ByteArray) { fun text() = bytes.decodeToString() }

    private fun open(method: String, path: String): HttpURLConnection =
        (URL(BASE_URL + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 60_000
            setRequestProperty("User-Agent", "Yougram/${app.yougram.BuildConfig.VERSION_NAME}")
        }

    private suspend fun http(
        method: String, path: String, userId: Long,
        body: ByteArray? = null, contentType: String? = null,
    ): Resp = withContext(Dispatchers.IO) {
        val conn = open(method, path)
        try {
            conn.setRequestProperty("X-User-Id", userId.toString())
            if (body != null) {
                conn.doOutput = true
                contentType?.let { conn.setRequestProperty("Content-Type", it) }
                conn.setFixedLengthStreamingMode(body.size)
                conn.outputStream.use { it.write(body) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            Resp(code, stream?.use { it.readBytes() } ?: ByteArray(0))
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        const val BASE_URL = "https://yougram-cloud.sdc9930222.workers.dev"
    }
}
