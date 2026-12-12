package app.yougram.feature.badge.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import app.yougram.core.cloud.YougramCloud
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Скачанная картинка баннера; [version] меняется при обновлении файла. */
data class BannerPhoto(val path: String, val version: Long)

/**
 * Фото-баннеры. Картинка лежит на сервере Yougram Cloud, в bio — только флаг
 * (поле узора = [YougramBanner.PATTERN_PHOTO]). Клиент качает фото лишь тем, у кого флаг стоит.
 */
class PhotoBannerRepository(
    private val cloud: YougramCloud,
    private val scope: CoroutineScope,
    private val context: Context,
    /** Id своего аккаунта (ChatRepository.ownUserId). */
    val ownUserId: StateFlow<Long>,
) {
    private val _photos = MutableStateFlow<Map<Long, BannerPhoto>>(emptyMap())
    val photos: StateFlow<Map<Long, BannerPhoto>> = _photos.asStateFlow()

    private val checkedAt = ConcurrentHashMap<Long, Long>()
    private val limiter = Semaphore(3)

    /** Подгружает (или освежает по ETag раз в [REFRESH_MS]) фото-баннер пользователя. */
    fun request(userId: Long) {
        if (userId <= 0L) return
        val now = System.currentTimeMillis()
        val last = checkedAt[userId]
        if (last != null && now - last < REFRESH_MS) return
        checkedAt[userId] = now
        scope.launch {
            limiter.withPermit {
                val file = runCatching { cloud.banner(userId) }.getOrNull()
                put(userId, file)
            }
        }
    }

    /** Загружает своё фото. true — сервер принял. */
    suspend fun upload(uri: Uri): Boolean {
        val file = prepare(uri) ?: return false
        return runCatching {
            cloud.putBanner(file)
            val me = cloud.myId()
            checkedAt[me] = System.currentTimeMillis()
            put(me, file)
        }.isSuccess
    }

    suspend fun remove() {
        runCatching {
            cloud.deleteBanner()
            val me = cloud.myId()
            _photos.update { it - me }
        }
    }

    private fun put(userId: Long, file: File?) {
        _photos.update {
            if (file == null || !file.exists()) it - userId
            else it + (userId to BannerPhoto(file.absolutePath, file.lastModified()))
        }
    }

    /** Центр-кроп 4:5 (портрет, как шапка профиля в TikTok), не шире [MAX_W] px, JPEG — укладывается в лимит сервера 600 КБ. */
    private suspend fun prepare(uri: Uri): File? = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / sample > MAX_H * 2) sample *= 2
            val src = resolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: return@runCatching null
            // Окно 4:5 максимального размера внутри картинки.
            var w = src.width
            var h = w * 5 / 4
            if (h > src.height) { h = src.height; w = h * 4 / 5 }
            val cropped = Bitmap.createBitmap(src, (src.width - w) / 2, (src.height - h) / 2, w, h)
            var targetW = minOf(w, MAX_W)
            val out = File(context.cacheDir, "banner_upload.jpg")
            while (true) {
                val scaled = if (targetW < w) Bitmap.createScaledBitmap(cropped, targetW, targetW * 5 / 4, true) else cropped
                var quality = 85
                do {
                    out.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, quality, it) }
                    quality -= 10
                } while (out.length() > 580 * 1024 && quality >= 45)
                if (out.length() <= 580 * 1024 || targetW <= 400) break
                targetW = targetW * 8 / 10 // всё ещё велико — уменьшаем размер
            }
            out
        }.getOrNull()
    }

    private companion object {
        const val MAX_W = 1080
        const val MAX_H = MAX_W * 5 / 4
        const val REFRESH_MS = 10 * 60 * 1000L
    }
}
