package com.joel.videodl

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Pure-Kotlin Douyin Mobile App API (`aid=1128`) signing & detail client.
 *
 * Mirror of JoelGet's `douyin_mobile.rs`:
 * - `X-Gorgon` 0404 (table-scrambled, `jiji262` / `Ivan494` MIT)
 * - `X-Gorgon` 8404 & 4404 (`27Aaron/Mogu` / `SignerPy 0.12.0`)
 * - `X-Ladon` (34-round Feistel)
 * - `X-Argus` (20-field protobuf + Simon-72 + AES-128-CBC + single `\xf2\x81` prefix)
 * - `device_register` + dual-pass `/aweme/v1/aweme/detail/` (anonymous -> Cookie-in-Gorgon retry)
 */
object DouyinMobileApi {
    const val MOBILE_USER_AGENT =
        "com.ss.android.ugc.aweme/390500 (Linux; U; Android 13; zh_CN; Pixel 6; Build/TQ3A.230805.001; Cronet/TTNetVersion:6b6f6e6e 2024-04-10 QuicVersion:47946d2a 2024-03-28)"
    private const val AID = 1128
    private const val LICENSE_ID = 1_611_921_764
    private const val APP_VERSION_CODE = "390500"
    private const val APP_VERSION_NAME = "39.5.0"
    const val DEFAULT_SDK_VERSION_STR = "v05.01.02-alpha.7-ov-android"
    const val DEFAULT_SDK_VERSION = 83_952_160

    private val ARGUS_SIGN_KEY = byteArrayOf(
        0xac.toByte(), 0x1a, 0xda.toByte(), 0xae.toByte(), 0x95.toByte(), 0xa7.toByte(), 0xaf.toByte(), 0x94.toByte(),
        0xa5.toByte(), 0x11, 0x4a, 0xb3.toByte(), 0xb3.toByte(), 0xa9.toByte(), 0x7d, 0xd8.toByte(),
        0x00, 0x50, 0xaa.toByte(), 0x0a, 0x39, 0x31, 0x4c, 0x40,
        0x52, 0x8c.toByte(), 0xae.toByte(), 0xc9.toByte(), 0x52, 0x56, 0xc2.toByte(), 0x8c.toByte()
    )
    private val ARGUS_SM3_OUTPUT = byteArrayOf(
        0xfc.toByte(), 0x78, 0xe0.toByte(), 0xa9.toByte(), 0x65, 0x7a, 0x0c, 0x74,
        0x8c.toByte(), 0xe5.toByte(), 0x15, 0x59, 0x90.toByte(), 0x3c, 0xcf.toByte(), 0x03,
        0x51, 0x0e, 0x51, 0xd3.toByte(), 0xcf.toByte(), 0xf2.toByte(), 0x32, 0xd7.toByte(),
        0x13, 0x43, 0xe8.toByte(), 0x8a.toByte(), 0x32, 0x1c, 0x53, 0x04
    )

    private val GORGON_0404_KEY = intArrayOf(0x1E, 0x00, 0xE0, 0xE4, 0x93, 0x45, 0x01, 0xD0)
    private val GORGON_4404_KEY = intArrayOf(
        0xDF, 0x77, 0xB9, 0x40, 0xB9, 0x9B, 0x84, 0x83, 0xD1, 0xB9,
        0xCB, 0xD1, 0xF7, 0xC2, 0xB9, 0x85, 0xC3, 0xD0, 0xFB, 0xC3
    )

    private val REGISTER_HOSTS = listOf("log.snssdk.com", "api.amemv.com")
    private val DETAIL_HOSTS = listOf(
        "api.amemv.com",
        "api3-core-c.amemv.com",
        "aweme.snssdk.com",
        "api5-normal-lf.amemv.com",
        "api3-normal-c.amemv.com"
    )
    private val AUTH_DETAIL_HOSTS = listOf("api.amemv.com", "aweme.snssdk.com")

    private const val TIMEOUT_MS = 10_000
    private const val MAX_RESPONSE_BYTES = 4 * 1024 * 1024
    private const val MAX_DEVICE_ATTEMPTS = 2
    private const val MAX_REGISTER_ATTEMPTS = 2

    data class MobileDevice(
        val deviceId: String,
        val iid: String,
        val cdid: String,
        val openudid: String
    )

    data class DouyinMobileUserProfile(
        val secUid: String,
        val nickname: String,
        val uniqueId: String,
        val avatarUrl: String,
        val signature: String,
        val gender: Int,
        val province: String,
        val city: String,
        val country: String,
        val ipLocation: String,
        val followerCount: Long?,
        val totalFavorited: Long?,
        val awemeCount: Long?
    )

    private val deviceLock = Any()

    @Volatile
    private var cachedDevice: MobileDevice? = null

    private enum class SignProfile {
        CLEAN_0404,
        FULL_8404,
        FULL_4404
    }

    private sealed class DetailAttempt {
        data class Found(val detail: JSONObject) : DetailAttempt()
        data class Unavailable(val reason: String) : DetailAttempt()
        data class DeviceRejected(val message: String) : DetailAttempt()
        data class Transient(val message: String) : DetailAttempt()
    }

