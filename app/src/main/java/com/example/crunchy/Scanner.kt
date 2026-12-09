package com.example.crunchy

import android.hardware.camera2.CameraCharacteristics
import android.util.Size
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

private class Lens(val info: CameraInfo, val id: String, val focal: Float, var label: String = "")

private fun highRes() = ResolutionSelector.Builder()
    .setResolutionStrategy(
        ResolutionStrategy(Size(1920, 1080), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
    ).build()

/**
 * Náhled kamery + čtení EAN/UPC kódů.
 * Klepnutí = zaostřit, štípnutí = zoom, tlačítka = přepnutí objektivu (vč. ultraširokého) a zoom.
 */
@androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
@Composable
fun ScannerView(
    torch: Boolean,
    onTorchSupport: (Boolean) -> Unit,
    onCode: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnCode by rememberUpdatedState(onCode)
    val currentOnTorchSupport by rememberUpdatedState(onTorchSupport)

    val executor = remember { Executors.newSingleThreadExecutor() }
    val scanner = remember {
        BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                // V�echny form�ty: EAN/UPC, Code 128/39/93, ITF, Codabar, QR�
                .setBarcodeFormats(Barcode.FORMAT_ALL_FORMATS)
                .build()
        )
    }
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val preview = remember { Preview.Builder().setResolutionSelector(highRes()).build() }
    val analysis = remember {
        ImageAnalysis.Builder()
            .setResolutionSelector(highRes())
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
    }

    var provider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var lenses by remember { mutableStateOf<List<Lens>>(emptyList()) }
    var lensIdx by remember { mutableIntStateOf(-1) } // -1 = výchozí zadní kamera
    var camera by remember { mutableStateOf<Camera?>(null) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var zoomMin by remember { mutableFloatStateOf(1f) }
    var zoomMax by remember { mutableFloatStateOf(1f) }

    DisposableEffect(Unit) {
        preview.surfaceProvider = previewView.surfaceProvider
        analysis.setAnalyzer(executor) { proxy ->
            val media = proxy.image
            if (media == null) {
                proxy.close()
                return@setAnalyzer
            }
            val img = InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees)
            scanner.process(img)
                .addOnSuccessListener { list ->
                    list.firstNotNullOfOrNull { it.rawValue }?.let { currentOnCode(it) }
                }
                .addOnCompleteListener { proxy.close() }
        }
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            val p = future.get()
            val back = p.availableCameraInfos.filter { it.lensFacing == CameraSelector.LENS_FACING_BACK }
            val found = back.mapNotNull { info ->
                runCatching {
                    val c2 = Camera2CameraInfo.from(info)
                    val f = c2.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                        ?.minOrNull() ?: return@runCatching null
                    Lens(info, c2.cameraId, f)
                }.getOrNull()
            }.sortedBy { it.focal }
            val main = CameraSelector.DEFAULT_BACK_CAMERA.filter(back).firstOrNull()
                ?.let { Camera2CameraInfo.from(it).cameraId }
            val mainFocal = found.firstOrNull { it.id == main }?.focal ?: found.getOrNull(found.size / 2)?.focal ?: 1f
            found.forEach {
                val r = it.focal / mainFocal
                it.label = when {
                    r < 0.75f -> "Ultraširoký"
                    r > 1.5f -> "Tele"
                    else -> "Hlavní"
                }
            }
            lenses = found
            lensIdx = if (found.size > 1) found.indexOfFirst { it.id == main }.takeIf { it >= 0 } ?: 0 else -1
            provider = p
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            analysis.clearAnalyzer()
            runCatching { provider?.unbindAll() }
            scanner.close()
            executor.shutdown()
        }
    }

    // (Pře)vázání kamery podle vybraného objektivu.
    LaunchedEffect(provider, lensIdx) {
        val p = provider ?: return@LaunchedEffect
        val selector = lenses.getOrNull(lensIdx)?.let { lens ->
            CameraSelector.Builder()
                .requireLensFacing(CameraSelector.LENS_FACING_BACK)
                .addCameraFilter { list ->
                    list.filter { runCatching { Camera2CameraInfo.from(it).cameraId == lens.id }.getOrDefault(false) }
                }
                .build()
        } ?: CameraSelector.DEFAULT_BACK_CAMERA
        p.unbindAll()
        val cam = p.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
        camera = cam
        val zs = cam.cameraInfo.zoomState.value
        zoomMin = zs?.minZoomRatio ?: 1f
        zoomMax = zs?.maxZoomRatio ?: 1f
        zoom = zs?.zoomRatio ?: 1f
        currentOnTorchSupport(cam.cameraInfo.hasFlashUnit())
    }

    LaunchedEffect(camera, torch) {
        camera?.cameraControl?.enableTorch(torch)
    }

    fun setZoom(z: Float) {
        val v = z.coerceIn(zoomMin, zoomMax)
        zoom = v
        camera?.cameraControl?.setZoomRatio(v)
    }

    Box(modifier.clipToBounds()) {
        androidx.compose.ui.viewinterop.AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())

        // Gesta: klepnutí = zaostřit, štípnutí = zoom.
        Box(
            Modifier.fillMaxSize()
                .pointerInput(camera) {
                    detectTapGestures { pos ->
                        val c = camera ?: return@detectTapGestures
                        val pt = previewView.meteringPointFactory.createPoint(pos.x, pos.y)
                        c.cameraControl.startFocusAndMetering(
                            FocusMeteringAction.Builder(
                                pt, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
                            ).setAutoCancelDuration(3, TimeUnit.SECONDS).build()
                        )
                    }
                }
                .pointerInput(camera, zoomMin, zoomMax) {
                    detectTransformGestures { _, _, factor, _ -> setZoom(zoom * factor) }
                }
        )

        // Ovládání objektivu a zoomu.
        Column(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(8.dp)
                .clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.45f))
                .padding(horizontal = 8.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (lenses.size > 1) {
                    lenses.forEachIndexed { i, l ->
                        FilterChip(selected = i == lensIdx, onClick = { lensIdx = i }, label = { Text(l.label) })
                    }
                } else if (zoomMin < 0.95f) {
                    // Jedna logická kamera: ultraširoký objektiv je dostupný přes zoom pod 1×.
                    FilterChip(
                        selected = zoom < 0.95f, onClick = { setZoom(zoomMin) },
                        label = { Text("Ultraširoký") },
                    )
                    FilterChip(selected = zoom >= 0.95f, onClick = { setZoom(1f) }, label = { Text("Hlavní") })
                }
                Text(
                    String.format(Locale.US, "%.1f×", zoom), color = Color.White,
                    modifier = Modifier.weight(1f).padding(start = 4.dp),
                )
            }
            if (zoomMax > zoomMin) {
                Slider(value = zoom.coerceIn(zoomMin, zoomMax), onValueChange = { setZoom(it) }, valueRange = zoomMin..zoomMax)
            }
        }
    }
}
