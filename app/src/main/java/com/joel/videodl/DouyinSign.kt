package com.joel.videodl

import java.net.URI
import java.security.MessageDigest
import kotlin.random.Random

/**
 * Pure-Kotlin Douyin web API signer mirroring JoelGet's `douyin_sign.rs`
 * (bdms.js v1.0.1.19-fix.01 `a_bogus` + `@byted/secsdk-strategy v1.0.40` `x-secsdk-web-signature`).
 * Portions adapted from Evil0ctal/Douyin_TikTok_Download_API (Apache-2.0) via JoeanAmier/TikTokDownloader.
 */
object DouyinSign {
    const val WEB_CHROME_UA =
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/146.0.0.0 Safari/537.36"
    const val DEFAULT_BROWSER_INFO = "1536|742|1536|864|1536|864|1536|864|MacIntel"
    const val DEFAULT_PAGE_ID = 6241
    const val DEFAULT_AID = 6383

    const val WEBSIGN_SIGNATURE_PARAM = "x-secsdk-web-signature"
    const val WEBSIGN_UIFID_PARAM = "uifid"
    const val WEBSIGN_TIMESTAMP_PARAM = "timestamp"

    private const val ALPHABET_S3 =
        "ckdp1h4ZKsUB80/Mfvw36XIgR25+WQAlEi7NLboqYTOPuzmFjJnryx9HVGDaStCe"
    private const val ALPHABET_S4 =
        "Dkdpgh2ZmsQB80/MfvV36XI1R45-WUAlEixNLwoqYTOPuzKFjJnry79HbGcaStCe"

    private const val SALT = "dhzx"
    private val HEADER_MAGIC = intArrayOf(3, 82)
    private val SDK_VERSION = intArrayOf(1, 0, 1, 0)
    private const val PAYLOAD_KEY = 0xD3
    private const val FORTNIGHT_EPOCH_MS = 1_721_836_800_000L
    private const val FORTNIGHT_MS = 1_000L * 60L * 60L * 24L * 14L

    private val NOISE_MASKS = intArrayOf(0x91, 0x42, 0x2C)
    private val DATA_MASKS = intArrayOf(0x6E, 0xBD, 0xD3)

    private const val ENV_FLAGS = 1
    private const val DETECT_FLAGS = 14
    private const val NR_FLAGS = 0x21
    private val NR_TAG = intArrayOf(0, 0, 0, 0)
    private const val TRIPWIRE_LOCKED = 3
    private const val CALL_BUCKET = 6
    private const val TRIPWIRE_SET = 0xB2
    private const val TRIPWIRE_FREE = 0x4D

    private const val WEBSIGN_SALT = "A96D855A08C0A9707F8BEF0D9A527E4E"

    val DOUYIN_SIGNED_PATHS: Set<String> = setOf(
        "/aweme/v1/web/aweme/detail/",
        "/aweme/v1/web/aweme/post/",
        "/aweme/v1/web/aweme/favorite/",
        "/aweme/v1/web/aweme/listcollection/",
        "/aweme/v1/web/mix/aweme/",
        "/aweme/v1/web/tab/feed/",
        "/aweme/v1/web/mix/list/",
        "/aweme/v1/web/music/aweme/",
        "/aweme/v1/web/music/list/",
        "/aweme/v1/web/mix/detail/",
        "/aweme/v1/web/mix/listcollection/",
        "/aweme/v1/web/music/detail/",
        "/aweme/v1/web/collects/list/",
        "/aweme/v1/web/collects/video/list/"
    )

    private val FIELD_ORDER = arrayOf(
        "L34", "L44", "L56", "L61", "L73", "L29", "L70", "L45", "L35", "L49",
        "L38", "L66", "L51", "L68", "L28", "L48", "L64", "L47", "L30", "L71",
        "L26", "L55", "L31", "L69", "L59", "L40", "L62", "L63", "L27", "L72",
        "L41", "L74", "L57", "L52", "L42", "L39", "L33", "L67", "L53", "L43",
        "L65", "L46", "L36", "L24", "L60", "L32", "L79", "L80", "L84", "L85"
    )

    private val SM3_IV = intArrayOf(
        0x7380166F,
        0x4914B2B9,
        0x172442D7,
        0xDA8A0600.toInt(),
        0xA96F30BC.toInt(),
        0x163138AA,
        0xE38DEE4D.toInt(),
        0xB0FB0E4E.toInt()
    )

