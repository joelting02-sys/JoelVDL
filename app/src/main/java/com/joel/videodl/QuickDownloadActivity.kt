package com.joel.videodl

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity

class QuickDownloadActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIntent(intent)
        finish()
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return

        when (intent.action) {
            Intent.ACTION_VIEW -> {
                val data: Uri = intent.data ?: return
                val validScheme = data.scheme in setOf("joelvdl", "joelvd", "joelvideodl", "libreget")
                if (!validScheme) return

                val pageUrl = data.getQueryParameter("url")?.trim().orEmpty()
                val streamUrl = data.getQueryParameter("stream")?.trim()?.takeIf { it.isNotBlank() }
                val title = data.getQueryParameter("title")?.trim()?.takeIf { it.isNotBlank() }
                    ?: AppStrings.tr("Video Download", "视频下载")
                val referer = data.getQueryParameter("referer")?.trim()?.takeIf { it.isNotBlank() }
                val ua = data.getQueryParameter("ua")?.trim()?.takeIf { it.isNotBlank() }
                val cookie = data.getQueryParameter("cookie")?.takeIf { it.isNotBlank() }
                val mode = data.getQueryParameter("mode") ?: "bg"
                val direct = data.getQueryParameter("direct") == "1"

                val baseUrl = pageUrl.ifBlank { streamUrl ?: return }
                if (!cookie.isNullOrBlank()) {
                    CookieStore.saveRawCookie(this, referer ?: baseUrl, cookie)
                }

                if (mode == "pick") {
                    val pickIntent = Intent(this, MainActivity::class.java).apply {
                        putExtra(MainActivity.EXTRA_PICK_URL, baseUrl)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    }
                    startActivity(pickIntent)
                    return
                }

                val primaryUrl = if (direct && !streamUrl.isNullOrBlank()) streamUrl else baseUrl
                val fallback = if (primaryUrl == baseUrl && !streamUrl.isNullOrBlank() && streamUrl != baseUrl) {
                    streamUrl
                } else null
                val option = AppSettings.quickQualityOption()
                DownloadService.startDownload(
                    context = this,
                    url = primaryUrl,
                    title = title,
                    option = option,
                    referer = referer ?: baseUrl,
                    userAgent = ua,
                    fallbackUrl = fallback
                )
                Toast.makeText(
                    this,
                    AppStrings.tr("Background download started: ${title.take(24)}", "已开始后台下载：${title.take(24)}"),
                    Toast.LENGTH_SHORT
                ).show()
            }

            Intent.ACTION_SEND -> {
                if (intent.type != "text/plain") return
                val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
                val extracted = LinkExtractor.extractFirstUrl(sharedText)
                if (extracted.isNullOrBlank()) {
                    Toast.makeText(this, AppStrings.tr("No valid media link found", "未检测到有效视频链接"), Toast.LENGTH_SHORT).show()
                    return
                }
                val option = AppSettings.quickQualityOption()
                DownloadService.startDownload(
                    context = this,
                    url = extracted,
                    title = AppStrings.tr("Quick Download", "快速下载"),
                    option = option
                )
                Toast.makeText(this, AppStrings.tr("Background download started", "已开始后台下载"), Toast.LENGTH_SHORT).show()
            }
        }
    }
}
