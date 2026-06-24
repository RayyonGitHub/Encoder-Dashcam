package com.example.encoder

data class FrameProof(
    val session_id: String,
    val frame_index: Int,
    val timestamp_us: Long,
    val content_hash_hex: String,
    val proof_hash_hex: String,
    val repeat_count: Int,
    val expires_at: String, // ISO UTC
    val hold: Boolean = false,
    val locked: Boolean = false
)
