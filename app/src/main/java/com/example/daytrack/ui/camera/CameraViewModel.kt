package com.example.daytrack.ui.camera

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import android.net.Uri
import com.example.daytrack.alarm.ReminderActions
import com.example.daytrack.data.PLAN_PHOTO_EARLIEST
import com.example.daytrack.data.PhotoSource
import com.example.daytrack.data.SettingsStore
import com.example.daytrack.data.checkGalleryPhoto
import com.example.daytrack.data.previousCheckpoint
import com.example.daytrack.util.GalleryPhoto
import com.example.daytrack.util.GalleryPhotoReader
import kotlinx.coroutines.flow.first
import com.example.daytrack.data.DayRepository
import com.example.daytrack.ui.navigation.Routes
import com.example.daytrack.util.PhotoStore
import com.example.daytrack.util.today
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.time.Clock

data class CameraUiState(
    /** "Check-in 13:00" or "Today's plan". */
    val title: String,
    val saving: Boolean = false,
    val error: String? = null,
)

/**
 * Saves the photo the camera screen took. [mode] is [Routes.MODE_PLAN] or [Routes.MODE_CHECKIN]
 * (then [checkInId] says which slot).
 */
class CameraViewModel(
    private val mode: String,
    private val checkInId: Long,
    private val repository: DayRepository,
    private val reminders: ReminderActions,
    private val photoStore: PhotoStore,
    private val clock: Clock,
    private val galleryReader: GalleryPhotoReader,
    private val settingsStore: SettingsStore,
) : ViewModel() {

    private val _state = MutableStateFlow(
        CameraUiState(title = if (mode == Routes.MODE_CHECKIN) "Check-in photo" else "Today's plan"),
    )
    val state: StateFlow<CameraUiState> = _state.asStateFlow()

    init {
        if (mode == Routes.MODE_CHECKIN) {
            viewModelScope.launch {
                repository.checkIn(checkInId)?.let { item ->
                    _state.update { it.copy(title = item.title()) }
                }
            }
        }
    }

    /**
     * Turns [capture] (the raw camera file) into the final photo, saves it for this plan or check-in,
     * then calls [onSaved]. On failure the error is shown and the capture is kept so the user can retry.
     */
    fun save(capture: File, onSaved: () -> Unit) {
        if (_state.value.saving) return
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            try {
                if (mode == Routes.MODE_CHECKIN) {
                    val item = repository.checkIn(checkInId)
                        ?: error("This check-in no longer exists. Its time may have been removed in Settings.")
                    val path = photoStore.save(capture, photoStore.checkInFile(item.date, item.slotTime))
                    reminders.saveCheckInPhoto(item.id, path)
                } else {
                    val date = clock.today()
                    val path = photoStore.save(capture, photoStore.planFile(date))
                    reminders.savePlanPhoto(date, path)
                }
                capture.delete()
                _state.update { it.copy(saving = false) }
                onSaved()
            } catch (e: Exception) {
                _state.update { it.copy(saving = false, error = "Could not save the photo: ${e.message}") }
            }
        }
    }

    /**
     * Saves a photo picked from the gallery ([uri] from the Photo Picker), but only if it was taken today and after the
     * previous checkpoint (the morning plan: after 05:00). An older photo is refused and nothing is saved. A good one
     * goes through the same [PhotoStore] (rotation, size, compression) as a camera photo and is recorded as GALLERY.
     */
    fun saveFromGallery(uri: Uri, onSaved: () -> Unit) {
        if (_state.value.saving) return
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            var picked: GalleryPhoto? = null
            try {
                val zone = clock.zone
                val photo = galleryReader.read(uri, zone).also { picked = it }
                val item = if (mode == Routes.MODE_CHECKIN) {
                    repository.checkIn(checkInId)
                        ?: error("This check-in no longer exists. Its time may have been removed in Settings.")
                } else null
                val date = item?.date ?: clock.today()
                val earliest = if (item == null) {
                    PLAN_PHOTO_EARLIEST
                } else {
                    val slots = repository.checkInsOf(date).map { it.slotTime }
                    previousCheckpoint(item.slotTime, slots, repository.scheduleOf(date).morningStart)
                }
                val refusal = checkGalleryPhoto(photo.capturedAt, date, earliest, zone)
                if (refusal != null) {
                    _state.update { it.copy(saving = false, error = refusal.message) }
                    return@launch
                }
                if (item != null) {
                    val path = photoStore.save(photo.file, photoStore.checkInFile(item.date, item.slotTime))
                    reminders.saveCheckInPhoto(item.id, path, PhotoSource.GALLERY, photo.capturedAt)
                } else {
                    val path = photoStore.save(photo.file, photoStore.planFile(date))
                    reminders.savePlanPhoto(date, path, PhotoSource.GALLERY, photo.capturedAt)
                }
                _state.update { it.copy(saving = false) }
                onSaved()
            } catch (e: Exception) {
                _state.update { it.copy(saving = false, error = "Could not save the photo: ${e.message}") }
            } finally {
                picked?.file?.delete()
            }
        }
    }

    fun showError(message: String) = _state.update { it.copy(error = message) }
}
