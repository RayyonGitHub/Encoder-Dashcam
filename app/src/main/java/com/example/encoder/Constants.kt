package com.example.encoder

object Constants {
    const val HASH_FPS = 10
    const val UPLOAD_EVERY_N_PROOFS = 25

    // Délai de validité logique (exigence: 2h par exemple)
    const val TTL_MS = 2 * 60 * 60 * 1000L // 2h

    // ✅ Segmentation automatique : 120 secondes
    const val SEGMENT_DURATION_MS = 120_000L
}
