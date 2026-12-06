package com.scanbeforeyoubuy.ui.qr

import android.Manifest
import android.content.pm.PackageManager
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.scanbeforeyoubuy.domain.extractMint
import com.scanbeforeyoubuy.ui.theme.Paper
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@Composable
internal fun QrScanScreen(
    onBack: () -> Unit,
    onMint: (String) -> Unit,
) {
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
    }
    LaunchedEffect(Unit) {
        if (!granted) launcher.launch(Manifest.permission.CAMERA)
    }
    Column(modifier = Modifier.fillMaxSize()) {
        TextButton(onClick = onBack, modifier = Modifier.padding(8.dp)) { Text("Back") }
        if (!granted) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Camera access", style = MaterialTheme.typography.headlineMedium)
                Text("The camera is only used to read a QR code on this phone. Nothing is uploaded.")
                Button(onClick = { launcher.launch(Manifest.permission.CAMERA) }) {
                    Text("Allow camera")
                }
            }
        } else {
            CameraScan(onMint = onMint)
        }
    }
}

@Composable
private fun CameraScan(onMint: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val delivered = remember { AtomicBoolean(false) }
    var status by remember { mutableStateOf("Point the camera at a token QR code.") }
    val executor = remember { Executors.newSingleThreadExecutor() }
    val providerRef = remember { java.util.concurrent.atomic.AtomicReference<ProcessCameraProvider?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            providerRef.get()?.unbindAll()
            executor.shutdown()
        }
    }
    val previewView = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }
    LaunchedEffect(lifecycleOwner) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            val provider = future.get()
            providerRef.set(provider)
            val preview = Preview.Builder().build().also {
                it.surfaceProvider = previewView.surfaceProvider
            }
            val analysis = ImageAnalysis.Builder()
                .setTargetResolution(Size(1280, 720))
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analysis.setAnalyzer(executor) { image ->
                val text = decodeQr(image)
                image.close()
                if (text != null && delivered.compareAndSet(false, true)) {
                    scope.launch {
                        val mint = extractMint(text)
                        if (mint == null) {
                            status = "That QR code is not a Solana mint."
                            delivered.set(false)
                        } else {
                            onMint(mint)
                        }
                    }
                }
            }
            val selector = when {
                provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> CameraSelector.DEFAULT_BACK_CAMERA
                provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) -> CameraSelector.DEFAULT_FRONT_CAMERA
                else -> null
            }
            provider.unbindAll()
            if (selector == null) {
                status = "This device has no camera Scan Before You Buy can open."
            } else {
                provider.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
            }
        }, ContextCompat.getMainExecutor(context))
    }
    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        Text(
            text = status,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(20.dp),
            color = Paper,
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

private fun decodeQr(image: ImageProxy): String? {
    val plane = image.planes.firstOrNull() ?: return null
    val width = image.width
    val height = image.height
    val buffer = plane.buffer
    val rowStride = plane.rowStride
    val pixelStride = plane.pixelStride
    val luma = ByteArray(width * height)
    if (pixelStride == 1 && rowStride == width) {
        val available = minOf(buffer.remaining(), luma.size)
        buffer.get(luma, 0, available)
    } else {
        var offset = 0
        for (row in 0 until height) {
            for (col in 0 until width) {
                luma[offset++] = buffer.get(row * rowStride + col * pixelStride)
            }
        }
    }
    val (rotated, outWidth, outHeight) = rotateLuma(luma, width, height, image.imageInfo.rotationDegrees)
    val source = PlanarYUVLuminanceSource(rotated, outWidth, outHeight, 0, 0, outWidth, outHeight, false)
    val bitmap = BinaryBitmap(HybridBinarizer(source))
    val reader = MultiFormatReader().apply {
        setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE)))
    }
    return try {
        reader.decodeWithState(bitmap).text
    } catch (_: NotFoundException) {
        null
    } catch (_: Exception) {
        null
    } finally {
        reader.reset()
    }
}

private fun rotateLuma(data: ByteArray, width: Int, height: Int, degrees: Int): Triple<ByteArray, Int, Int> {
    val turn = ((degrees % 360) + 360) % 360
    if (turn == 0) return Triple(data, width, height)
    if (turn == 180) {
        val out = ByteArray(data.size)
        for (index in data.indices) out[data.size - 1 - index] = data[index]
        return Triple(out, width, height)
    }
    val out = ByteArray(data.size)
    val newWidth = height
    for (y in 0 until height) {
        for (x in 0 until width) {
            val source = y * width + x
            val newX: Int
            val newY: Int
            if (turn == 90) {
                newX = height - 1 - y
                newY = x
            } else {
                newX = y
                newY = width - 1 - x
            }
            out[newY * newWidth + newX] = data[source]
        }
    }
    return Triple(out, newWidth, width)
}
