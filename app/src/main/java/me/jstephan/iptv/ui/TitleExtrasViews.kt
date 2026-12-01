package me.jstephan.iptv.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import me.jstephan.iptv.AppViewModel
import me.jstephan.iptv.R
import me.jstephan.iptv.data.CastMember
import me.jstephan.iptv.data.Credits
import me.jstephan.iptv.data.TitleExtras
import me.jstephan.iptv.data.TitleExtrasLoader
import me.jstephan.iptv.data.TitleVideo
import me.jstephan.iptv.model.MediaItem

private val videoShape = RoundedCornerShape(12.dp)
private val photoShape = CircleShape

/** A film's or series' trailers and cast; asked again when the TMDB key changes. */
@Composable
fun rememberExtras(model: AppViewModel, item: MediaItem): TitleExtras? {
    val metadata by model.settings.metadata.collectAsState()
    val extras by produceState<TitleExtras?>(null, item.id, metadata.tmdbKey) {
        if (!model.isDemo) value = TitleExtrasLoader.load(item)
    }
    return extras
}

/** What a live channel shows now, by its title. */
@Composable
fun rememberProgrammeExtras(model: AppViewModel, title: String?): TitleExtras? {
    val metadata by model.settings.metadata.collectAsState()
    val extras by produceState<TitleExtras?>(null, title, metadata.tmdbKey) {
        if (!model.isDemo) value = title?.let { TitleExtrasLoader.load(it) }
    }
    return extras
}

/** "Directed by A and B · Music by C". */
@Composable
fun CreditsLine(credits: Credits?) {
    credits ?: return
    val parts = listOfNotNull(
        credits.makers.takeIf { it.isNotEmpty() }?.let {
            stringResource(if (credits.series) R.string.credits_created else R.string.credits_directed, names(it))
        },
        credits.music.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.credits_music, names(it)) },
    )
    Text(parts.joinToString(" · "), color = Palette.TextDim, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun names(list: List<String>) = list.joinToString(" ${stringResource(R.string.credits_and)} ")

@Composable
fun VideosRow(videos: List<TitleVideo>, horizontalPadding: Dp) {
    if (videos.isEmpty()) return
    val context = LocalContext.current
    ExtrasRow(stringResource(R.string.extras_videos), horizontalPadding) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = horizontalPadding, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(videos, key = { it.id }, contentType = { "video" }) { video ->
                VideoCard(video, onClick = { context.openVideo(video) })
            }
        }
    }
}

@Composable
private fun VideoCard(video: TitleVideo, onClick: () -> Unit) {
    Column(Modifier.width(220.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).focusLift(videoShape, onClick).background(Palette.Surface)) {
            Artwork(video.thumbnailUrl, video.name, Modifier.fillMaxSize())
            Icon(
                painterResource(R.drawable.ic_play),
                contentDescription = null,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(40.dp)
                    .background(Palette.Background.copy(alpha = 0.6f), CircleShape)
                    .padding(10.dp),
            )
        }
        Text(video.name, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            "${stringResource(videoType(video.type))} · ${video.site}",
            style = MaterialTheme.typography.labelSmall,
            color = Palette.TextDim,
        )
    }
}

private fun videoType(type: String) = when (type) {
    "Trailer" -> R.string.video_trailer
    "Teaser" -> R.string.video_teaser
    "Clip" -> R.string.video_clip
    "Featurette" -> R.string.video_featurette
    "Behind the Scenes" -> R.string.video_behind_the_scenes
    "Bloopers" -> R.string.video_bloopers
    else -> R.string.video_other
}

/** The browser, or the YouTube app where installed (and on TV, where there's often no browser). */
private fun Context.openVideo(video: TitleVideo) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, video.pageUrl.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (error: ActivityNotFoundException) {
        // Nothing can open it: the card stays.
    }
}

@Composable
fun CastRow(cast: List<CastMember>, horizontalPadding: Dp) {
    if (cast.isEmpty()) return
    ExtrasRow(stringResource(R.string.extras_cast), horizontalPadding) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = horizontalPadding, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(cast, key = { it.id }, contentType = { "person" }) { person -> CastCard(person) }
        }
    }
}

@Composable
private fun CastCard(person: CastMember) {
    Column(Modifier.width(96.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(80.dp).clip(photoShape).background(Palette.Surface)) {
            Artwork(person.photoUrl, person.name, Modifier.fillMaxSize())
        }
        Text(
            person.name,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
        person.role?.let {
            Text(
                it,
                style = MaterialTheme.typography.labelSmall,
                color = Palette.TextDim,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ExtrasRow(title: String, horizontalPadding: Dp, content: @Composable () -> Unit) {
    Column(Modifier.padding(vertical = 8.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = horizontalPadding, vertical = 6.dp),
        )
        content()
    }
}
