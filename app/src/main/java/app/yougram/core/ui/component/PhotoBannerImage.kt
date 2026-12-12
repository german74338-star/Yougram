package app.yougram.core.ui.component

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import app.yougram.feature.badge.data.BannerPhoto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Фото-баннер из файла; перечитывается, когда меняется [BannerPhoto.version]. */
@Composable
fun PhotoBannerImage(photo: BannerPhoto, modifier: Modifier = Modifier, alignment: Alignment = Alignment.Center) {
    val bitmap by produceState<ImageBitmap?>(null, photo.path, photo.version) {
        value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(photo.path)?.asImageBitmap() }
    }
    bitmap?.let { Image(bitmap = it, contentDescription = null, modifier = modifier, alignment = alignment, contentScale = ContentScale.Crop) }
}
