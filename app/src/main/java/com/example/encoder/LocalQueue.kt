package com.example.encoder

import android.content.Context
import org.json.JSONObject
import java.io.File

class LocalQueue(
    context: Context,
    private val queueName: String
) {
    private val queueFile: File = File(context.filesDir, "${queueName}.jsonl")
    private val offsetFile: File = File(context.filesDir, "${queueName}.offset")

    fun append(proof: FrameProof) {
        val json = JSONObject().apply {
            put("session_id", proof.session_id)
            put("frame_index", proof.frame_index)
            put("timestamp_us", proof.timestamp_us)
            put("content_hash_hex", proof.content_hash_hex)
            put("proof_hash_hex", proof.proof_hash_hex)
            put("repeat_count", proof.repeat_count)
            put("expires_at", proof.expires_at)
            put("hold", proof.hold)
            put("locked", proof.locked)
        }
        queueFile.appendText(json.toString() + "\n")
    }

    fun countLines(): Int {
        if (!queueFile.exists()) return 0
        return queueFile.readLines().count { it.isNotBlank() }
    }

    fun clear() {
        if (queueFile.exists()) queueFile.delete()
        if (offsetFile.exists()) offsetFile.delete()
    }

    fun getUploadedOffset(): Int {
        if (!offsetFile.exists()) return 0
        return offsetFile.readText().trim().toIntOrNull() ?: 0
    }

    fun setUploadedOffset(offset: Int) {
        offsetFile.writeText(offset.toString())
    }

    fun readBatch(offset: Int, limit: Int): List<FrameProof> {
        if (!queueFile.exists()) return emptyList()
        val lines = queueFile.readLines()
        val result = ArrayList<FrameProof>(limit)

        var idx = offset
        while (idx < lines.size && result.size < limit) {
            val line = lines[idx].trim()
            if (line.isNotEmpty()) {
                val obj = JSONObject(line)
                result.add(
                    FrameProof(
                        session_id = obj.getString("session_id"),
                        frame_index = obj.getInt("frame_index"),
                        timestamp_us = obj.getLong("timestamp_us"),
                        content_hash_hex = obj.getString("content_hash_hex"),
                        proof_hash_hex = obj.getString("proof_hash_hex"),
                        repeat_count = obj.getInt("repeat_count"),
                        expires_at = obj.optString("expires_at", ""),
                        hold = obj.optBoolean("hold", false),
                        locked = obj.optBoolean("locked", false)
                    )
                )
            }
            idx++
        }
        return result
    }
}
