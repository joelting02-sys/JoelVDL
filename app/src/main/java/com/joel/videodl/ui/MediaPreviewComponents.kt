package com.joel.videodl.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.joel.videodl.AssetKind
import com.joel.videodl.FormatOptions
import com.joel.videodl.MediaAsset
import com.joel.videodl.tr
import com.joel.videodl.ui.theme.PaneloTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class LoadedThumb(
    val bitmap: ImageBitmap?,
    val durationSec: Long
)

object MediaThumbnailLoader {
    private val cache = LruCache<String, LoadedThumb>(64)

    fun peek(key: String): LoadedThumb? = cache.get(key)

    suspend fun load(context: Context, asset: MediaAsset): LoadedThumb {
        val key = "${asset.id}|${asset.uriString}"
        cache.get(key)?.let { return it }
        val result = withContext(Dispatchers.IO) {
            val uri = asset.uri ?: return@withContext LoadedThumb(null, 0L)
            when (asset.kind) {
                AssetKind.VIDEO -> extractVideoThumb(context, uri)
                AssetKind.IMAGE -> LoadedThumb(decodeScaledImage(context, uri, 360), 0L)
                AssetKind.AUDIO -> extractAudioThumb(context, uri)
                AssetKind.DOC -> LoadedThumb(null, 0L)
            }
        }
        cache.put(key, result)
        return result
    }

    private fun extractVideoThumb(context: Context, uri: Uri): LoadedThumb {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val frame = retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(0L)
            val scaled = frame?.let { scaleDown(it, 360) }
            LoadedThumb(scaled?.asImageBitmap(), durMs / 1000L)
        } catch (_: Exception) {
            LoadedThumb(null, 0L)
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun extractAudioThumb(context: Context, uri: Uri): LoadedThumb {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val embedded = retriever.embeddedPicture
            val bmp = if (embedded != null && embedded.isNotEmpty()) {
                BitmapFactory.decodeByteArray(embedded, 0, embedded.size)?.let { scaleDown(it, 320) }
            } else null
            LoadedThumb(bmp?.asImageBitmap(), durMs / 1000L)
        } catch (_: Exception) {
            LoadedThumb(null, 0L)
        } finally {
            runCatching { retriever.release() }
        }
    }

    fun decodeScaledImage(context: Context, uri: Uri, maxDim: Int): ImageBitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= maxDim && bounds.outHeight / (sample * 2) >= maxDim) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val decoded = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            } ?: return null
            scaleDown(decoded, maxDim).asImageBitmap()
        } catch (_: Exception) {
            null
        }
    }

    private fun scaleDown(src: Bitmap, maxDim: Int): Bitmap {
        val w = src.width
        val h = src.height
        val longest = maxOf(w, h)
        if (longest <= maxDim) return src
        val ratio = maxDim.toFloat() / longest.toFloat()
        val nw = (w * ratio).toInt().coerceAtLeast(1)
        val nh = (h * ratio).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(src, nw, nh, true)
        if (scaled !== src) src.recycle()
        return scaled
    }

    fun formatDuration(sec: Long): String {
        if (sec <= 0L) return ""
        val h = sec / 3600
        val m = (sec % 3600) / 60
        val s = sec % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, s) else String.format("%02d:%02d", m, s)
    }
}

