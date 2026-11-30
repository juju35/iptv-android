package me.jstephan.iptv

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.jstephan.iptv.data.GuidePreferences
import me.jstephan.iptv.data.GuideSettings
import me.jstephan.iptv.data.Organize
import me.jstephan.iptv.data.OrganizeSettings
import me.jstephan.iptv.data.PlayerEngine
import me.jstephan.iptv.data.PlayerSettings

/** The app's settings as state, and their changes saved. */
class AppSettings(application: Application, private val scope: CoroutineScope) {
    private val guideSettings = GuideSettings(application)
    private val playerSettings = PlayerSettings(application)
    private val organizeSettings = OrganizeSettings(application)

    val guide: StateFlow<GuidePreferences> = guideSettings.preferences.stateIn(scope, SharingStarted.Eagerly, GuidePreferences())

    val organize: StateFlow<Organize> = organizeSettings.values.stateIn(scope, SharingStarted.Eagerly, Organize())

    var playerEngine by mutableStateOf(PlayerEngine.AUTO)
        private set

    init {
        scope.launch { playerSettings.engine.collect { playerEngine = it } }
    }

    fun updateGuide(preferences: GuidePreferences) {
        scope.launch { guideSettings.update(preferences) }
    }

    fun choosePlayerEngine(engine: PlayerEngine) {
        scope.launch { playerSettings.setEngine(engine) }
    }

    fun updateOrganize(transform: (Organize) -> Organize) {
        scope.launch { organizeSettings.update(transform) }
    }
}
