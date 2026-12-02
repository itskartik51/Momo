package com.personal.momo.UI_Screens.Chat.Companion

import com.personal.momo.UI_Screens.Chat.ChatMessage
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import javax.crypto.spec.SecretKeySpec

sealed class CompanionFrame {
    data class JsonFrame(val json: JSONObject) : CompanionFrame()
    data class BinaryFrame(val meta: JSONObject, val data: ByteArray) : CompanionFrame()
}

object CompanionProtocol {
    const val TCP_PORT = 47920
    const val UDP_DISCOVERY_PORT = 47921
    const val MAX_FRAME_BYTES = 26 * 1024 * 1024
    const val MAX_GUEST_MESSAGES = 100

    private const val TYPE_JSON: Byte = 1
    private const val TYPE_BINARY: Byte = 2

    fun writeJsonFrame(
        out: DataOutputStream,
        json: JSONObject,
        key: SecretKeySpec
    ) {
        val jsonBytes = json.toString().toByteArray(Charsets.UTF_8)
        val plain = ByteArray(1 + jsonBytes.size)
        plain[0] = TYPE_JSON
        System.arraycopy(jsonBytes, 0, plain, 1, jsonBytes.size)
        val encrypted = CompanionCrypto.encrypt(plain, key)
        synchronized(out) {
            out.writeInt(encrypted.size)
            out.write(encrypted)
            out.flush()
        }
    }

    fun writeBinaryFrame(
        out: DataOutputStream,
        meta: JSONObject,
        data: ByteArray,
        key: SecretKeySpec
    ) {
        val metaBytes = meta.toString().toByteArray(Charsets.UTF_8)
        val baos = ByteArrayOutputStream(1 + 4 + metaBytes.size + data.size)
        val tempOut = DataOutputStream(baos)
        tempOut.writeByte(TYPE_BINARY.toInt())
        tempOut.writeInt(metaBytes.size)
        tempOut.write(metaBytes)
        tempOut.write(data)
        tempOut.flush()

        val encrypted = CompanionCrypto.encrypt(baos.toByteArray(), key)
        synchronized(out) {
            out.writeInt(encrypted.size)
            out.write(encrypted)
            out.flush()
        }
    }

    fun readFrame(
        input: DataInputStream,
        key: SecretKeySpec
    ): CompanionFrame {
        val length = input.readInt()
        if (length <= 0 || length > MAX_FRAME_BYTES) {
            throw IllegalStateException("Invalid frame length: $length")
        }
        val encrypted = ByteArray(length)
        input.readFully(encrypted)
        val plain = CompanionCrypto.decrypt(encrypted, key)
        if (plain.isEmpty()) {
            throw IllegalStateException("Empty decrypted frame")
        }
        return when (plain[0]) {
            TYPE_JSON -> {
                val str = String(plain, 1, plain.size - 1, Charsets.UTF_8)
                CompanionFrame.JsonFrame(JSONObject(str))
            }
            TYPE_BINARY -> {
                val dis = DataInputStream(ByteArrayInputStream(plain, 1, plain.size - 1))
                val metaLen = dis.readInt()
                if (metaLen < 0 || metaLen > plain.size - 5) {
                    throw IllegalStateException("Invalid binary meta length")
                }
                val metaBytes = ByteArray(metaLen)
                dis.readFully(metaBytes)
                val remaining = plain.size - 5 - metaLen
                val dataBytes = ByteArray(remaining.coerceAtLeast(0))
                if (remaining > 0) {
                    dis.readFully(dataBytes)
                }
                CompanionFrame.BinaryFrame(
                    meta = JSONObject(String(metaBytes, Charsets.UTF_8)),
                    data = dataBytes
                )
            }
            else -> throw IllegalStateException("Unknown frame type: ${plain[0]}")
        }
    }

    fun serializeMessagesForGuest(messages: List<ChatMessage>): JSONArray {
        val arr = JSONArray()
        for (msg in messages) {
            val obj = JSONObject()
            obj.put("id", msg.id)
            obj.put("senderId", msg.senderId)
            obj.put("text", msg.text)
            obj.put("timestamp", msg.timestamp)
            obj.put("status", msg.status)
            if (!msg.replyToId.isNullOrEmpty()) obj.put("replyToId", msg.replyToId)
            if (!msg.replyToText.isNullOrEmpty()) obj.put("replyToText", msg.replyToText)
            if (msg.replyToSenderId != null) obj.put("replyToSenderId", msg.replyToSenderId)
            if (msg.mediaType > 0) {
                obj.put("mediaType", msg.mediaType)
                if (!msg.fileId.isNullOrEmpty()) obj.put("fileId", msg.fileId)
                obj.put("fileSize", msg.fileSize)
                if (!msg.blurPreview.isNullOrEmpty()) obj.put("blurPreview", msg.blurPreview)
            }
            if (msg.reactions.isNotEmpty()) {
                val rObj = JSONObject()
                for ((k, v) in msg.reactions) {
                    rObj.put(k.toString(), v)
                }
                obj.put("reactions", rObj)
            }
            arr.put(obj)
        }
        return arr
    }

    fun deserializeMessagesForGuest(
        arr: JSONArray,
        volatileLocalPaths: Map<String, String>
    ): List<ChatMessage> {
        val list = ArrayList<ChatMessage>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id", "")
            if (id.isEmpty()) continue

            val reactionsMap = mutableMapOf<Int, String>()
            val rObj = obj.optJSONObject("reactions")
            if (rObj != null) {
                val keys = rObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val kInt = k.toIntOrNull()
                    val v = rObj.optString(k, "")
                    if (kInt != null && v.isNotEmpty()) {
                        reactionsMap[kInt] = v
                    }
                }
            }

            val mediaType = obj.optInt("mediaType", 0)
            val resolvedVolatilePath = if (mediaType > 0) volatileLocalPaths[id] else null

            list.add(
                ChatMessage(
                    id = id,
                    senderId = obj.optInt("senderId", 1),
                    text = obj.optString("text", ""),
                    timestamp = obj.optLong("timestamp", 0L),
                    status = obj.optInt("status", 0),
                    replyToId = obj.optString("replyToId", "").takeIf { it.isNotEmpty() },
                    replyToText = obj.optString("replyToText", "").takeIf { it.isNotEmpty() },
                    replyToSenderId = if (obj.has("replyToSenderId")) obj.optInt("replyToSenderId") else null,
                    mediaType = mediaType,
                    fileId = obj.optString("fileId", "").takeIf { it.isNotEmpty() },
                    cryptoKey = null,
                    cryptoIv = null,
                    localPath = resolvedVolatilePath,
                    fileSize = obj.optLong("fileSize", 0L),
                    blurPreview = obj.optString("blurPreview", "").takeIf { it.isNotEmpty() },
                    reactions = reactionsMap
                )
            )
        }
        list.sortBy { it.timestamp }
        return list
    }
}
