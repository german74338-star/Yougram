package app.yougram.core.cloud

import androidx.compose.runtime.staticCompositionLocalOf
import app.yougram.feature.badge.data.BannerPhoto
import app.yougram.feature.badge.data.PhotoBannerRepository

/** Скачанные фото-баннеры: userId -> файл. */
val LocalPhotoBanners = staticCompositionLocalOf<Map<Long, BannerPhoto>> { emptyMap() }

/** Репозиторий фото-баннеров (загрузка своего, удаление). */
val LocalPhotoBannerRepository = staticCompositionLocalOf<PhotoBannerRepository?> { null }

/** Клиент сервера Yougram Cloud. */
val LocalYougramCloud = staticCompositionLocalOf<YougramCloud?> { null }
