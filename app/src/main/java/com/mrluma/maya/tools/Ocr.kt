package com.mrluma.maya.tools

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** On-device ML Kit OCR (Latin script). For Bengali/Hindi text use the AI vision "Read text" action. */
suspend fun runOcr(bmp: Bitmap): String = suspendCancellableCoroutine { c ->
    TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).process(InputImage.fromBitmap(bmp, 0))
        .addOnSuccessListener { if (c.isActive) c.resume(it.text) }
        .addOnFailureListener { if (c.isActive) c.resume("") }
}
