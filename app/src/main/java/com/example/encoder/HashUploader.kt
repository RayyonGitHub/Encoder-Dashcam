package com.example.encoder

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class HashUploader(
    private val localQueue: LocalQueue,
    private val api: SupabaseRestClient
) {
    data class UploadStatus(val ok: Boolean, val message: String)

    suspend fun uploadPending(): UploadStatus = withContext(Dispatchers.IO) {
        var offset = localQueue.getUploadedOffset()
        val total = localQueue.countLines()
        if (offset >= total) return@withContext UploadStatus(true, "Nothing to upload")

        while (true) {
            val batch = localQueue.readBatch(offset, SupabaseConfig.UPLOAD_BATCH_SIZE)
            if (batch.isEmpty()) break

            val res = api.upsertFrameHashesBatch(batch)
            if (!res.ok) return@withContext UploadStatus(false, res.message)

            offset += batch.size
            localQueue.setUploadedOffset(offset)

            if (offset >= localQueue.countLines()) break
        }

        UploadStatus(true, "Uploaded up to offset=$offset")
    }
}
