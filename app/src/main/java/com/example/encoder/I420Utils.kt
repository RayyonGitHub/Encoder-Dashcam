package com.example.encoder

import android.graphics.Rect
import android.media.Image
import java.nio.ByteBuffer

object I420Utils {
    fun imageToI420(image: Image): ByteArray {
        val crop: Rect = image.cropRect
        val width = crop.width()
        val height = crop.height()

        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        val ySize = width * height
        val uvW = width / 2
        val uvH = height / 2
        val uvSize = uvW * uvH

        val out = ByteArray(ySize + uvSize + uvSize)

        copyPlaneLuma(yPlane.buffer, yPlane.rowStride, yPlane.pixelStride, crop, width, height, out, 0)
        copyPlaneChroma(uPlane.buffer, uPlane.rowStride, uPlane.pixelStride, crop, uvW, uvH, out, ySize)
        copyPlaneChroma(vPlane.buffer, vPlane.rowStride, vPlane.pixelStride, crop, uvW, uvH, out, ySize + uvSize)

        return out
    }

    private fun copyPlaneLuma(
        buffer: ByteBuffer,
        rowStride: Int,
        pixelStride: Int,
        crop: Rect,
        planeWidth: Int,
        planeHeight: Int,
        out: ByteArray,
        outOffset: Int
    ) {
        val buf = buffer.duplicate()
        val bytesPerRow = (planeWidth - 1) * pixelStride + 1
        val row = ByteArray(bytesPerRow)

        var outIndex = outOffset
        val startX = crop.left
        val startY = crop.top

        for (r in 0 until planeHeight) {
            val rowStart = (startY + r) * rowStride + startX * pixelStride
            if (rowStart < 0 || rowStart >= buf.limit()) break

            buf.position(rowStart)
            val canRead = minOf(bytesPerRow, buf.remaining())
            if (canRead > 0) buf.get(row, 0, canRead)
            if (canRead < bytesPerRow) for (i in canRead until bytesPerRow) row[i] = 0

            for (c in 0 until planeWidth) out[outIndex++] = row[c * pixelStride]
        }
    }

    private fun copyPlaneChroma(
        buffer: ByteBuffer,
        rowStride: Int,
        pixelStride: Int,
        crop: Rect,
        outPlaneWidth: Int,
        outPlaneHeight: Int,
        out: ByteArray,
        outOffset: Int
    ) {
        val buf = buffer.duplicate()
        val bytesPerRow = (outPlaneWidth - 1) * pixelStride + 1
        val row = ByteArray(bytesPerRow)

        var outIndex = outOffset
        val startX = crop.left / 2
        val startY = crop.top / 2

        for (r in 0 until outPlaneHeight) {
            val rowStart = (startY + r) * rowStride + startX * pixelStride
            if (rowStart < 0 || rowStart >= buf.limit()) break

            buf.position(rowStart)
            val canRead = minOf(bytesPerRow, buf.remaining())
            if (canRead > 0) buf.get(row, 0, canRead)
            if (canRead < bytesPerRow) for (i in canRead until bytesPerRow) row[i] = 0

            for (c in 0 until outPlaneWidth) out[outIndex++] = row[c * pixelStride]
        }
    }
}