@Composable
fun MediaThumbWindow(
    asset: MediaAsset,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ctx = LocalContext.current
    val c = PaneloTheme.colors
    val cacheKey = "${asset.id}|${asset.uriString}"
    var loaded by remember(cacheKey) { mutableStateOf(MediaThumbnailLoader.peek(cacheKey)) }

    LaunchedEffect(cacheKey) {
        if (loaded == null) {
            loaded = MediaThumbnailLoader.load(ctx, asset)
        }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(width = 92.dp, height = 64.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(c.muted)
            .border(1.dp, c.border, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
    ) {
        val bmp = loaded?.bitmap
        when {
            bmp != null -> {
                Image(
                    bitmap = bmp,
                    contentDescription = asset.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            asset.thumbnailUrl.isNotBlank() -> {
                AsyncImage(
                    model = asset.thumbnailUrl,
                    contentDescription = asset.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            asset.kind == AssetKind.IMAGE && asset.uri != null -> {
                AsyncImage(
                    model = asset.uri,
                    contentDescription = asset.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            else -> {
                val icon = when (asset.kind) {
                    AssetKind.VIDEO -> Icons.Outlined.PlayArrow
                    AssetKind.AUDIO -> Icons.Outlined.AudioFile
                    AssetKind.IMAGE -> Icons.Outlined.Image
                    AssetKind.DOC -> Icons.Outlined.Description
                }
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = c.mutedForeground,
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        val durText = MediaThumbnailLoader.formatDuration(loaded?.durationSec ?: 0L)
        val badgeText = when (asset.kind) {
            AssetKind.VIDEO -> if (durText.isNotEmpty()) "▶ $durText" else "▶"
            AssetKind.AUDIO -> if (durText.isNotEmpty()) "♪ $durText" else "♪"
            AssetKind.IMAGE -> if (asset.itemCount > 1) "${asset.itemCount}P" else "IMG"
            AssetKind.DOC -> "DOC"
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(4.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Color.Black.copy(alpha = 0.68f))
                .padding(horizontal = 4.dp, vertical = 1.dp)
        ) {
            Text(
                text = badgeText,
                fontFamily = PaneloTheme.fonts.monoMedium,
                fontSize = 9.5.sp,
                color = Color.White,
                maxLines = 1
            )
        }
    }
}

@Composable
fun MediaQuickPreviewDialog(
    asset: MediaAsset,
    onDismiss: () -> Unit,
    onOpenExternal: () -> Unit,
    onShare: () -> Unit,
    onTrim: (() -> Unit)? = null,
    onConvert: (() -> Unit)? = null
) {
    val ctx = LocalContext.current
    val c = PaneloTheme.colors
    val galleryUris = remember(asset.id, asset.uriString, asset.extraUris) { asset.allUris }
    var highResImg by remember(asset.id) { mutableStateOf<ImageBitmap?>(null) }
    var videoViewRef by remember { mutableStateOf<VideoView?>(null) }

    if (asset.kind == AssetKind.IMAGE && galleryUris.size == 1) {
        LaunchedEffect(asset.id) {
            highResImg = withContext(Dispatchers.IO) {
                MediaThumbnailLoader.decodeScaledImage(ctx, galleryUris.first(), 1280)
            }
        }
    }

    DisposableEffect(asset.id) {
        onDispose {
            runCatching { videoViewRef?.stopPlayback() }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = c.card,
            border = androidx.compose.foundation.BorderStroke(1.dp, c.border),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = asset.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = c.foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = buildString {
                                append(asset.platform)
                                if (asset.itemCount > 1) append(" · ${asset.itemCount}P")
                                if (asset.sizeBytes > 0) append(" · ${FormatOptions.formatBytes(asset.sizeBytes)}")
                            },
                            fontFamily = PaneloTheme.fonts.monoRegular,
                            fontSize = 11.sp,
                            color = c.mutedForeground
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Outlined.Close, contentDescription = tr("Close", "关闭"), tint = c.mutedForeground, modifier = Modifier.size(18.dp))
                    }
                }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 200.dp, max = 360.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF0D0F13))
                        .border(1.dp, c.hairline, RoundedCornerShape(10.dp))
                ) {
                    val uri = asset.uri
                    when {
                        uri != null && (asset.kind == AssetKind.VIDEO || asset.kind == AssetKind.AUDIO) -> {
                            AndroidView(
                                factory = { context ->
                                    VideoView(context).apply {
                                        val mc = MediaController(context)
                                        mc.setAnchorView(this)
                                        setMediaController(mc)
                                        setVideoURI(uri)
                                        setOnPreparedListener { mp ->
                                            mp.isLooping = false
                                            start()
                                        }
                                        setOnErrorListener { _, _, _ -> true }
                                        videoViewRef = this
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(if (asset.kind == AssetKind.AUDIO) 140.dp else 260.dp)
                            )
                            if (asset.kind == AssetKind.AUDIO) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(Icons.Outlined.AudioFile, contentDescription = null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(36.dp))
                                    Text(
                                        text = tr("Tap player bar to control audio", "轻点下方进度条控制音频播放"),
                                        fontSize = 11.5.sp,
                                        color = Color.White.copy(alpha = 0.7f)
                                    )
                                }
                            }
                        }
                        asset.kind == AssetKind.IMAGE && galleryUris.size > 1 -> {
                            val pagerState = rememberPagerState(pageCount = { galleryUris.size })
                            Box(modifier = Modifier.fillMaxWidth().height(320.dp)) {
                                HorizontalPager(
                                    state = pagerState,
                                    modifier = Modifier.fillMaxSize()
                                ) { page ->
                                    val pageUri = galleryUris[page]
                                    AsyncImage(
                                        model = pageUri,
                                        contentDescription = "${asset.title} #${page + 1}",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(8.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color.Black.copy(alpha = 0.68f))
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = "${pagerState.currentPage + 1} / ${galleryUris.size}",
                                        fontFamily = PaneloTheme.fonts.monoMedium,
                                        fontSize = 11.sp,
                                        color = Color.White
                                    )
                                }
                            }
                        }
                        asset.kind == AssetKind.IMAGE && highResImg != null -> {
                            Image(
                                bitmap = highResImg!!,
                                contentDescription = asset.title,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 200.dp, max = 340.dp)
                            )
                        }
                        asset.kind == AssetKind.IMAGE && uri != null -> {
                            AsyncImage(
                                model = uri,
                                contentDescription = asset.title,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 200.dp, max = 340.dp)
                            )
                        }
                        else -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(24.dp)
                            ) {
                                Icon(Icons.Outlined.Description, contentDescription = null, tint = Color.White.copy(alpha = 0.75f), modifier = Modifier.size(32.dp))
                                Text(
                                    text = asset.displayName,
                                    color = Color.White.copy(alpha = 0.85f),
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                if ((asset.kind == AssetKind.VIDEO || asset.kind == AssetKind.AUDIO) && (onTrim != null || onConvert != null)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (onTrim != null) {
                            OutlinedButton(
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                onClick = {
                                    onDismiss()
                                    onTrim()
                                },
                                modifier = Modifier.weight(1f).height(36.dp)
                            ) {
                                Icon(Icons.Outlined.ContentCut, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(tr("Trim Clip", "剪切片段"), fontSize = 12.5.sp)
                            }
                        }
                        if (onConvert != null) {
                            OutlinedButton(
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                onClick = {
                                    onDismiss()
                                    onConvert()
                                },
                                modifier = Modifier.weight(1f).height(36.dp)
                            ) {
                                Icon(Icons.Outlined.SwapHoriz, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(tr("Convert / MP3", "转码 / 转 MP3"), fontSize = 12.5.sp)
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        onClick = onShare,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(tr("Share", "分享"))
                    }
                    Button(
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        onClick = {
                            onDismiss()
                            onOpenExternal()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(tr("Open Externally", "外部打开"))
                    }
                }
            }
        }
    }
}