    private fun rotl(x: Int, bits: Int): Int {
        val n = bits and 31
        return if (n == 0) x else (x shl n) or (x ushr (32 - n))
    }

    private fun sm3P0(x: Int): Int = x xor rotl(x, 9) xor rotl(x, 17)
    private fun sm3P1(x: Int): Int = x xor rotl(x, 15) xor rotl(x, 23)

    private fun sm3Compress(v: IntArray, block: ByteArray, offset: Int) {
        val w = IntArray(68)
        for (i in 0 until 16) {
            val base = offset + i * 4
            w[i] = ((block[base].toInt() and 0xFF) shl 24) or
                ((block[base + 1].toInt() and 0xFF) shl 16) or
                ((block[base + 2].toInt() and 0xFF) shl 8) or
                (block[base + 3].toInt() and 0xFF)
        }
        for (i in 16 until 68) {
            val a = w[i - 16] xor w[i - 9] xor rotl(w[i - 3], 15)
            w[i] = sm3P1(a) xor rotl(w[i - 13], 7) xor w[i - 6]
        }
        val w1 = IntArray(64)
        for (j in 0 until 64) {
            w1[j] = w[j] xor w[j + 4]
        }

        var a = v[0]
        var b = v[1]
        var c = v[2]
        var d = v[3]
        var e = v[4]
        var f = v[5]
        var g = v[6]
        var h = v[7]

        for (j in 0 until 64) {
            val tj = if (j < 16) 0x79CC4519 else 0x7A879D8A
            val ss1 = rotl(rotl(a, 12) + e + rotl(tj, j), 7)
            val ss2 = ss1 xor rotl(a, 12)
            val ff = if (j < 16) a xor b xor c else (a and b) or (a and c) or (b and c)
            val gg = if (j < 16) e xor f xor g else (e and f) or (e.inv() and g)
            val tt1 = ff + d + ss2 + w1[j]
            val tt2 = gg + h + ss1 + w[j]
            d = c
            c = rotl(b, 9)
            b = a
            a = tt1
            h = g
            g = rotl(f, 19)
            f = e
            e = sm3P0(tt2)
        }

        v[0] = v[0] xor a
        v[1] = v[1] xor b
        v[2] = v[2] xor c
        v[3] = v[3] xor d
        v[4] = v[4] xor e
        v[5] = v[5] xor f
        v[6] = v[6] xor g
        v[7] = v[7] xor h
    }

    fun sm3Hash(data: ByteArray): ByteArray {
        val v = SM3_IV.copyOf()
        val bitLen = data.size.toLong() * 8L
        val padZeros = (56 - ((data.size + 1) % 64) + 64) % 64
        val padded = ByteArray(data.size + 1 + padZeros + 8)
        System.arraycopy(data, 0, padded, 0, data.size)
        padded[data.size] = 0x80.toByte()
        var pos = padded.size - 8
        for (shift in 56 downTo 0 step 8) {
            padded[pos++] = ((bitLen ushr shift) and 0xFFL).toByte()
        }
        var off = 0
        while (off < padded.size) {
            sm3Compress(v, padded, off)
            off += 64
        }
        val out = ByteArray(32)
        for (i in 0 until 8) {
            val w = v[i]
            out[i * 4] = ((w ushr 24) and 0xFF).toByte()
            out[i * 4 + 1] = ((w ushr 16) and 0xFF).toByte()
            out[i * 4 + 2] = ((w ushr 8) and 0xFF).toByte()
            out[i * 4 + 3] = (w and 0xFF).toByte()
        }
        return out
    }

    fun sm3Hex(data: ByteArray): String = bytesToHexLower(sm3Hash(data))

