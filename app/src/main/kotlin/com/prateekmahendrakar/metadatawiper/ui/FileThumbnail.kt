package com.prateekmahendrakar.metadatawiper.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import coil.compose.rememberAsyncImagePainter
import com.prateekmahendrakar.metadatawiper.R
import com.prateekmahendrakar.metadatawiper.metadata.MediaKind
import com.prateekmahendrakar.metadatawiper.wipe.SelectedFile

/*
 * Video frames are decoded on the device by Coil's VideoFrameDecoder, registered in MainActivity.
 * Audio gets a plain tile: its cover art is metadata the user may be about to remove, so it isn't
 * shown.
 */
@Composable
fun FileThumbnail(file: SelectedFile,
                  contentDescription: String?,
                  modifier: Modifier = Modifier) {
    if (file.isAudio) {
        AudioTile(file, contentDescription, modifier)
        return
    }
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Image(painter = rememberAsyncImagePainter(file.uri),
              contentDescription = contentDescription,
              contentScale = ContentScale.Crop,
              modifier = Modifier.fillMaxSize())
        if (file.format.kind == MediaKind.Video) {
            Box(modifier = Modifier
                .size(24.dp)
                .background(Color.Black.copy(alpha = 0.55f), CircleShape),
                contentAlignment = Alignment.Center) {
                Icon(painter = painterResource(id = R.drawable.play_arrow_24px),
                     contentDescription = null,
                     tint = Color.White,
                     modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun AudioTile(file: SelectedFile,
                      contentDescription: String?,
                      modifier: Modifier) {
    Box(modifier = modifier
        .background(MaterialTheme.colorScheme.secondaryContainer)
        .semantics { contentDescription?.let { this.contentDescription = it } },
        contentAlignment = Alignment.Center) {
        Icon(painter = painterResource(id = R.drawable.music_note_24px),
             contentDescription = null,
             tint = MaterialTheme.colorScheme.onSecondaryContainer,
             modifier = Modifier.size(32.dp))
        Text(text = formatName(file.format),
             style = MaterialTheme.typography.labelSmall,
             color = MaterialTheme.colorScheme.onSecondaryContainer,
             modifier = Modifier
                 .align(Alignment.BottomCenter)
                 .padding(bottom = 6.dp))
    }
}