    fun quotePlus(input: String): String {
        val bytes = input.toByteArray(Charsets.UTF_8)
        val sb = StringBuilder(bytes.size)
        val hex = "0123456789ABCDEF"
        for (raw in bytes) {
            val b = raw.toInt() and 0xFF
            val isUnreserved = (b in 'A'.code..'Z'.code) ||
                (b in 'a'.code..'z'.code) ||
                (b in '0'.code..'9'.code) ||
                b == '-'.code || b == '_'.code || b == '.'.code
            when {
                isUnreserved -> sb.append(b.toChar())
                b == ' '.code -> sb.append('+')
                else -> {
                    sb.append('%')
                    sb.append(hex[(b ushr 4) and 0x0F])
                    sb.append(hex[b and 0x0F])
                }
            }
        }
        return sb.toString()
    }

    fun encodeQuery(params: List<Pair<String, String>>): String =
        params.joinToString("&") { (k, v) -> "${quotePlus(k)}=${quotePlus(v)}" }

    private fun md5Digest(data: ByteArray): ByteArray =
        MessageDigest.getInstance("MD5").digest(data)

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

    private fun hexToBytes(hex: String): ByteArray {
        if (hex.length % 2 != 0) return ByteArray(0)
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            out[i] = hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return out
    }

    private fun md5Prefix4(input: String): IntArray {
        val d = md5Digest(input.toByteArray(Charsets.UTF_8))
        return intArrayOf(
            d[0].toInt() and 0xFF,
            d[1].toInt() and 0xFF,
            d[2].toInt() and 0xFF,
            d[3].toInt() and 0xFF
        )
    }

    private fun optionalMd5Prefix4(input: String): IntArray =
        if (input.isEmpty()) IntArray(4) else md5Prefix4(input)

    private fun reverseNibble(v: Int): Int {
        val b = v and 0xFF
        return ((b and 0x0F) shl 4) or (b ushr 4)
    }

    private fun reverseBits8(v: Int): Int {
        var value = v and 0xFF
        var result = 0
        repeat(8) {
            result = (result shl 1) or (value and 1)
            value = value ushr 1
        }
        return result and 0xFF
    }

    private fun buildGorgon0404Table(): IntArray {
        val table = IntArray(256) { it }
        var carry: Int? = null
        for (i in 0 until 256) {
            var value = when {
                i == 0 -> 0
                carry != null && carry != 0 -> carry
                else -> table[i - 1]
            }
            if (value == 0x55 && i != 1 && carry != 0x55) {
                value = 0
            }
            val index = (value + i + GORGON_0404_KEY[i % GORGON_0404_KEY.size]) % 256
            carry = if (index < i) index else null
            table[i] = table[index]
        }
        return table
    }

    private val GORGON_0404_TABLE by lazy { buildGorgon0404Table() }

    fun gorgon0404(query: String, body: String = "", cookie: String = "", unix: Long): String {
        val table = GORGON_0404_TABLE
        val payload = IntArray(20)
        val qm = md5Prefix4(query)
        val bm = optionalMd5Prefix4(body)
        val cm = optionalMd5Prefix4(cookie)
        for (i in 0..3) {
            payload[i] = qm[i]
            payload[4 + i] = bm[i]
            payload[8 + i] = cm[i]
        }
        payload[16] = ((unix ushr 24) and 0xFFL).toInt()
        payload[17] = ((unix ushr 16) and 0xFFL).toInt()
        payload[18] = ((unix ushr 8) and 0xFFL).toInt()
        payload[19] = (unix and 0xFFL).toInt()

        val work = table.copyOf()
        val out = payload.copyOf()
        var previous = 0
        for (i in 0 until 20) {
            previous = (table[i + 1] + previous) % 256
            val picked = work[previous]
            work[i + 1] = picked
            out[i] = payload[i] xor work[(picked + picked) % 256]
        }

        val finalized = out.copyOf()
        for (i in 0 until 20) {
            val swapped = reverseNibble(finalized[i])
            val mixed = reverseBits8(swapped xor finalized[(i + 1) % 20]) xor 0x14
            finalized[i] = mixed.inv() and 0xFF
        }

        val bytes = ByteArray(20) { finalized[it].toByte() }
        return "0404d0e40001${bytesToHexLower(bytes)}"
    }

    fun gorgon8404(query: String, body: String = "", cookie: String = "", unix: Long): String {
        val payload = ByteArray(20)
        val qm = md5Prefix4(query)
        val bm = optionalMd5Prefix4(body)
        val cm = optionalMd5Prefix4(cookie)
        for (i in 0..3) {
            payload[i] = qm[i].toByte()
            payload[4 + i] = bm[i].toByte()
            payload[8 + i] = cm[i].toByte()
        }
        payload[12] = 0x01
        payload[13] = 0x01
        payload[14] = 0x02
        payload[15] = 0x04
        payload[16] = ((unix ushr 24) and 0xFFL).toByte()
        payload[17] = ((unix ushr 16) and 0xFFL).toByte()
        payload[18] = ((unix ushr 8) and 0xFFL).toByte()
        payload[19] = (unix and 0xFFL).toByte()

        val u = UUID.randomUUID()
        val randA = (u.mostSignificantBits and 0xFFL).toInt()
        val randB = ((u.mostSignificantBits ushr 8) and 0xF0L).toInt()
        return "8404%02x%02x0000%s".format(randB, randA, bytesToHexLower(payload))
    }

