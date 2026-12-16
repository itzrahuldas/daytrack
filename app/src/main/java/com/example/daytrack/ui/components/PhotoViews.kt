package com.example.daytrack.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.daytrack.DayTrackApp
import com.example.daytrack.util.PHOTO_MAX_SIDE

private const val THUMBNAIL_SIDE = 240
private const val BANNER_SIDE = 720

/** The state of loading a saved photo. */
private sealed interface PhotoState {
    data object Loading : PhotoState
    data object Missing : PhotoState
    data class Loaded(val image: ImageBitmap) : PhotoState
}

/** Loads a saved photo (upright, shrunk to [maxSide] px) off the main thread. */
@Composable
private fun rememberPhoto(path: String?, maxSide: Int): PhotoState {
    val store = (LocalContext.current.applicationContext as DayTrackApp).container.photoStore
    val state by produceState<PhotoState>(initialValue = PhotoState.Loading, path, maxSide) {
        value = if (path == null) {
            PhotoState.Missing
        } else {
            store.load(path, maxSide)?.let { PhotoState.Loaded(it.asImageBitmap()) } ?: PhotoState.Missing
        }
    }
    return state
}

/**
 * A small square preview of a saved photo. With no photo it is an empty grey square; when a photo
 * was saved but its file is gone (deleted by the clean-up) it says "Removed".
 * Only a photo that loaded can be tapped ([onClick]).
 */
@Composable
fun PhotoThumbnail(path: String?, size: Dp, fromGallery: Boolean = false, onClick: () -> Unit) {
    val state = rememberPhoto(path, THUMBNAIL_SIDE)
    val image = (state as? PhotoState.Loaded)?.image
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .then(if (image != null) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = "Photo thumbnail. Tap to enlarge.",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else if (path != null && state == PhotoState.Missing) {
            Text("Removed", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (fromGallery && image != null) GalleryBadge(Modifier.align(Alignment.BottomStart).padding(4.dp))
    }
}

/** A small "Gallery" tag for a photo that was picked from the gallery instead of taken with the camera. */
@Composable
fun GalleryBadge(modifier: Modifier = Modifier) {
    Text(
        "Gallery",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/** A wide photo for the Today and day-detail cards: [height] tall, cropped to fill, tap to enlarge. */
@Composable
fun PhotoBanner(path: String, height: Dp, description: String, fromGallery: Boolean = false, onClick: () -> Unit) {
    val state = rememberPhoto(path, BANNER_SIDE)
    val image = (state as? PhotoState.Loaded)?.image
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .then(if (image != null) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = "$description. Tap to enlarge.",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else if (state == PhotoState.Missing) {
            Text("Photo removed", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (fromGallery && image != null) GalleryBadge(Modifier.align(Alignment.BottomStart).padding(8.dp))
    }
}

/** A photo shown full screen on black; tap anywhere to close. */
@Composable
fun FullScreenPhoto(title: String, path: String, onClose: () -> Unit) {
    val image = (rememberPhoto(path, PHOTO_MAX_SIDE) as? PhotoState.Loaded)?.image
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .clickable(onClick = onClose),
            contentAlignment = Alignment.Center,
        ) {
            if (image != null) {
                Image(
                    bitmap = image,
                    contentDescription = "$title, full screen. Tap to close.",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Text(
                title,
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(16.dp),
            )
        }
    }
}
