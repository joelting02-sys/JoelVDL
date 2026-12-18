package com.joel.videodl.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.joel.videodl.PlatformKind
import com.joel.videodl.R
import com.joel.videodl.ui.theme.PaneloTheme

@Composable
fun SiteBrandMark(
    platform: PlatformKind,
    size: Dp = 15.dp,
    modifier: Modifier = Modifier,
    tintOverride: Color? = null
) {
    val c = PaneloTheme.colors
    val res = when (platform) {
        PlatformKind.X -> R.drawable.site_x
        PlatformKind.DOUYIN -> R.drawable.site_douyin
        PlatformKind.YOUTUBE -> R.drawable.site_youtube
        PlatformKind.BILIBILI -> R.drawable.site_bilibili
        PlatformKind.INSTAGRAM -> R.drawable.site_instagram
        PlatformKind.TIKTOK -> R.drawable.site_tiktok
        PlatformKind.XIAOHONGSHU -> R.drawable.site_xiaohongshu
        PlatformKind.REDDIT -> R.drawable.site_reddit
        PlatformKind.TWITCH -> R.drawable.site_twitch
        else -> null
    }
    if (res != null) {
        val isMonochromeVector = platform == PlatformKind.X || platform == PlatformKind.TIKTOK
        val monoTint = when {
            isMonochromeVector && tintOverride != null -> ColorFilter.tint(tintOverride)
            isMonochromeVector -> ColorFilter.tint(c.foreground)
            else -> null
        }
        Image(
            painter = painterResource(res),
            contentDescription = platform.label,
            colorFilter = monoTint,
            modifier = modifier.size(size)
        )
    } else {
        Icon(
            imageVector = if (platform == PlatformKind.MAGNET || platform == PlatformKind.HLS_DASH) {
                Icons.Outlined.Link
            } else {
                Icons.Outlined.Language
            },
            contentDescription = platform.label,
            tint = tintOverride ?: c.mutedForeground,
            modifier = modifier.size(size)
        )
    }
}
