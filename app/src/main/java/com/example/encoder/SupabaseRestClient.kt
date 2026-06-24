package com.example.encoder

import android.util.Log
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

class SupabaseRestClient {

    private val client = OkHttpClient()
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    data class Result(val ok: Boolean, val message: String)

    fun upsertFrameHashesBatch(batch: List<FrameProof>): Result {
        if (batch.isEmpty()) return Result(true, "empty batch")

        val arr = JSONArray()
        for (p in batch) {
            val obj = JSONObject().apply {
                put("session_id", p.session_id)
                put("frame_index", p.frame_index)
                put("timestamp_us", p.timestamp_us)
                put("content_hash_hex", p.content_hash_hex)
                put("proof_hash_hex", p.proof_hash_hex)
                put("repeat_count", p.repeat_count)
                put("expires_at", p.expires_at)
                put("hold", p.hold)
                put("locked", p.locked)
            }
            arr.put(obj)
        }

        val url =
            "${SupabaseConfig.SUPABASE_URL}/rest/v1/${SupabaseConfig.TABLE_FRAME_HASHES}" +
                    "?on_conflict=session_id,frame_index"

        val body = arr.toString().toRequestBody(jsonMedia)

        val req = Request.Builder()
            .url(url)
            .post(body)
            .addHeader("apikey", SupabaseConfig.SUPABASE_ANON_KEY)
            .addHeader("Authorization", "Bearer ${SupabaseConfig.SUPABASE_ANON_KEY}")
            .addHeader("Content-Type", "application/json")
            .addHeader("Accept", "application/json")
            .addHeader("Prefer", "resolution=merge-duplicates,return=minimal")
            .build()

        return try {
            client.newCall(req).execute().use { resp ->
                val respBody = resp.body?.string().orEmpty()
                Log.d("SUPABASE", "POST -> ${resp.code} body=${respBody.take(200)}")
                if (resp.isSuccessful) Result(true, "HTTP ${resp.code}")
                else Result(false, "HTTP ${resp.code}: $respBody")
            }
        } catch (e: Exception) {
            Log.e("SUPABASE", "Network error: ${e.message}", e)
            Result(false, "Exception: ${e.message}")
        }
    }
}
