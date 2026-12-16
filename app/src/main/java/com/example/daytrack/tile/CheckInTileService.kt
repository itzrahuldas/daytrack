package com.example.daytrack.tile

import android.app.PendingIntent
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.example.daytrack.DayTrackApp
import com.example.daytrack.MainActivity
import com.example.daytrack.R
import com.example.daytrack.ui.navigation.Routes
import com.example.daytrack.util.today
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.time.ZonedDateTime

/**
 * The Quick Settings tile "Check in now". Its subtitle shows what is due, and a tap opens the Camera for the checkpoint
 * that is due now (or the next one). The tile only reads the database; it never writes anything.
 */
class CheckInTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onStartListening() {
        scope.launch { render(load()) }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        // A locked phone first asks for the screen lock; the camera opens right after.
        unlockAndRun {
            val info = runBlocking { load() }
            val intent = when (val target = info.target) {
                TileTarget.PlanCamera -> MainActivity.cameraIntent(this, Routes.MODE_PLAN)
                is TileTarget.CheckInCamera -> MainActivity.cameraIntent(this, Routes.MODE_CHECKIN, target.checkInId)
                TileTarget.Review -> MainActivity.reviewIntent(this, java.time.LocalDate.now((application as DayTrackApp).container.clock))
                null -> Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            // The Intent version of startActivityAndCollapse throws on Android 14 and later: use a PendingIntent.
            val pending = PendingIntent.getActivity(this, TILE_REQUEST_CODE, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            startActivityAndCollapse(pending)
        }
    }

    private suspend fun load(): TileInfo {
        val container = (application as DayTrackApp).container
        val today = container.clock.today()
        container.repository.ensureDay(today)
        val state = container.repository.observeDay(today).first()
        return tileInfo(ZonedDateTime.now(container.clock), state, container.settingsStore.settings.first())
    }

    private fun render(info: TileInfo) {
        val tile = qsTile ?: return
        tile.label = "Check in now"
        tile.subtitle = info.subtitle
        tile.state = if (info.due) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }

    companion object {
        private const val TILE_REQUEST_CODE = 700

        /** Asks Android to redraw the tile soon (only has an effect while the tile is added and its panel is open). */
        fun requestRefresh(context: Context) {
            runCatching { requestListeningState(context, ComponentName(context, CheckInTileService::class.java)) }
        }

        /**
         * Shows Android's own "Add tile?" prompt. [onResult] gets a short sentence about what happened.
         * Android shows the prompt only while the app is in front, and may refuse after repeated "No" answers.
         */
        fun requestAdd(context: Context, onResult: (String) -> Unit) {
            val manager = context.getSystemService(StatusBarManager::class.java)
            manager.requestAddTileService(
                ComponentName(context, CheckInTileService::class.java),
                "Check in now",
                Icon.createWithResource(context, R.drawable.ic_tile_camera),
                context.mainExecutor,
            ) { result ->
                onResult(
                    when (result) {
                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> "The tile was added to Quick Settings."
                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> "The tile is already in Quick Settings."
                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> "The tile was not added."
                        else -> "Android could not show the prompt (code $result). Add it by hand: swipe down twice, tap the pencil, drag \"Check in now\" in."
                    },
                )
            }
        }
    }
}
