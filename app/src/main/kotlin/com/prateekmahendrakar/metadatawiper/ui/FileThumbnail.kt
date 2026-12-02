package com.prateekmahendrakar.metadatawiper.ui

import androidx.annotation.DrawableRes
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import com.prateekmahendrakar.metadatawiper.R
import com.prateekmahendrakar.metadatawiper.metadata.MediaKind
import com.prateekmahendrakar.metadatawiper.wipe.SelectedFile

/*
 * Video frames are decoded on the device by Coil's VideoFrameDecoder, registered in MainActivity,
 * and PDF pages by PdfPageDecoder. Audio gets a plain tile: its cover art is metadata the user
 * may be about to remove, so it isn't shown. A PDF's tile stays behind its page until that
 * renders, and for good when it can't.
 */
@Composable
fun FileThumbnail(file: SelectedFile,
                  contentDescription: String?,
                  modifier: Modifier = Modifier) {
    if (file.isAudio) {
        IconTile(file, R.drawable.music_note_24px, contentDescription, modifier)
        return
    }
    if (file.format.kind == MediaKind.Document) {
        DocumentTile(file, contentDescription, modifier)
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
private fun DocumentTile(file: SelectedFile,
                         contentDescription: String?,
                         modifier: Modifier) {
    val context = LocalContext.current
    val request = remember(file.uri) {
        ImageRequest.Builder(context)
            .data(file.uri)
            .decoderFactory(PdfPageDecoder.Factory())
            .build()
    }
    Box(modifier = modifier) {
        IconTile(file, R.drawable.description_24px, contentDescription, Modifier.fillMaxSize())
        Image(painter = rememberAsyncImagePainter(request),
              contentDescription = null,
              contentScale = ContentScale.Crop,
              alignment = Alignment.TopCenter,
              modifier = Modifier.fillMaxSize())
    }
}

@Composable
private fun IconTile(file: SelectedFile,
                     @DrawableRes icon: Int,
                     contentDescription: String?,
                     modifier: Modifier) {
    Box(modifier = modifier
        .background(MaterialTheme.colorScheme.secondaryContainer)
        .semantics { contentDescription?.let { this.contentDescription = it } },
        contentAlignment = Alignment.Center) {
        Icon(painter = painterResource(id = icon),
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
