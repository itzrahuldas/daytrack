package com.example.daytrack.ui

import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.daytrack.DayTrackApp
import com.example.daytrack.ui.debug.DebugViewModel
import com.example.daytrack.ui.history.HistoryViewModel
import com.example.daytrack.ui.settings.BackupViewModel
import com.example.daytrack.ui.settings.SettingsViewModel
import com.example.daytrack.ui.setup.SetupViewModel
import com.example.daytrack.ui.today.TodayViewModel

private fun CreationExtras.app(): DayTrackApp = this[APPLICATION_KEY] as DayTrackApp

/** One factory for every ViewModel: they get what they need from the app's AppContainer. */
object AppViewModelProvider {
    val Factory = viewModelFactory {
        initializer {
            val c = app().container
            SettingsViewModel(c.settingsStore, c.repository, c.scheduler, c.clock, c.photoStore)
        }
        initializer {
            val c = app().container
            TodayViewModel(c.repository, c.clock, c.settingsStore, c.ocrRepository, c.moodEngine, c.quoteKeeper)
        }
        initializer {
            val c = app().container
            HistoryViewModel(c.repository, c.clock)
        }
        initializer {
            val c = app().container
            SetupViewModel(c.settingsStore, c.scheduler, c.alarmLogDao)
        }
        initializer {
            val c = app().container
            BackupViewModel(c.backupManager, c.settingsStore, app())
        }
        initializer {
            val c = app().container
            DebugViewModel(c.alarmLogDao, c.scheduler, c.repository, c.clock, c.settingsStore, c.nudges)
        }
    }
}
