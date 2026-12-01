package me.jstephan.iptv.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import me.jstephan.iptv.AppViewModel
import me.jstephan.iptv.R
import me.jstephan.iptv.model.ProviderKind

/**
 * While the first lists load, as on iptv for Apple: the icon across the whole screen (its gradient edge to edge, the TV large
 * in the middle), the provider and "Loading…" at the bottom, and after a few seconds the way out (another provider, Settings):
 * a provider slow to answer shouldn't hold the app.
 */
@Composable
fun SplashScreen(model: AppViewModel, onSettings: () -> Unit) {
    val provider by model.selected.collectAsState()
    val providers by model.providers.collectAsState()
    var offersWayOut by remember(provider?.id) { mutableStateOf(false) }
    LaunchedEffect(provider?.id) {
        delay(WAY_OUT_MILLIS)
        offersWayOut = true
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Image(
            painterResource(R.drawable.ic_launcher_background),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        // The adaptive icon's TV keeps to its middle two thirds: drawn this large, it fills the screen as on Apple.
        Image(
            painterResource(R.drawable.ic_launcher_foreground),
            contentDescription = null,
            modifier = Modifier.align(Alignment.Center).size(minOf(maxWidth, maxHeight) * MARK_SCALE),
        )
        Column(
            Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val shadowed = MaterialTheme.typography.bodyMedium.copy(shadow = halo)
            CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.size(28.dp))
            provider?.let {
                Text(
                    it.name,
                    style = MaterialTheme.typography.titleMedium.copy(shadow = halo),
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White.copy(alpha = 0.9f),
                )
            }
            Text(stringResource(R.string.loading), style = shadowed, color = Color.White.copy(alpha = 0.75f))
            AnimatedVisibility(visible = offersWayOut, enter = fadeIn()) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    providers.filter { it.id != provider?.id && it.kind != ProviderKind.DEMO }.forEach { other ->
                        SplashButton(other.name) { model.selectProvider(other.id) }
                    }
                    SplashButton(stringResource(R.string.tab_settings), onSettings)
                }
            }
        }
    }
}

@Composable
private fun SplashButton(label: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)) { Text(label) }
}

/** A soft dark halo under the text, over the bright end of the gradient. */
private val halo = Shadow(color = Color.Black.copy(alpha = 0.4f), offset = Offset(0f, 1f), blurRadius = 8f)

private const val WAY_OUT_MILLIS = 6_000L

/** The icon's TV is about half its width: 1.3 times the screen's short side gives a TV of about 60 % of it, as on Apple. */
private const val MARK_SCALE = 1.3f
