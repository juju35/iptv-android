package me.jstephan.iptv

import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.fragment.app.FragmentActivity
import me.jstephan.iptv.tv.TvHome
import me.jstephan.iptv.ui.IptvApp
import me.jstephan.iptv.ui.pictureInPictureParams

/** A FragmentActivity for the Cast button's device picker. */
class MainActivity : FragmentActivity() {
    private val model: AppViewModel by viewModels()
    private var isTv = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Debug builds only (the screenshots'): `adb shell am start -n me.jstephan.iptv/.MainActivity --ez demo true` shows a
        // made-up catalogue, `--es tab live` opens a tab, `--es query …` types a search. Another app can't switch them on.
        if (BuildConfig.DEBUG) demoExtras(intent)
        isTv = packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        setContent { IptvApp(model, isTv) }
        if (savedInstanceState == null) openLink(intent)
    }

    private fun demoExtras(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_DEMO, false) == true) model.startDemo()
        intent?.getStringExtra(EXTRA_TAB)?.let { name -> Tab.entries.firstOrNull { it.name.equals(name, ignoreCase = true) } }
            ?.let { model.tab = it }
        intent?.getStringExtra(EXTRA_QUERY)?.let { model.demoQuery = it }
    }

    /** Leaving the app while a film or channel plays, before Android 12 (later, the player's params enter on their own). */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!isTv && model.playback != null && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            enterPictureInPictureMode(pictureInPictureParams(autoEnter = false))
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        model.isInPictureInPicture = isInPictureInPictureMode
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openLink(intent)
    }

    /** A card of Android TV's home screen: its page or playback once the lists are there. */
    private fun openLink(intent: Intent?) {
        val (id, play) = TvHome.parse(this, intent?.data) ?: return
        model.stopPlayback()
        model.pendingLink = id to play
    }

    /** Back in the app: what another device changed meanwhile. */
    override fun onStart() {
        super.onStart()
        model.sync.requestSync()
    }

    private companion object {
        const val EXTRA_DEMO = "demo"
        const val EXTRA_TAB = "tab"
        const val EXTRA_QUERY = "query"
    }
}
