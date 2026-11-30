package me.jstephan.iptv

import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.fragment.app.FragmentActivity
import me.jstephan.iptv.ui.IptvApp

/** A FragmentActivity for the Cast button's device picker. */
class MainActivity : FragmentActivity() {
    private val model: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // `adb shell am start -n me.jstephan.iptv/.MainActivity --ez demo true`: made-up catalogue for the screenshots.
        if (intent?.getBooleanExtra(EXTRA_DEMO, false) == true) model.startDemo()
        val isTv = packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        setContent { IptvApp(model, isTv) }
    }

    /** Back in the app: what another device changed meanwhile. */
    override fun onStart() {
        super.onStart()
        model.sync.requestSync()
    }

    private companion object {
        const val EXTRA_DEMO = "demo"
    }
}