    fun gorgon4404(query: String, body: String = "", cookie: String = "", unix: Long): String {
        val payload = IntArray(20)
        val qm = md5Prefix4(query)
        val bm = optionalMd5Prefix4(body)
        val cm = optionalMd5Prefix4(cookie)
        for (i in 0..3) {
            payload[i] = qm[i]
            payload[4 + i] = bm[i]
            payload[8 + i] = cm[i]
        }
        payload[12] = 0x00
        payload[13] = 0x06
        payload[14] = 0x0B
        payload[15] = 0x1C
        payload[16] = ((unix ushr 24) and 0xFFL).toInt()
        payload[17] = ((unix ushr 16) and 0xFFL).toInt()
        payload[18] = ((unix ushr 8) and 0xFFL).toInt()
        payload[19] = (unix and 0xFFL).toInt()

        val eor = IntArray(20) { payload[it] xor GORGON_4404_KEY[it] }
        for (i in 0 until 20) {
            val mixed = reverseNibble(eor[i]) xor eor[(i + 1) % 20]
            eor[i] = (reverseBits8(mixed).inv() xor 0x14) and 0xFF
        }
        val bytes = ByteArray(20) { eor[it].toByte() }
        return "0404b0d30000${bytesToHexLower(bytes)}"
    }

    private fun readU64Le(bytes: ByteArray, offset: Int): Long {
        var out = 0L
        for (i in 0 until 8) {
            if (offset + i < bytes.size) {
                out = out or ((bytes[offset + i].toLong() and 0xFFL) shl (i * 8))
            }
        }
        return out
    }

    private fun writeU64Le(out: ByteArray, offset: Int, value: Long) {
        for (i in 0 until 8) {
            out[offset + i] = ((value ushr (i * 8)) and 0xFFL).toByte()
        }
    }

    private fun pkcs7Pad(data: ByteArray, blockSize: Int): ByteArray {
        val pad = blockSize - (data.size % blockSize)
        val out = ByteArray(data.size + pad)
        System.arraycopy(data, 0, out, 0, data.size)
        for (i in data.size until out.size) {
            out[i] = pad.toByte()
        }
        return out
    }

    fun ladonEncrypt(
        khronos: Long,
        licenseId: Int = LICENSE_ID,
        aid: Int = AID,
        randomBytes: ByteArray? = null
    ): String {
        val rand = randomBytes ?: run {
            val u = UUID.randomUUID()
            val bb = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(u.mostSignificantBits)
            bb.array().copyOfRange(0, 4)
        }
        val data = "$khronos-$licenseId-$aid".toByteArray(Charsets.UTF_8)
        val keygen = rand + aid.toString().toByteArray(Charsets.UTF_8)
        val md5Hex = bytesToHexLower(md5Digest(keygen)).toByteArray(Charsets.US_ASCII)

        val hashTable = ByteArray(288)
        System.arraycopy(md5Hex, 0, hashTable, 0, minOf(32, md5Hex.size))
        val temp = ArrayDeque<Long>()
        for (i in 0 until 4) {
            temp.addLast(readU64Le(hashTable, i * 8))
        }
        var bufferB0 = temp.removeFirst()
        var bufferB8 = temp.removeFirst()
        for (i in 0 until 0x22) {
            val x9 = bufferB0
            var x8 = java.lang.Long.rotateRight(bufferB8, 8)
            x8 = (x8 + x9) xor i.toLong()
            temp.addLast(x8)
            x8 = x8 xor java.lang.Long.rotateRight(x9, 0x3D)
            writeU64Le(hashTable, (i + 1) * 8, x8)
            bufferB0 = x8
            bufferB8 = temp.removeFirst()
        }

        val padded = pkcs7Pad(data, 16)
        val encrypted = ByteArray(padded.size)
        var off = 0
        while (off < padded.size) {
            var d0 = readU64Le(padded, off)
            var d1 = readU64Le(padded, off + 8)
            for (i in 0 until 0x22) {
                val h = readU64Le(hashTable, i * 8)
                d1 = h xor (d0 + java.lang.Long.rotateRight(d1, 8))
                d0 = d1 xor java.lang.Long.rotateRight(d0, 0x3D)
            }
            writeU64Le(encrypted, off, d0)
            writeU64Le(encrypted, off + 8, d1)
            off += 16
        }

        return Base64.getEncoder().encodeToString(rand + encrypted)
    }

