package com.joel.videodl

import android.content.Context
import android.webkit.CookieManager
import java.io.File
import java.net.URI

data class SiteCookieSession(
    val domain: String,
    val cookieCount: Int,
    val updatedAtMs: Long,
    val file: File
)

object CookieStore {

    fun extractDomain(urlOrDomain: String): String? {
        val raw = urlOrDomain.trim()
        if (raw.isBlank()) return null
        val host = if (raw.contains("://")) {
            runCatching { URI(raw).host }.getOrNull()
                ?.lowercase()
                ?.removePrefix("www.")
                ?: raw.substringAfter("://").substringBefore('/').substringBefore(':').lowercase().removePrefix("www.")
        } else {
            raw.lowercase().removePrefix("www.").substringBefore('/').substringBefore(':')
        }
        if (host.isBlank()) return null
        val parts = host.split('.').filter { it.isNotBlank() }
        val base = if (parts.size >= 2) "${parts[parts.size - 2]}.${parts[parts.size - 1]}" else host
        return when (base) {
            "twitter.com", "fxtwitter.com", "vxtwitter.com", "fixupx.com", "fixvx.com", "t.co" -> "x.com"
            "xhslink.com", "rednote.com" -> "xiaohongshu.com"
            "b23.tv" -> "bilibili.com"
            "youtu.be" -> "youtube.com"
            "iesdouyin.com", "amemv.com" -> "douyin.com"
            "redd.it" -> "reddit.com"
            "pin.it" -> "pinterest.com"
            "ddinstagram.com" -> "instagram.com"
            else -> base
        }
    }

    private fun cookiesDir(context: Context): File {
        return File(context.filesDir, "cookies").apply { mkdirs() }
    }

    fun cookieFileFor(context: Context, url: String): File? {
        val domain = extractDomain(url) ?: return null
        val file = File(cookiesDir(context), "$domain.txt")
        if (file.exists() && file.length() > 0L) return file
        if (domain == "x.com") {
            val alt = File(cookiesDir(context), "twitter.com.txt")
            if (alt.exists() && alt.length() > 0L) return alt
        }
        if (domain == "xiaohongshu.com") {
            val alt = File(cookiesDir(context), "rednote.com.txt")
            if (alt.exists() && alt.length() > 0L) return alt
        }
        return null
    }

    fun netscapeToCookieHeader(content: String?): String? {
        if (content.isNullOrBlank()) return null
        val map = LinkedHashMap<String, String>()
        for (rawLine in content.lines()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("# Netscape")) continue
            val normalized = trimmed.removePrefix("#HttpOnly_")
            if (normalized.startsWith("#")) continue
            val parts = normalized.split('\t')
            if (parts.size >= 7) {
                val name = parts[5].trim()
                val value = parts[6].trim()
                if (name.isNotEmpty()) map[name] = value
            }
        }
        if (map.isEmpty()) return null
        return map.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    fun cookieHeaderFor(context: Context?, urlOrDomain: String): String? {
        val ctx = context ?: return null
        val file = cookieFileFor(ctx, urlOrDomain) ?: return null
        val content = runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
        return netscapeToCookieHeader(content)
    }

    fun cookieValue(cookieHeader: String?, name: String): String? {
        if (cookieHeader.isNullOrBlank()) return null
        return cookieHeader.split(';').firstNotNullOfOrNull { part ->
            val idx = part.indexOf('=')
            if (idx <= 0) null
            else {
                val k = part.substring(0, idx).trim()
                if (k == name) part.substring(idx + 1).trim().takeIf { it.isNotEmpty() } else null
            }
        }
    }

    fun cookieValueIgnoreCase(cookieHeader: String?, name: String): String? {
        if (cookieHeader.isNullOrBlank()) return null
        return cookieHeader.split(';').firstNotNullOfOrNull { part ->
            val idx = part.indexOf('=')
            if (idx <= 0) null
            else {
                val k = part.substring(0, idx).trim()
                if (k.equals(name, ignoreCase = true)) {
                    part.substring(idx + 1).trim().takeIf { it.isNotEmpty() }
                } else null
            }
        }
    }

    fun hasDouyinLogin(cookieHeader: String?): Boolean {
        if (cookieHeader.isNullOrBlank()) return false
        return listOf("sessionid", "sessionid_ss", "uid_tt", "sid_tt", "sid_guard").any { key ->
            cookieValue(cookieHeader, key) != null
        }
    }

    fun listSessions(context: Context): List<SiteCookieSession> {
        val dir = cookiesDir(context)
        val files = dir.listFiles { f -> f.isFile && f.extension == "txt" } ?: return emptyList()
        return files.mapNotNull { file ->
            val domain = file.nameWithoutExtension
            val count = runCatching {
                file.readLines().count { line ->
                    val normalized = line.trim().removePrefix("#HttpOnly_")
                    normalized.isNotBlank() && !normalized.startsWith("#")
                }
            }.getOrDefault(0)
            if (count == 0) null else SiteCookieSession(
                domain = domain,
                cookieCount = count,
                updatedAtMs = file.lastModified(),
                file = file
            )
        }.sortedByDescending { it.updatedAtMs }
    }

