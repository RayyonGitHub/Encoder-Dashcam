package com.example.encoder

object SupabaseConfig {
    // Exemple: "https://xxxxxx.supabase.co"
    const val SUPABASE_URL = "https://<PROJECT_ID>.supabase.co"

    // Anon key depuis Supabase > Project Settings > API. Ne jamais committer la vraie valeur.
    const val SUPABASE_ANON_KEY = "<SUPABASE_ANON_KEY>"

    // table REST path
    const val TABLE_FRAME_HASHES = "frame_hashes"

    // Batch size (safe)
    const val UPLOAD_BATCH_SIZE = 50
}
