package com.example.encoder

import android.content.ContentValues
import android.content.Context
import android.provider.MediaStore
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.*
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.*
import java.text.SimpleDateFormat
import java.util.*

class CameraController(
    private val context: Context,
    private val previewView: PreviewView,
    private val onUiUpdate: (String) -> Unit
) {

    private var cameraProvider: ProcessCameraProvider? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var activeRecording: Recording? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val extractor = Mp4ProofExtractor()
    private val api = SupabaseRestClient()
    private val sessionManager = SessionManager(context)

    private var continuousRecording = false

    private var runId: String = ""
    private var segmentIndex: Int = 0
    private var currentSegmentSessionId: String = ""

    private var segmentStopJob: Job? = null

    fun bindToLifecycle() {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            val provider = providerFuture.get()
            cameraProvider = provider

            val preview = Preview.Builder().build().apply {
                setSurfaceProvider(previewView.surfaceProvider)
            }

            val recorder = Recorder.Builder()
                .setQualitySelector(
                    QualitySelector.from(
                        Quality.HD,
                        FallbackStrategy.higherQualityOrLowerThan(Quality.HD)
                    )
                )
                .build()

            videoCapture = VideoCapture.withOutput(recorder)

            provider.unbindAll()
            provider.bindToLifecycle(
                context as LifecycleOwner,
                CameraSelector.DEFAULT_BACK_CAMERA,
                preview,
                videoCapture
            )

            onUiUpdate("Camera ready ✅")
        }, ContextCompat.getMainExecutor(context))
    }

    /** ✅ Start = mode dashcam (segments auto 120s) */
    fun startRecording() {
        if (continuousRecording) return
        continuousRecording = true

        runId = UUID.randomUUID().toString()
        segmentIndex = 0

        sessionManager.startRun(runId, Constants.TTL_MS)

        onUiUpdate("Dashcam mode ✅\nrunId=$runId\nSegmentation=${Constants.SEGMENT_DURATION_MS / 1000}s")

        startNextSegment()
    }

    /** ✅ Stop = stop current segment + stop loop */
    fun stopRecording() {
        continuousRecording = false
        segmentStopJob?.cancel()
        segmentStopJob = null

        try { activeRecording?.stop() } catch (_: Exception) {}
        activeRecording = null

        onUiUpdate("Stop demandé ✅\n(runId=$runId)")
    }

    fun shutdown() {
        continuousRecording = false
        segmentStopJob?.cancel()
        segmentStopJob = null

        try { activeRecording?.stop() } catch (_: Exception) {}
        activeRecording = null

        cameraProvider?.unbindAll()
        scope.cancel()
    }

    // -------------------------------
    // Segmentation core
    // -------------------------------
    private fun startNextSegment() {
        if (!continuousRecording) return

        val vc = videoCapture ?: run {
            onUiUpdate("❌ VideoCapture not ready")
            continuousRecording = false
            return
        }

        // ✅ 1 session_id par segment (aucun changement decodeur requis)
        currentSegmentSessionId = UUID.randomUUID().toString()
        val thisSegmentIndex = segmentIndex

        val fileName = "ENC_SEG_${thisSegmentIndex}_${System.currentTimeMillis()}.mp4"
        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "DCIM/EncoderProof")
        }

        val outputOptions = MediaStoreOutputOptions.Builder(
            context.contentResolver,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        )
            .setContentValues(contentValues)
            .build()

        activeRecording = vc.output
            .prepareRecording(context, outputOptions)
            .withAudioEnabled() // tu peux enlever si pas utile
            .start(ContextCompat.getMainExecutor(context)) { event ->
                when (event) {
                    is VideoRecordEvent.Start -> {
                        onUiUpdate(
                            "Recording segment ✅\n" +
                                    "segment=$thisSegmentIndex\n" +
                                    "session_id=$currentSegmentSessionId\n" +
                                    "runId=$runId"
                        )

                        // ✅ timer stop automatique à 120s
                        segmentStopJob?.cancel()
                        segmentStopJob = scope.launch {
                            delay(Constants.SEGMENT_DURATION_MS)
                            // stop segment courant -> déclenche Finalize
                            try { activeRecording?.stop() } catch (_: Exception) {}
                        }
                    }

                    is VideoRecordEvent.Finalize -> {
                        // stop timer
                        segmentStopJob?.cancel()
                        segmentStopJob = null

                        activeRecording = null

                        val uri = event.outputResults.outputUri
                        val segSid = currentSegmentSessionId

                        if (event.hasError() || uri == null) {
                            onUiUpdate("❌ Finalize error=${event.error}\nuri=$uri\nsegment=$thisSegmentIndex")
                            // si erreur : on tente quand même segment suivant si mode continu
                            if (continuousRecording) {
                                segmentIndex += 1
                                startNextSegment()
                            }
                            return@start
                        }

                        // ✅ lancer hash + upload en background, sans bloquer l’enregistrement suivant
                        scope.launch {
                            backgroundHashAndUpload(
                                segmentIndex = thisSegmentIndex,
                                sessionId = segSid,
                                videoUri = uri
                            )
                        }

                        // ✅ passer au segment suivant immédiatement
                        if (continuousRecording) {
                            segmentIndex += 1
                            startNextSegment()
                        } else {
                            onUiUpdate("Recording terminé ✅\nDernier segment=$thisSegmentIndex\nsession_id=$segSid")
                        }
                    }
                }
            }
    }

    private suspend fun backgroundHashAndUpload(
        segmentIndex: Int,
        sessionId: String,
        videoUri: android.net.Uri
    ) = withContext(Dispatchers.Default) {

        val expiresAtIso = isoUtcFromMs(sessionManager.getExpiresAtMs())

        // ✅ queue dédiée au segment
        val queueName = "proof_queue_seg_$sessionId"
        val localQueue = LocalQueue(context, queueName)
        val uploader = HashUploader(localQueue, api)

        var pushed = 0

        val status = extractor.extractAndStreamProofs(
            context = context,
            videoUri = videoUri,
            sessionId = sessionId,
            fps = Constants.HASH_FPS
        ) { core ->
            val proof = FrameProof(
                session_id = core.session_id,
                frame_index = core.frame_index,
                timestamp_us = core.timestamp_us,
                content_hash_hex = core.content_hash_hex,
                proof_hash_hex = core.proof_hash_hex,
                repeat_count = core.repeat_count,
                expires_at = expiresAtIso,
                hold = false,
                locked = false
            )

            localQueue.append(proof)
            pushed++

            // upload périodique pendant extraction
            if (pushed % Constants.UPLOAD_EVERY_N_PROOFS == 0) {
                scope.launch(Dispatchers.IO) { uploader.uploadPending() }
            }
        }

        // upload final
        val up = uploader.uploadPending()

        withContext(Dispatchers.Main) {
            onUiUpdate(
                (if (status.ok) "✅ Segment hashed" else "❌ Segment hash fail") + "\n" +
                        "segment=$segmentIndex\n" +
                        "session_id=$sessionId\n" +
                        "uri=$videoUri\n\n" +
                        "producedProofs=${status.producedProofs}\n" +
                        "extract=${status.message}\n" +
                        "queued=${localQueue.countLines()} uploadedOffset=${localQueue.getUploadedOffset()}\n" +
                        "final upload=${if (up.ok) "OK" else "FAIL"} ${up.message}"
            )
        }
    }

    private fun isoUtcFromMs(ms: Long): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(Date(ms))
    }
}
