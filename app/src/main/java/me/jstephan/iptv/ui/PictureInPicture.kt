package me.jstephan.iptv.ui

import android.app.Activity
import android.app.PictureInPictureParams
import android.os.Build
import android.util.Rational
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect

private const val WIDE = 16
private const val TALL = 9

/** Picture-in-picture's window: 16:9, entered on its own when leaving the app while [autoEnter] (Android 12+). */
fun pictureInPictureParams(autoEnter: Boolean): PictureInPictureParams = PictureInPictureParams.Builder()
    .setAspectRatio(Rational(WIDE, TALL))
    .apply { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setAutoEnterEnabled(autoEnter) }
    .build()

/** While the player shows on a phone or tablet: leaving the app keeps the picture in a small window. */
@Composable
fun PictureInPictureWhilePlaying() {
    val activity: Activity = LocalActivity.current ?: return
    if (LocalAppLayout.current.isTv) return
    DisposableEffect(activity) {
        activity.setPictureInPictureParams(pictureInPictureParams(autoEnter = true))
        onDispose { activity.setPictureInPictureParams(pictureInPictureParams(autoEnter = false)) }
    }
}