    private fun simonEnc(pt0: Long, pt1: Long, key: LongArray): LongArray {
        val schedule = LongArray(72)
        for (i in 0 until 4) schedule[i] = key[i]
        val magic = 0x3DC94C3A046D678BL
        for (i in 4 until 72) {
            var tmp = java.lang.Long.rotateRight(schedule[i - 1], 3)
            tmp = tmp xor schedule[i - 3]
            tmp = tmp xor java.lang.Long.rotateRight(tmp, 1)
            val bit = (magic ushr ((i - 4) % 62)) and 1L
            schedule[i] = schedule[i - 4].inv() xor tmp xor bit xor 3L
        }
        var xI = pt0
        var xI1 = pt1
        for (kw in schedule) {
            val tmp = xI1
            val f = java.lang.Long.rotateLeft(xI1, 1) and java.lang.Long.rotateLeft(xI1, 8)
            xI1 = xI xor f xor java.lang.Long.rotateLeft(xI1, 2) xor kw
            xI = tmp
        }
        return longArrayOf(xI, xI1)
    }

    private sealed class ProtoVal {
        data class Varint(val value: Long) : ProtoVal()
        data class Bytes(val value: ByteArray) : ProtoVal()
        data class Msg(val fields: List<Pair<Int, ProtoVal>>) : ProtoVal()
    }

    private fun writeVarint(out: ByteArrayOutputStream, value: Long) {
        var vint = value and 0xFFFFFFFFL
        while (vint > 0x80L) {
            out.write(((vint and 0x7FL) or 0x80L).toInt())
            vint = vint ushr 7
        }
        out.write((vint and 0x7FL).toInt())
    }

    private fun encodeProto(fields: List<Pair<Int, ProtoVal>>): ByteArray {
        val out = ByteArrayOutputStream()
        for ((idx, v) in fields) {
            when (v) {
                is ProtoVal.Varint -> {
                    writeVarint(out, (idx.toLong() shl 3))
                    writeVarint(out, v.value)
                }
                is ProtoVal.Bytes -> {
                    writeVarint(out, ((idx.toLong() shl 3) or 2L))
                    writeVarint(out, v.value.size.toLong())
                    out.write(v.value)
                }
                is ProtoVal.Msg -> {
                    val enc = encodeProto(v.fields)
                    writeVarint(out, ((idx.toLong() shl 3) or 2L))
                    writeVarint(out, enc.size.toLong())
                    out.write(enc)
                }
            }
        }
        return out.toByteArray()
    }

    private fun queryParam(query: String, key: String): String {
        for (pair in query.split('&')) {
            val idx = pair.indexOf('=')
            if (idx > 0 && pair.substring(0, idx) == key) {
                return pair.substring(idx + 1)
            }
        }
        return ""
    }

    private fun aes128CbcEncrypt(key: ByteArray, iv: ByteArray, data: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(data)
    }