    fun exportFromWebView(context: Context, url: String) {
        val domain = extractDomain(url) ?: return
        val cm = CookieManager.getInstance()
        val rawCookie = when (domain) {
            "x.com" -> {
                val merged = mergeWebViewCookies(cm, listOf("https://twitter.com", "https://x.com", url))
                if (merged.isEmpty()) return
                val existingAuth = cookieValue(cookieHeaderFor(context, "x.com"), "auth_token")
                if (existingAuth != null && !merged.containsKey("auth_token")) return
                merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
            }
            "xiaohongshu.com" -> {
                val merged = mergeWebViewCookies(cm, listOf("https://www.rednote.com", "https://www.xiaohongshu.com", url))
                if (merged.isEmpty()) return
                val existingSession = cookieValue(cookieHeaderFor(context, "xiaohongshu.com"), "web_session")
                if (existingSession != null && !merged.containsKey("web_session")) return
                merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
            }
            "douyin.com" -> {
                val merged = mergeWebViewCookies(
                    cm,
                    listOf("https://www.iesdouyin.com", "https://www.douyin.com", url)
                )
                if (merged.isEmpty()) return
                val newHeader = merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
                val existingHeader = cookieHeaderFor(context, "douyin.com")
                if (hasDouyinLogin(existingHeader) && !hasDouyinLogin(newHeader)) return
                newHeader
            }
            else -> cm.getCookie(url)
        }
        saveRawCookie(context, url, rawCookie)
    }

    private fun mergeWebViewCookies(cm: CookieManager, urls: List<String>): LinkedHashMap<String, String> {
        val merged = LinkedHashMap<String, String>()
        urls.forEach { target ->
            cm.getCookie(target)?.split(';')?.forEach { pair ->
                val idx = pair.indexOf('=')
                if (idx > 0) {
                    val k = pair.substring(0, idx).trim()
                    val v = pair.substring(idx + 1).trim()
                    if (k.isNotEmpty() && v.isNotEmpty()) merged[k] = v
                }
            }
        }
        return merged
    }

    fun saveRawCookie(context: Context, urlOrDomain: String, rawCookie: String?): Int {
        val domain = extractDomain(urlOrDomain) ?: return 0
        if (rawCookie.isNullOrBlank()) return 0

        val trimmedInput = rawCookie.trim()
        if (trimmedInput.startsWith("# Netscape") || trimmedInput.lines().any { it.contains("\t") }) {
            return importNetscapeText(context, domain, trimmedInput)
        }

        val expiry = (System.currentTimeMillis() / 1000L) + 365L * 24L * 3600L
        val lines = mutableListOf("# Netscape HTTP Cookie File")
        var count = 0
        val targetDomains = when (domain) {
            "x.com" -> listOf("x.com", "twitter.com")
            "xiaohongshu.com" -> listOf("xiaohongshu.com", "rednote.com")
            "douyin.com" -> listOf("douyin.com", "iesdouyin.com")
            else -> listOf(domain)
        }
        trimmedInput.split(";").forEach { pair ->
            val trimmed = pair.trim()
            val eq = trimmed.indexOf('=')
            if (eq > 0) {
                val name = trimmed.substring(0, eq).trim()
                val value = trimmed.substring(eq + 1).trim()
                if (name.isNotBlank()) {
                    for (d in targetDomains) {
                        lines += ".$d\tTRUE\t/\tTRUE\t$expiry\t$name\t$value"
                    }
                    count++
                }
            }
        }
        if (count == 0) return 0

        val file = File(cookiesDir(context), "$domain.txt")
        file.writeText(lines.joinToString("\n", postfix = "\n"), Charsets.UTF_8)
        return count
    }

    fun importNetscapeText(context: Context, domainHint: String?, netscapeText: String): Int {
        val validLines = netscapeText.lines()
            .map { it.trim() }
            .filter { line ->
                if (line.isEmpty() || line.startsWith("# Netscape")) return@filter false
                val normalized = line.removePrefix("#HttpOnly_")
                !normalized.startsWith("#") && normalized.split('\t').size >= 7
            }
        if (validLines.isEmpty()) return 0

        val firstHost = validLines.first().removePrefix("#HttpOnly_").split('\t')[0].trimStart('.')
        val domain = domainHint?.let(::extractDomain) ?: extractDomain(firstHost) ?: return 0

        val out = mutableListOf("# Netscape HTTP Cookie File")
        out.addAll(validLines)
        if (domain == "x.com" || domain == "xiaohongshu.com" || domain == "douyin.com") {
            val (primary, mirror) = when (domain) {
                "x.com" -> "x.com" to "twitter.com"
                "xiaohongshu.com" -> "xiaohongshu.com" to "rednote.com"
                else -> "douyin.com" to "iesdouyin.com"
            }
            for (line in validLines) {
                val cols = line.split('\t').toMutableList()
                val prefix = if (cols[0].startsWith("#HttpOnly_")) "#HttpOnly_" else ""
                val hostPart = cols[0].removePrefix("#HttpOnly_")
                if (hostPart.contains(primary)) {
                    cols[0] = prefix + hostPart.replace(primary, mirror)
                    out += cols.joinToString("\t")
                } else if (hostPart.contains(mirror)) {
                    cols[0] = prefix + hostPart.replace(mirror, primary)
                    out += cols.joinToString("\t")
                }
            }
        }
        val file = File(cookiesDir(context), "$domain.txt")
        file.writeText(out.joinToString("\n", postfix = "\n"), Charsets.UTF_8)
        return validLines.size
    }

    fun readSiteText(context: Context, domain: String): String {
        val file = File(cookiesDir(context), "$domain.txt")
        return if (file.exists()) file.readText(Charsets.UTF_8) else ""
    }

    fun removeSite(context: Context, domain: String) {
        File(cookiesDir(context), "$domain.txt").delete()
    }

    fun clearAll(context: Context) {
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        File(context.filesDir, "cookies").deleteRecursively()
    }
}
