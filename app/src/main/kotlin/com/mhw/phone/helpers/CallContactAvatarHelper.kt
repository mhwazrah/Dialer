package com.mhw.phone.helpers

import android.content.Context
import android.graphics.*
import android.util.Size
import com.goodwy.commons.helpers.isQPlus
import com.mhw.phone.R
import androidx.core.net.toUri
import androidx.core.graphics.createBitmap
import com.mhw.phone.views.squircleBitmap

class CallContactAvatarHelper(private val context: Context) {
    fun getCallContactAvatar(photoUri: String?, round: Boolean = true, width: Int = 0, height: Int = 0): Bitmap? {
        if (photoUri.isNullOrEmpty()) return null
        val photoUriParse = photoUri.toUri()
        return try {
            val contentResolver = context.contentResolver
            val defaultSize = context.resources.getDimension(R.dimen.list_avatar_size).toInt()
            val size = if (round || width <= 0 || height <= 0) Size(defaultSize, defaultSize) else Size(width, height)
            val bitmap = if (isQPlus()) {
                contentResolver.loadThumbnail(photoUriParse, size, null)
            } else {
                contentResolver.openInputStream(photoUriParse)?.use { BitmapFactory.decodeStream(it) }
            } ?: return null
            if (round) squircleBitmap(bitmap).also { bitmap.recycle() } else bitmap
        } catch (_: Exception) {
            null
        }
    }

}
