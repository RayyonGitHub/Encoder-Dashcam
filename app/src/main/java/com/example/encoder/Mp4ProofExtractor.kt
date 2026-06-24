package com.example.encoder

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.ParcelFileDescriptor

class Mp4ProofExtractor {

    data class ExtractStatus(val ok: Boolean, val message: String, val producedProofs: Int)

    fun extractAndStreamProofs(
        context: Context,
        videoUri: Uri,
        sessionId: String,
        fps: Int,
        onProof: (FrameProofCore) -> Unit
    ): ExtractStatus {

        val extractor = MediaExtractor()
        var pfd: ParcelFileDescriptor? = null
        var decoder: MediaCodec? = null

        val stepUs = 1_000_000L / fps
        var produced = 0

        try {
            pfd = context.contentResolver.openFileDescriptor(videoUri, "r")
            val fd = pfd?.fileDescriptor ?: return ExtractStatus(false, "openFileDescriptor failed", 0)
            extractor.setDataSource(fd)

            var videoTrack = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("video/")) {
                    videoTrack = i
                    format = f
                    break
                }
            }
            if (videoTrack < 0 || format == null) return ExtractStatus(false, "No video track", 0)

            extractor.selectTrack(videoTrack)
            val mime = format.getString(MediaFormat.KEY_MIME)!!

            try {
                format.setInteger(
                    MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
                )
            } catch (_: Exception) {}

            decoder = MediaCodec.createDecoderByType(mime)
            decoder.configure(format, null, null, 0)
            decoder.start()

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false

            var nextSampleIndex = 0
            var nextSampleTimeUs = 0L

            var groupIndex = 0
            var currentContentHex: String? = null
            var currentContentBytes: ByteArray? = null
            var currentTimestampUs = 0L
            var currentRepeat = 0

            fun flushGroup() {
                val hex = currentContentHex ?: return
                val bytes = currentContentBytes ?: return
                if (currentRepeat <= 0) return

                val proofHex = FrameHasher.proofHashHex(groupIndex, currentTimestampUs, bytes)
                onProof(
                    FrameProofCore(
                        session_id = sessionId,
                        frame_index = groupIndex,
                        timestamp_us = currentTimestampUs,
                        content_hash_hex = hex,
                        proof_hash_hex = proofHex,
                        repeat_count = currentRepeat
                    )
                )
                produced++
            }

            while (!outputDone) {

                if (!inputDone) {
                    val inIndex = decoder.dequeueInputBuffer(10_000)
                    if (inIndex >= 0) {
                        val buf = decoder.getInputBuffer(inIndex)!!
                        val sampleSize = extractor.readSampleData(buf, 0)
                        if (sampleSize < 0) {
                            decoder.queueInputBuffer(inIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val pts = extractor.sampleTime
                            decoder.queueInputBuffer(inIndex, 0, sampleSize, pts, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIndex = decoder.dequeueOutputBuffer(info, 10_000)
                when {
                    outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {}

                    outIndex >= 0 -> {
                        var img: android.media.Image? = null
                        try {
                            if (info.size > 0) {
                                val ptsUs = info.presentationTimeUs
                                if (ptsUs >= nextSampleTimeUs) {
                                    img = decoder.getOutputImage(outIndex)
                                    if (img != null) {
                                        val i420 = I420Utils.imageToI420(img)
                                        val contentBytes = FrameHasher.sha256Bytes(i420)
                                        val contentHex = FrameHasher.bytesToHex(contentBytes)

                                        val sampleTimestampUs = nextSampleIndex.toLong() * stepUs

                                        if (currentContentHex == null) {
                                            currentContentHex = contentHex
                                            currentContentBytes = contentBytes
                                            currentTimestampUs = sampleTimestampUs
                                            currentRepeat = 1
                                        } else if (contentHex == currentContentHex) {
                                            currentRepeat += 1
                                        } else {
                                            flushGroup()
                                            groupIndex += 1
                                            currentContentHex = contentHex
                                            currentContentBytes = contentBytes
                                            currentTimestampUs = sampleTimestampUs
                                            currentRepeat = 1
                                        }

                                        nextSampleIndex += 1
                                        nextSampleTimeUs = nextSampleIndex.toLong() * stepUs
                                    }
                                }
                            }
                        } finally {
                            try { img?.close() } catch (_: Exception) {}
                            decoder.releaseOutputBuffer(outIndex, false)
                        }

                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                    }
                }
            }

            flushGroup()
            return ExtractStatus(true, "OK", produced)

        } catch (e: Exception) {
            return ExtractStatus(false, "${e.javaClass.simpleName}: ${e.message}", produced)
        } finally {
            try { decoder?.stop() } catch (_: Exception) {}
            try { decoder?.release() } catch (_: Exception) {}
            try { extractor.release() } catch (_: Exception) {}
            try { pfd?.close() } catch (_: Exception) {}
        }
    }
}

/**
 * Proof “core” (sans expires_at) → on injecte expires_at dans le controller
 */
data class FrameProofCore(
    val session_id: String,
    val frame_index: Int,
    val timestamp_us: Long,
    val content_hash_hex: String,
    val proof_hash_hex: String,
    val repeat_count: Int
)