    fun argusSign(
        query: String,
        stubHex: String,
        unix: Long,
        aid: Int = AID,
        licenseId: Int = LICENSE_ID,
        platform: Int = 0,
        secDeviceId: String = "",
        sdkVersion: String = DEFAULT_SDK_VERSION_STR,
        sdkVersionInt: Int = DEFAULT_SDK_VERSION,
        randOverride: Long? = null
    ): String {
        val deviceId = queryParam(query, "device_id")
        val versionName = queryParam(query, "version_name")
        val randVal = randOverride ?: run {
            val u = UUID.randomUUID()
            (u.mostSignificantBits and 0x7FFFFFFFL)
        }
        val bodyHash = if (stubHex.isEmpty()) {
            DouyinSign.sm3Hash(ByteArray(16)).copyOfRange(0, 6)
        } else {
            DouyinSign.sm3Hash(hexToBytes(stubHex)).copyOfRange(0, 6)
        }
        val queryHash = if (query.isEmpty()) {
            DouyinSign.sm3Hash(ByteArray(16)).copyOfRange(0, 6)
        } else {
            DouyinSign.sm3Hash(query.toByteArray(Charsets.UTF_8)).copyOfRange(0, 6)
        }

        val bean = listOf(
            1 to ProtoVal.Varint(0x20200929L shl 1),
            2 to ProtoVal.Varint(2L),
            3 to ProtoVal.Varint(randVal),
            4 to ProtoVal.Bytes(aid.toString().toByteArray(Charsets.UTF_8)),
            5 to ProtoVal.Bytes(deviceId.toByteArray(Charsets.UTF_8)),
            6 to ProtoVal.Bytes(licenseId.toString().toByteArray(Charsets.UTF_8)),
            7 to ProtoVal.Bytes(versionName.toByteArray(Charsets.UTF_8)),
            8 to ProtoVal.Bytes(sdkVersion.toByteArray(Charsets.UTF_8)),
            9 to ProtoVal.Varint(sdkVersionInt.toLong()),
            10 to ProtoVal.Bytes(ByteArray(8)),
            11 to ProtoVal.Varint(platform.toLong()),
            12 to ProtoVal.Varint(unix shl 1),
            13 to ProtoVal.Bytes(bodyHash),
            14 to ProtoVal.Bytes(queryHash),
            15 to ProtoVal.Msg(
                listOf(
                    1 to ProtoVal.Varint(1L),
                    2 to ProtoVal.Varint(1L),
                    3 to ProtoVal.Varint(1L),
                    7 to ProtoVal.Varint(3_348_294_860L)
                )
            ),
            16 to ProtoVal.Bytes(secDeviceId.toByteArray(Charsets.UTF_8)),
            20 to ProtoVal.Bytes("none".toByteArray(Charsets.UTF_8)),
            21 to ProtoVal.Varint(738L),
            23 to ProtoVal.Msg(
                listOf(
                    1 to ProtoVal.Bytes("NX551J".toByteArray(Charsets.UTF_8)),
                    2 to ProtoVal.Varint(8196L),
                    4 to ProtoVal.Varint(2_162_219_008L)
                )
            ),
            25 to ProtoVal.Varint(2L)
        )

        val protobuf = pkcs7Pad(encodeProto(bean), 16)
        val keyList = LongArray(4) { i -> readU64Le(ARGUS_SM3_OUTPUT, i * 8) }
        val encPb = ByteArray(protobuf.size)
        var off = 0
        while (off < protobuf.size) {
            val ct = simonEnc(readU64Le(protobuf, off), readU64Le(protobuf, off + 8), keyList)
            writeU64Le(encPb, off, ct[0])
            writeU64Le(encPb, off + 8, ct[1])
            off += 16
        }

        val prefix8 = byteArrayOf(
            0xf2.toByte(), 0xf7.toByte(), 0xfc.toByte(), 0xff.toByte(),
            0xf2.toByte(), 0xf7.toByte(), 0xfc.toByte(), 0xff.toByte()
        )
        val mixed = prefix8 + encPb
        for (i in 8 until mixed.size) {
            mixed[i] = (mixed[i].toInt() xor mixed[i % 8].toInt()).toByte()
        }
        mixed.reverse()

        val head = byteArrayOf(
            0xa6.toByte(), 0x6e, 0xad.toByte(), 0x9f.toByte(), 0x77, 0x01, 0xd0.toByte(), 0x0c, 0x18
        )
        val buffer = head + mixed + "ao".toByteArray(Charsets.US_ASCII)

        val aesKey = md5Digest(ARGUS_SIGN_KEY.copyOfRange(0, 16))
        val aesIv = md5Digest(ARGUS_SIGN_KEY.copyOfRange(16, 32))
        val ciphertext = aes128CbcEncrypt(aesKey, aesIv, buffer)

        // Prepend \xf2\x81 ONCE outside AES-CBC ciphertext.
        val out = byteArrayOf(0xf2.toByte(), 0x81.toByte()) + ciphertext
        return Base64.getEncoder().encodeToString(out)
    }

    fun traceId(deviceId: String): String {
        val millis = System.currentTimeMillis()
        val e = "%08x".format(millis % 4_294_967_295L)
        val numeric = deviceId.replace("-", "").toBigIntegerOrNull() ?: java.math.BigInteger.ZERO
        val e2 = numeric.toString(16)
        val r = (22 - e2.length - 4).coerceAtLeast(0)
        val cLen = "%02d".format(e2.length)
        val seedSource = "%016x".format(UUID.randomUUID().mostSignificantBits)
        val seed = seedSource.take(r)
        val body = "$e$cLen$e2$seed"
        return "00-$body-${body.take(16)}-01"
    }

    private fun commonParams(): MutableList<Pair<String, String>> = mutableListOf(
        "aid" to AID.toString(),
        "app_name" to "aweme",
        "version_code" to APP_VERSION_CODE,
        "version_name" to APP_VERSION_NAME,
        "device_platform" to "android",
        "os" to "android",
        "os_version" to "13",
        "ssmix" to "a",
        "language" to "zh",
        "channel" to "wandoujia_aweme",
        "device_type" to "Pixel 6",
        "device_brand" to "google",
        "resolution" to "1080*2400",
        "dpi" to "420",
        "host_abi" to "arm64-v8a",
        "manifest_version_code" to APP_VERSION_CODE,
        "update_version_code" to APP_VERSION_CODE,
        "ac" to "wifi",
        "app_type" to "normal",
        "cpu_support64" to "true"
    )

    private fun isValidId(id: String): Boolean {
        val t = id.trim()
        return t.isNotEmpty() && t.any { it != '0' }
    }

