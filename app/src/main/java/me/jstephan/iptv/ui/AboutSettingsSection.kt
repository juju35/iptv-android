package me.jstephan.iptv.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import me.jstephan.iptv.BuildConfig
import me.jstephan.iptv.R

private const val PRIVACY_URL = "https://github.com/juju35/iptv-android/blob/main/PRIVACY.md"
private const val SOURCE_URL = "https://github.com/juju35/iptv-android"

/**
 * Settings › About, as on Apple: the version, the privacy policy, the source code, and the credits the services and libraries
 * the app uses ask for (TMDB's logo and notice, TVmaze, libVLC).
 */
@Composable
fun AboutSettingsSection(modifier: Modifier = Modifier) {
    val isTv = LocalAppLayout.current.isTv
    Column(modifier.widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.about_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.about_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE))
        AboutLink(R.string.about_privacy, PRIVACY_URL, isTv)
        AboutLink(R.string.about_source, SOURCE_URL, isTv)
        // On TV the D-pad only scrolls to what can take focus: the credits are one focusable block there.
        Column(
            if (isTv) Modifier.focusable() else Modifier,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Credit(R.string.about_no_content)
            Logo(R.drawable.tmdb_logo, "TMDB", 12.dp)
            Credit(R.string.tmdb_notice)
            Logo(R.drawable.tvmaze_logo, "TVmaze", 16.dp)
            Credit(R.string.tvmaze_credit)
            Logo(R.drawable.vlc_cone, "VLC", 20.dp)
            Credit(R.string.vlc_credit)
        }
    }
}

/** A button that opens the page; on TV, which often has no browser, the address to type elsewhere. */
@Composable
private fun AboutLink(@StringRes label: Int, url: String, isTv: Boolean) {
    if (isTv) {
        Text(
            stringResource(R.string.about_link, stringResource(label), url),
            style = MaterialTheme.typography.bodySmall,
            color = Palette.TextDim,
            modifier = Modifier.focusable(),
        )
    } else {
        val context = LocalContext.current
        OutlinedButton(onClick = { context.openPage(url) }) { Text(stringResource(label)) }
    }
}

@Composable
private fun Logo(@DrawableRes image: Int, name: String, height: Dp) {
    Image(painterResource(image), contentDescription = name, modifier = Modifier.padding(top = 4.dp).height(height))
}

@Composable
private fun Credit(@StringRes text: Int) {
    Text(stringResource(text), style = MaterialTheme.typography.bodySmall, color = Palette.TextDim)
}

private fun Context.openPage(url: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (error: ActivityNotFoundException) {
        // No browser: nothing to open it with.
    }
}
