package com.xurify.music.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.xurify.music.R
import com.xurify.music.ui.theme.XurifyColors

@Composable
internal fun Waveform(modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(R.drawable.ic_waveform),
        contentDescription = null,
        modifier = modifier,
    )
}

@Composable
internal fun FallbackArtwork(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.background(XurifyColors.Artwork, RoundedCornerShape(14.dp)),
        contentAlignment = Alignment.Center,
    ) {
        // The vector has internal padding; this yields ~54% visible mark width.
        Waveform(Modifier.fillMaxSize(0.68f))
    }
}

@Composable
internal fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        modifier = modifier.semantics { heading() },
    )
}

@Composable
internal fun ArtworkThumbnail(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier = modifier.background(XurifyColors.Thumbnail, RoundedCornerShape(7.dp)),
        contentAlignment = Alignment.Center,
        content = content,
    )
}