    private fun bytesToHexLower(bytes: ByteArray): String {
        val hex = "0123456789abcdef"
        val out = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            out[i * 2] = hex[v ushr 4]
            out[i * 2 + 1] = hex[v and 0x0F]
        }
        return String(out)
    }

    private fun familyBand(userAgent: String): Int {
        val ua = userAgent.lowercase()
        return when {
            ua.contains("edg") -> 125
            ua.contains("huawei") -> 170
            ua.contains("firefox") -> 40
            ua.contains("chrome") -> 0
            ua.contains("safari") -> 81
            else -> 210
        }
    }

    private fun headerNoise(userAgent: String, rng: () -> Double): Int {
        val base = familyBand(userAgent)
        val delta = (rng() * 40.0).toInt()
        return (base + delta) and 0xFF
    }

    private fun probeNoise(rng: () -> Double): Int {
        val value = (rng() * 240.0).toInt()
        return if (value > 109) (value + (value % 2) + 1) and 0xFF else value and 0xFF
    }

    private fun tripwireNoise(rng: () -> Double): Int {
        val n = (rng() * 255.0).toInt() and 0xFF
        return (n and TRIPWIRE_FREE) or TRIPWIRE_SET
    }

    private fun maskPair(
        p0: Int,
        p1: Int,
        rng: () -> Double,
        lowOverride: Int? = null,
        highOverride: Int? = null
    ): IntArray {
        val noise = (rng() * 65535.0).toInt()
        val low = (lowOverride ?: (noise and 0xFF)) and 0xFF
        val high = (highOverride ?: ((noise ushr 8) and 0xFF)) and 0xFF
        return intArrayOf(
            (low and 0xAA) or (p0 and 0x55),
            (low and 0x55) or (p0 and 0xAA),
            (high and 0xAA) or (p1 and 0x55),
            (high and 0x55) or (p1 and 0xAA)
        )
    }

    private fun expandNoise(body: ByteArray, rng: () -> Double): ByteArray {
        val out = ArrayList<Byte>(((body.size + 2) / 3) * 4)
        var off = 0
        while (off < body.size) {
            val rem = body.size - off
            if (rem < 3) {
                out.add(body[off])
                if (rem > 1 && (body[off + 1].toInt() and 0xFF) != 0) {
                    out.add(body[off + 1])
                }
                break
            }
            val b0 = body[off].toInt() and 0xFF
            val b1 = body[off + 1].toInt() and 0xFF
            val b2 = body[off + 2].toInt() and 0xFF
            val noise = (rng() * 1000.0).toInt() and 0xFF
            out.add(((noise and NOISE_MASKS[0]) or (b0 and DATA_MASKS[0])).toByte())
            out.add(((noise and NOISE_MASKS[1]) or (b1 and DATA_MASKS[1])).toByte())
            out.add(((noise and NOISE_MASKS[2]) or (b2 and DATA_MASKS[2])).toByte())
            out.add(((b0 and NOISE_MASKS[0]) or (b1 and NOISE_MASKS[1]) or (b2 and NOISE_MASKS[2])).toByte())
            off += 3
        }
        return out.toByteArray()
    }

    /** Encodes using JS `charCodeAt` UTF-16 code units (1 byte if `< 0x100`, 2 BE bytes otherwise). */
    private fun jsBytes(text: String): ByteArray {
        val out = ArrayList<Byte>(text.length)
        for (ch in text) {
            val unit = ch.code
            if ((unit and 0xFF00) != 0) {
                out.add((unit ushr 8).toByte())
            }
            out.add((unit and 0xFF).toByte())
        }
        return out.toByteArray()
    }

    private fun canary(digest: ByteArray, offset: Int, sentinel: Int, fallback: Int): Int {
        for (i in offset until digest.size) {
            val b = digest[i].toInt() and 0xFF
            if (b != sentinel) return b
        }
        return fallback
    }

    private fun digestOf(text: String): ByteArray {
        val first = sm3Hash((text + SALT).toByteArray(Charsets.UTF_8))
        return sm3Hash(first)
    }

    /** Non-standard RC4 for bdms.js v1.0.1.19-fix.01: descending S-box init + multiplicative KSA. */
    private fun rc4Bdms(key: ByteArray, data: ByteArray): ByteArray {
        val sbox = IntArray(256)
        for (i in 0 until 256) {
            sbox[255 - i] = i
        }
        var j = 0
        for (i in 0 until 256) {
            j = (j * sbox[i] + j + (key[i % key.size].toInt() and 0xFF)) % 256
            val tmp = sbox[i]
            sbox[i] = sbox[j]
            sbox[j] = tmp
        }
        val out = ByteArray(data.size)
        var i = 0
        j = 0
        for (idx in data.indices) {
            i = (i + 1) % 256
            j = (j + sbox[i]) % 256
            val tmp = sbox[i]
            sbox[i] = sbox[j]
            sbox[j] = tmp
            val k = sbox[(sbox[i] + sbox[j]) % 256]
            out[idx] = ((data[idx].toInt() and 0xFF) xor k).toByte()
        }
        return out
    }

    private fun encodeBase64Custom(data: ByteArray, alphabet: String): String {
        val out = StringBuilder(((data.size + 2) / 3) * 4)
        var off = 0
        while (off < data.size) {
            val chunkLen = minOf(3, data.size - off)
            val b0 = data[off].toInt() and 0xFF
            val b1 = if (chunkLen > 1) data[off + 1].toInt() and 0xFF else 0
            val b2 = if (chunkLen > 2) data[off + 2].toInt() and 0xFF else 0
            val value = (b0 shl 16) or (b1 shl 8) or b2
            val digits = intArrayOf(
                (value ushr 18) and 0x3F,
                (value ushr 12) and 0x3F,
                (value ushr 6) and 0x3F,
                value and 0x3F
            )
            for (k in 0 until (chunkLen + 1)) {
                out.append(alphabet[digits[k]])
            }
            off += 3
        }
        val pad = (4 - (out.length % 4)) % 4
        repeat(pad) { out.append('=') }
        return out.toString()
    }

    private fun userAgentDigest(userAgent: String): ByteArray {
        val key = byteArrayOf(
            (ENV_FLAGS / 256).toByte(),
            (ENV_FLAGS % 256).toByte(),
            (DETECT_FLAGS % 256).toByte()
        )
        val uaBytes = jsBytes(userAgent.trim())
        val sealed = rc4Bdms(key, uaBytes)
        val encoded = encodeBase64Custom(sealed, ALPHABET_S3)
        return sm3Hash(encoded.toByteArray(Charsets.UTF_8))
    }

    private fun fieldValue(
        name: String,
        nowMs: Long,
        infoLen: Int,
        tailLen: Int,
        qDigest: ByteArray,
        bDigest: ByteArray,
        uaDigest: ByteArray
    ): Int {
        val ink = (nowMs - 1L).coerceAtLeast(0L)
        val fortnights = (((nowMs - FORTNIGHT_EPOCH_MS).coerceAtLeast(0L)) / FORTNIGHT_MS).toInt()
        return when (name) {
            "L24" -> 41
            "L26" -> fortnights
            "L27" -> CALL_BUCKET
            "L28" -> 3
            "L29" -> nowMs.toInt()
            "L30" -> (nowMs ushr 8).toInt()
            "L31" -> (nowMs ushr 16).toInt()
            "L32" -> (nowMs ushr 24).toInt()
            "L33" -> (nowMs ushr 32).toInt()
            "L34" -> (nowMs ushr 40).toInt()
            "L35" -> ENV_FLAGS
            "L36" -> ENV_FLAGS / 256
            "L38" -> NR_FLAGS
            "L39" -> NR_FLAGS ushr 8
            "L40" -> NR_TAG[0]
            "L41" -> NR_TAG[1]
            "L42" -> NR_TAG[2]
            "L43" -> NR_TAG[3]
            "L44" -> DETECT_FLAGS
            "L45" -> DETECT_FLAGS ushr 8
            "L46" -> DETECT_FLAGS ushr 16
            "L47" -> DETECT_FLAGS ushr 24
            "L48" -> qDigest[9].toInt() and 0xFF
            "L49" -> qDigest[18].toInt() and 0xFF
            "L51" -> canary(qDigest, 3, 11, 12)
            "L52" -> bDigest[10].toInt() and 0xFF
            "L53" -> bDigest[19].toInt() and 0xFF
            "L55" -> canary(bDigest, 4, 8, 9)
            "L56" -> uaDigest[11].toInt() and 0xFF
            "L57" -> uaDigest[21].toInt() and 0xFF
            "L59" -> canary(uaDigest, 5, 12, 13)
            "L60" -> ink.toInt()
            "L61" -> (ink ushr 8).toInt()
            "L62" -> (ink ushr 16).toInt()
            "L63" -> (ink ushr 24).toInt()
            "L64" -> (ink ushr 32).toInt()
            "L65" -> (ink ushr 40).toInt()
            "L66" -> TRIPWIRE_LOCKED
            "L67" -> DEFAULT_PAGE_ID
            "L68" -> DEFAULT_PAGE_ID ushr 8
            "L69" -> DEFAULT_PAGE_ID ushr 16
            "L70" -> DEFAULT_PAGE_ID ushr 24
            "L71" -> DEFAULT_AID
            "L72" -> DEFAULT_AID ushr 8
            "L73" -> DEFAULT_AID ushr 16
            "L74" -> DEFAULT_AID ushr 24
            "L79" -> infoLen
            "L80" -> infoLen ushr 8
            "L84" -> tailLen
            "L85" -> tailLen ushr 8
            else -> 0
        } and 0xFF
    }

    fun generateABogusWithRng(
        query: String,
        body: String,
        userAgent: String,
        browserInfo: String,
        nowMs: Long,
        rng: () -> Double
    ): String {
        val clampedNow = maxOf(nowMs, FORTNIGHT_EPOCH_MS)
        val qDigest = digestOf(query)
        val bDigest = digestOf(body)
        val uaDigest = userAgentDigest(userAgent)

        val infoBytes = jsBytes(browserInfo)
        val tailBytes = jsBytes("${(clampedNow + 3L) and 0xFFL},")

        val v0 = maskPair(SDK_VERSION[0], SDK_VERSION[1], rng)
        val probe = probeNoise(rng)
        val tripwire = tripwireNoise(rng)
        val v1 = maskPair(SDK_VERSION[2], SDK_VERSION[3], rng, lowOverride = probe, highOverride = tripwire)
        val version = intArrayOf(v0[0], v0[1], v0[2], v0[3], v1[0], v1[1], v1[2], v1[3])

        var checksum = 0
        for (b in version) {
            checksum = checksum xor (b and 0xFF)
        }

        val bodyBytes = ByteArray(50 + infoBytes.size + tailBytes.size + 1)
        var pos = 0
        for (name in FIELD_ORDER) {
            val v = fieldValue(name, clampedNow, infoBytes.size, tailBytes.size, qDigest, bDigest, uaDigest)
            checksum = checksum xor (v and 0xFF)
            bodyBytes[pos++] = v.toByte()
        }
        System.arraycopy(infoBytes, 0, bodyBytes, pos, infoBytes.size)
        pos += infoBytes.size
        System.arraycopy(tailBytes, 0, bodyBytes, pos, tailBytes.size)
        pos += tailBytes.size
        bodyBytes[pos] = (checksum and 0xFF).toByte()

        val hNoise = headerNoise(userAgent, rng)
        val header = maskPair(HEADER_MAGIC[0], HEADER_MAGIC[1], rng, highOverride = hNoise)
        val frame = expandNoise(bodyBytes, rng)

        val plain = ByteArray(version.size + frame.size)
        for (i in version.indices) plain[i] = version[i].toByte()
        System.arraycopy(frame, 0, plain, version.size, frame.size)

        val sealed = rc4Bdms(byteArrayOf(PAYLOAD_KEY.toByte()), plain)
        val full = ByteArray(header.size + sealed.size)
        for (i in header.indices) full[i] = header[i].toByte()
        System.arraycopy(sealed, 0, full, header.size, sealed.size)

        return encodeBase64Custom(full, ALPHABET_S4)
    }

    fun generateABogus(
        query: String,
        body: String = "",
        userAgent: String = WEB_CHROME_UA
    ): String = generateABogusWithRng(
        query = query,
        body = body,
        userAgent = userAgent,
        browserInfo = DEFAULT_BROWSER_INFO,
        nowMs = System.currentTimeMillis(),
        rng = { Random.nextDouble() }
    )

    private fun hexVal(ch: Char): Int = when (ch) {
        in '0'..'9' -> ch - '0'
        in 'a'..'f' -> ch - 'a' + 10
        in 'A'..'F' -> ch - 'A' + 10
        else -> -1
    }

    /** Percent-decodes `%XX` while deliberately preserving literal `+`. */
    private fun unquotePreservePlus(input: String): String {
        val raw = input.toByteArray(Charsets.UTF_8)
        val out = ByteArray(raw.size)
        var len = 0
        var i = 0
        while (i < raw.size) {
            if (raw[i] == '%'.code.toByte() && i + 2 < raw.size) {
                val hi = hexVal((raw[i + 1].toInt() and 0xFF).toChar())
                val lo = hexVal((raw[i + 2].toInt() and 0xFF).toChar())
                if (hi >= 0 && lo >= 0) {
                    out[len++] = ((hi shl 4) or lo).toByte()
                    i += 3
                    continue
                }
            }
            out[len++] = raw[i]
            i += 1
        }
        return String(out, 0, len, Charsets.UTF_8)
    }

    private fun quoteWithSafe(input: String, allowStar: Boolean): String {
        val hex = "0123456789ABCDEF"
        val bytes = input.toByteArray(Charsets.UTF_8)
        val sb = StringBuilder(bytes.size)
        for (rawByte in bytes) {
            val b = rawByte.toInt() and 0xFF
            val ch = b.toChar()
            val alwaysSafe = (ch in 'A'..'Z') || (ch in 'a'..'z') || (ch in '0'..'9') ||
                ch == '-' || ch == '_' || ch == '.' || ch == '~'
            if (alwaysSafe || (allowStar && ch == '*')) {
                sb.append(ch)
            } else {
                sb.append('%')
                sb.append(hex[b ushr 4])
                sb.append(hex[b and 0x0F])
            }
        }
        return sb.toString()
    }

    fun quoteWebSign(input: String): String = quoteWithSafe(input, allowStar = true)
    fun quoteUnreserved(input: String): String = quoteWithSafe(input, allowStar = false)

    private fun queryPairsPreservePlus(query: String): MutableList<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        for (part in query.split('&')) {
            if (part.isEmpty()) continue
            val eq = part.indexOf('=')
            if (eq >= 0) {
                out += unquotePreservePlus(part.substring(0, eq)) to unquotePreservePlus(part.substring(eq + 1))
            } else {
                out += unquotePreservePlus(part) to ""
            }
        }
        return out
    }

    private fun encodeWebSignPairsInternal(pairs: List<Pair<String, String>>): String =
        pairs.joinToString("&") { (k, v) -> "${quoteWebSign(k)}=${quoteWebSign(v)}" }

    fun encodePairsWebSign(pairs: List<Pair<String, String>>): String =
        encodeWebSignPairsInternal(pairs)

    fun websignNormalizeQuery(query: String): String =
        encodeWebSignPairsInternal(queryPairsPreservePlus(query))

    fun websignSignWithTimestamp(query: String, uifid: String, timestampSec: Long): Pair<String, String> {
        val stamp = timestampSec.toString()
        val pairs = queryPairsPreservePlus(query)
        if (pairs.none { it.first == WEBSIGN_UIFID_PARAM }) {
            pairs += WEBSIGN_UIFID_PARAM to uifid
        }
        pairs += WEBSIGN_TIMESTAMP_PARAM to stamp
        val hashed = encodeWebSignPairsInternal(pairs)
        val md5 = MessageDigest.getInstance("MD5")
            .digest("${uifid}_${stamp}_${WEBSIGN_SALT}_${hashed}".toByteArray(Charsets.UTF_8))
        val signature = bytesToHexLower(md5)
        return "${hashed}&${WEBSIGN_SIGNATURE_PARAM}=${signature}" to signature
    }

    fun isSignProtectedUrl(urlStr: String): Boolean {
        val path = try {
            URI(urlStr).rawPath.orEmpty()
        } catch (_: Exception) {
            return false
        }
        var norm = if (path.isEmpty()) "/" else path
        if (!norm.startsWith('/')) norm = "/$norm"
        if (!norm.endsWith('/')) norm = "$norm/"
        return norm in DOUYIN_SIGNED_PATHS
    }

    private fun getQueryValue(query: String, name: String): String {
        for (part in query.split('&')) {
            if (part.isEmpty()) continue
            val eq = part.indexOf('=')
            val k = if (eq >= 0) part.substring(0, eq) else part
            val v = if (eq >= 0) part.substring(eq + 1) else ""
            if (unquotePreservePlus(k) == name) {
                return unquotePreservePlus(v)
            }
        }
        return ""
    }

    fun signDouyinWebQuery(
        url: String,
        query: String,
        body: String = "",
        userAgent: String = WEB_CHROME_UA
    ): String {
        val protected = url.isNotEmpty() && isSignProtectedUrl(url)
        val uifid = if (protected) getQueryValue(query, WEBSIGN_UIFID_PARAM) else ""
        val effectiveQuery = if (uifid.isNotEmpty()) websignNormalizeQuery(query) else query
        val aBogus = generateABogus(effectiveQuery, body, userAgent)
        val signed = "${effectiveQuery}&a_bogus=${quoteUnreserved(aBogus)}"
        if (uifid.isEmpty()) return signed
        return websignSignWithTimestamp(signed, uifid, System.currentTimeMillis() / 1000L).first
    }
}