    private fun readCapped(conn: HttpURLConnection, limit: Int): ByteArray? {
        val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
        stream ?: return ByteArray(0)
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        stream.use { input ->
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                if (out.size() + n > limit) return null
                out.write(buf, 0, n)
            }
        }
        return out.toByteArray()
    }

    private fun applySignedHeaders(
        conn: HttpURLConnection,
        query: String,
        body: String,
        cookie: String,
        deviceId: String,
        profile: SignProfile,
        jsonBody: Boolean
    ) {
        val unix = System.currentTimeMillis() / 1000L
        val millis = System.currentTimeMillis()
        conn.setRequestProperty("User-Agent", MOBILE_USER_AGENT)
        conn.setRequestProperty("x-khronos", unix.toString())
        conn.setRequestProperty("sdk-version", "2")
        conn.setRequestProperty("passport-sdk-version", "203226")

        val gorgon = when (profile) {
            SignProfile.CLEAN_0404 -> gorgon0404(query, body, cookie, unix)
            SignProfile.FULL_8404 -> gorgon8404(query, body, cookie, unix)
            SignProfile.FULL_4404 -> gorgon4404(query, body, cookie, unix)
        }
        conn.setRequestProperty("x-gorgon", gorgon)

        if (profile == SignProfile.FULL_8404 || profile == SignProfile.FULL_4404) {
            val stubLower = bytesToHexLower(md5Digest(body.toByteArray(Charsets.UTF_8)))
            conn.setRequestProperty("x-ss-req-ticket", millis.toString())
            conn.setRequestProperty("x-ss-stub", stubLower.uppercase())
            conn.setRequestProperty("x-ladon", ladonEncrypt(unix))
            conn.setRequestProperty("x-argus", argusSign(query, stubLower, unix))
            conn.setRequestProperty("x-tt-trace-id", traceId(deviceId))
        } else if (body.isNotEmpty()) {
            val stubUpper = bytesToHexLower(md5Digest(body.toByteArray(Charsets.UTF_8))).uppercase()
            conn.setRequestProperty("x-ss-stub", stubUpper)
        }

        if (jsonBody) {
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        if (cookie.isNotEmpty()) {
            conn.setRequestProperty("Cookie", cookie)
        }
    }

    private fun registerDevice(): MobileDevice? {
        repeat(MAX_REGISTER_ATTEMPTS) {
            for (host in REGISTER_HOSTS) {
                val cdid = UUID.randomUUID().toString()
                val openudid = bytesToHexLower(
                    ByteBuffer.allocate(8).putLong(UUID.randomUUID().mostSignificantBits).array()
                )
                val unix = System.currentTimeMillis() / 1000L
                val millis = System.currentTimeMillis()
                val params = commonParams()
                params += "cdid" to cdid
                params += "openudid" to openudid
                params += "ts" to unix.toString()
                params += "_rticket" to millis.toString()
                val query = encodeQuery(params)

                val bodyJson = JSONObject().apply {
                    put("magic_tag", "ss_app_log")
                    put(
                        "header",
                        JSONObject().apply {
                            put("display_name", "抖音")
                            put("aid", AID)
                            put("channel", "wandoujia_aweme")
                            put("package", "com.ss.android.ugc.aweme")
                            put("app_version", APP_VERSION_NAME)
                            put("version_code", 390500)
                            put("manifest_version_code", 390500)
                            put("update_version_code", 390500)
                            put("sdk_version", "3.9.5")
                            put("sdk_target_version", 29)
                            put("os", "Android")
                            put("os_version", "13")
                            put("os_api", 33)
                            put("device_model", "Pixel 6")
                            put("device_brand", "google")
                            put("device_manufacturer", "Google")
                            put("cpu_abi", "arm64-v8a")
                            put("release_build", "TQ3A.230805.001")
                            put("density_dpi", 420)
                            put("display_density", "xhdpi")
                            put("resolution", "1080x2400")
                            put("language", "zh")
                            put("timezone", 8)
                            put("region", "CN")
                            put("tz_name", "Asia/Shanghai")
                            put("cdid", cdid)
                            put("openudid", openudid)
                            put("clientudid", UUID.randomUUID().toString())
                            put("google_aid", "")
                            put("req_id", UUID.randomUUID().toString())
                        }
                    )
                    put("_gen_time", unix)
                }.toString()

                val conn = try {
                    (URL("https://$host/service/2/device_register/?$query").openConnection() as HttpURLConnection).apply {
                        instanceFollowRedirects = false
                        connectTimeout = TIMEOUT_MS
                        readTimeout = TIMEOUT_MS
                        requestMethod = "POST"
                        doOutput = true
                        applySignedHeaders(this, query, bodyJson, "", "0", SignProfile.FULL_8404, true)
                    }
                } catch (_: Exception) {
                    continue
                }

                try {
                    val bodyBytes = bodyJson.toByteArray(Charsets.UTF_8)
                    conn.outputStream.use { it.write(bodyBytes) }
                    if (conn.responseCode != 200) continue
                    val raw = readCapped(conn, 64 * 1024) ?: continue
                    val root = JSONObject(String(raw, Charsets.UTF_8))
                    val devId = listOf("device_id_str", "device_id")
                        .map { root.optString(it, "").trim() }
                        .firstOrNull { isValidId(it) } ?: continue
                    val iid = listOf("install_id_str", "install_id", "iid")
                        .map { root.optString(it, "").trim() }
                        .firstOrNull { isValidId(it) } ?: continue
                    return MobileDevice(devId, iid, cdid, openudid)
                } catch (_: Exception) {
                    continue
                } finally {
                    conn.disconnect()
                }
            }
        }
        return null
    }

    private fun ensureDevice(): MobileDevice? {
        synchronized(deviceLock) {
            cachedDevice?.let { return it }
            val fresh = registerDevice() ?: return null
            cachedDevice = fresh
            return fresh
        }
    }

    private fun evictDevice(bad: MobileDevice) {
        synchronized(deviceLock) {
            if (cachedDevice?.deviceId == bad.deviceId) {
                cachedDevice = null
            }
        }
    }

    private fun sendDetailOnce(
        host: String,
        device: MobileDevice,
        awemeId: String,
        cookie: String,
        profile: SignProfile
    ): DetailAttempt {
        val unix = System.currentTimeMillis() / 1000L
        val millis = System.currentTimeMillis()
        val params = commonParams()
        params.add(0, "aweme_id" to awemeId)
        params += "is_guest_mode" to "0"
        params += "minor_status" to "0"
        params += "device_id" to device.deviceId
        params += "iid" to device.iid
        params += "cdid" to device.cdid
        params += "openudid" to device.openudid
        params += "ts" to unix.toString()
        params += "_rticket" to millis.toString()
        val query = encodeQuery(params)

        val conn = try {
            (URL("https://$host/aweme/v1/aweme/detail/?$query").openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                requestMethod = "GET"
                applySignedHeaders(this, query, "", cookie, device.deviceId, profile, false)
            }
        } catch (e: Exception) {
            return DetailAttempt.Transient("$host network error: ${e.javaClass.simpleName}")
        }

        return try {
            val code = conn.responseCode
            if (code != 200) {
                return DetailAttempt.Transient("$host HTTP $code")
            }
            val raw = readCapped(conn, MAX_RESPONSE_BYTES)
                ?: return DetailAttempt.Transient("$host body too large")
            if (raw.isEmpty()) {
                return DetailAttempt.DeviceRejected("$host ($profile) empty body")
            }
            val root = try {
                JSONObject(String(raw, Charsets.UTF_8))
            } catch (_: Exception) {
                return DetailAttempt.DeviceRejected("$host ($profile) non-JSON body")
            }
            val detail = root.optJSONObject("aweme_detail") ?: root.optJSONObject("aweme")
            if (detail != null) {
                val retId = detail.optString("aweme_id", "").trim()
                return if (retId.isEmpty() || retId == awemeId) {
                    DetailAttempt.Found(detail)
                } else {
                    DetailAttempt.Unavailable("mismatched aweme_id on $host")
                }
            }
            val filterReason = root.optJSONObject("filter_detail")?.optString("filter_reason", "")?.trim().orEmpty()
            val statusCode = root.optInt("status_code", 0)
            val statusMsg = root.optString("status_msg", "").trim()
            val parts = mutableListOf<String>()
            if (statusCode != 0) parts += "status_code=$statusCode"
            if (filterReason.isNotEmpty()) parts += "filter_reason=$filterReason"
            if (statusMsg.isNotEmpty()) parts += statusMsg
            DetailAttempt.Unavailable(parts.joinToString(", ").ifEmpty { "$host null aweme_detail" })
        } catch (e: Exception) {
            DetailAttempt.Transient("$host error: ${e.javaClass.simpleName}")
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Dual-pass mobile App API detail fetch:
     * - Pass 1: clean anonymous mobile (`0404`, then `8404` / `4404` sweep)
     * - Pass 2: if Pass 1 returns no `aweme_detail` and `cookieHeader` is non-empty,
     *   retry with `Cookie` header AND `Cookie` hashed into `X-Gorgon`.
     */
    fun fetchAwemeDetail(awemeId: String, cookieHeader: String? = null): JSONObject? {
        var activeDevice: MobileDevice? = null

        // Pass 1: Anonymous
        for (attempt in 0 until MAX_DEVICE_ATTEMPTS) {
            val device = ensureDevice() ?: return null
            activeDevice = device
            var sawRejected = false
            var sawUnavailable = false

            for (host in AUTH_DETAIL_HOSTS) {
                when (val res = sendDetailOnce(host, device, awemeId, "", SignProfile.CLEAN_0404)) {
                    is DetailAttempt.Found -> return res.detail
                    is DetailAttempt.Unavailable -> {
                        sawUnavailable = true
                        break
                    }
                    is DetailAttempt.DeviceRejected -> sawRejected = true
                    is DetailAttempt.Transient -> {}
                }
            }

            if (!sawUnavailable) {
                sweep@ for (profile in listOf(SignProfile.FULL_8404, SignProfile.FULL_4404)) {
                    for (host in DETAIL_HOSTS) {
                        when (val res = sendDetailOnce(host, device, awemeId, "", profile)) {
                            is DetailAttempt.Found -> return res.detail
                            is DetailAttempt.Unavailable -> {
                                sawUnavailable = true
                                break@sweep
                            }
                            is DetailAttempt.DeviceRejected -> sawRejected = true
                            is DetailAttempt.Transient -> {}
                        }
                    }
                }
            }

            if (sawUnavailable) break
            if (sawRejected && attempt + 1 < MAX_DEVICE_ATTEMPTS) {
                evictDevice(device)
                continue
            }
            break
        }

        // Pass 2: Authenticated with Cookie in header & X-Gorgon
        val cleanCookie = cookieHeader?.trim().orEmpty()
        if (cleanCookie.isNotEmpty()) {
            val device = activeDevice ?: ensureDevice() ?: return null
            for (profile in listOf(SignProfile.CLEAN_0404, SignProfile.FULL_8404, SignProfile.FULL_4404)) {
                for (host in AUTH_DETAIL_HOSTS) {
                    val res = sendDetailOnce(host, device, awemeId, cleanCookie, profile)
                    if (res is DetailAttempt.Found) return res.detail
                }
            }
        }

        return null
    }

    private fun firstAvatarUrl(user: JSONObject): String {
        for (field in listOf("avatar_thumb", "avatar_medium", "avatar_larger")) {
            val urls = user.optJSONObject(field)?.optJSONArray("url_list") ?: continue
            for (i in 0 until urls.length()) {
                val u = urls.optString(i, "").trim()
                if (u.isNotEmpty()) return u
            }
        }
        return ""
    }

    private fun optLongOrNull(obj: JSONObject, key: String): Long? {
        if (!obj.has(key) || obj.isNull(key)) return null
        val v = obj.opt(key)
        return when (v) {
            is Number -> v.toLong()
            is String -> v.trim().toLongOrNull()
            else -> null
        }
    }

    /**
     * Fetches user profile from `/aweme/v1/user/profile/other/` via the Douyin Mobile App API (`aid=1128`).
     * Passing `cookieHeader` includes the Cookie in both the HTTP `Cookie` header and `X-Gorgon`'s
     * cookie MD5 slot, unlocking public `gender` (1/2), `province`, `city`, and counts.
     */
    fun fetchUserProfile(secUid: String, cookieHeader: String? = null): DouyinMobileUserProfile? {
        val cleanSecUid = secUid.trim()
        if (cleanSecUid.isEmpty()) return null
        val cleanCookie = cookieHeader?.trim().orEmpty()

        for (attempt in 0 until MAX_DEVICE_ATTEMPTS) {
            val device = ensureDevice() ?: return null
            var sawRejected = false

            for (profile in listOf(SignProfile.CLEAN_0404, SignProfile.FULL_8404)) {
                for (host in AUTH_DETAIL_HOSTS) {
                    val unix = System.currentTimeMillis() / 1000L
                    val millis = System.currentTimeMillis()
                    val params = commonParams()
                    params += "sec_user_id" to cleanSecUid
                    params += "device_id" to device.deviceId
                    params += "iid" to device.iid
                    params += "cdid" to device.cdid
                    params += "openudid" to device.openudid
                    params += "ts" to unix.toString()
                    params += "_rticket" to millis.toString()
                    val query = encodeQuery(params)

                    val conn = try {
                        (URL("https://$host/aweme/v1/user/profile/other/?$query").openConnection() as HttpURLConnection).apply {
                            instanceFollowRedirects = false
                            connectTimeout = TIMEOUT_MS
                            readTimeout = TIMEOUT_MS
                            requestMethod = "GET"
                            applySignedHeaders(this, query, "", cleanCookie, device.deviceId, profile, false)
                        }
                    } catch (_: Exception) {
                        continue
                    }

                    try {
                        if (conn.responseCode != 200) continue
                        val raw = readCapped(conn, MAX_RESPONSE_BYTES) ?: continue
                        if (raw.isEmpty()) {
                            sawRejected = true
                            continue
                        }
                        val root = try {
                            JSONObject(String(raw, Charsets.UTF_8))
                        } catch (_: Exception) {
                            sawRejected = true
                            continue
                        }
                        val user = root.optJSONObject("user") ?: continue
                        val resolvedSecUid = user.optString("sec_uid", "").trim()
                            .ifEmpty { user.optString("sec_user_id", "").trim() }
                            .ifEmpty { cleanSecUid }
                        val uniqueId = user.optString("unique_id", "").trim()
                            .ifEmpty { user.optString("short_id", "").trim() }
                        return DouyinMobileUserProfile(
                            secUid = resolvedSecUid,
                            nickname = user.optString("nickname", "").trim(),
                            uniqueId = uniqueId,
                            avatarUrl = firstAvatarUrl(user),
                            signature = user.optString("signature", "").trim(),
                            gender = user.optInt("gender", 0),
                            province = user.optString("province", "").trim(),
                            city = user.optString("city", "").trim(),
                            country = user.optString("country", "").trim(),
                            ipLocation = user.optString("ip_location", "").trim(),
                            followerCount = optLongOrNull(user, "follower_count"),
                            totalFavorited = optLongOrNull(user, "total_favorited"),
                            awemeCount = optLongOrNull(user, "aweme_count")
                        )
                    } catch (_: Exception) {
                        continue
                    } finally {
                        conn.disconnect()
                    }
                }
            }

            if (sawRejected && attempt + 1 < MAX_DEVICE_ATTEMPTS) {
                evictDevice(device)
                continue
            }
            break
        }
        return null
    }
}
