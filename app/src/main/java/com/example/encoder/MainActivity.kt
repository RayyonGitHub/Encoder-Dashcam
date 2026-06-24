package com.example.encoder

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.example.encoder.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var controller: CameraController

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            if (ok) startCamera() else finish()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // ✅ évite DOZE pendant recording (réduit le risque stop automatique)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        controller = CameraController(
            context = this,
            previewView = binding.previewView
        ) { status ->
            binding.tvDebug.text = status
        }

        binding.btnStart.setOnClickListener { controller.startRecording() }
        binding.btnStop.setOnClickListener { controller.stopRecording() }

        ensureCameraPermission()
    }

    private fun ensureCameraPermission() {
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        if (granted) startCamera() else permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    private fun startCamera() {
        controller.bindToLifecycle()
        binding.tvDebug.text =
            "Ready ✅\n" +
                    "Start => segmentation auto ${Constants.SEGMENT_DURATION_MS / 1000}s"
    }

    override fun onDestroy() {
        super.onDestroy()
        controller.shutdown()
    }
}
