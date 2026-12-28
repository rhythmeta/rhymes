package org.rhythmeta.rhymes

import android.Manifest
import android.os.SystemClock
import android.graphics.ImageDecoder
import androidx.camera.view.CameraController
import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.util.concurrent.Executors
import kotlinx.coroutines.*
import ui.feice.mochi.list.*
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.ImageView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import ui.feice.mochi.anim.MochiSprings
import ui.feice.mochi.basic.*
import ui.feice.mochi.effect.content.MochiBlurCrossfade
import ui.feice.mochi.effect.content.MochiBlurTransition
import ui.feice.mochi.theme.MochiTheme

@Composable
internal fun ScannerPage(active: Boolean, preview: (Uri) -> Unit, openImport: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var cameraCode by remember(active) { mutableStateOf<String?>(null) }
    var imageCode by remember(active) { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val permission = Manifest.permission.CAMERA
    var granted by remember(active) { mutableStateOf(context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val source = ImageDecoder.createSource(context.contentResolver, uri)
                    val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        decoder.setTargetSampleSize((maxOf(info.size.width, info.size.height) / 1600).coerceAtLeast(1))
                    }
                    val pixels = IntArray(bitmap.width * bitmap.height)
                    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                    readSgwCode(RGBLuminanceSource(bitmap.width, bitmap.height, pixels))
                } catch (_: Exception) { null }
            }
            if (result == null) preview(uri) else imageCode = result
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        if (granted && active) {
            val camera = remember(context) { LifecycleCameraController(context) }
            DisposableEffect(camera, owner) {
                val executor = Executors.newSingleThreadExecutor()
                camera.setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
                var lastScan = 0L
                var lastSeen = 0L
                camera.setImageAnalysisAnalyzer(executor) { frame ->
                    try {
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastScan < 700L) return@setImageAnalysisAnalyzer
                        lastScan = now
                        val plane = frame.planes.first()
                        val bytes = ByteArray(plane.buffer.remaining())
                        plane.buffer.get(bytes)
                        val source = PlanarYUVLuminanceSource(bytes, plane.rowStride, frame.height,
                            0, 0, frame.width, frame.height, false)
                        val found = readSgwCode(source)
                        if (found != null) lastSeen = now
                        if (found != null || now - lastSeen > 1500L) {
                            scope.launch { cameraCode = found }
                        }
                    } finally { frame.close() }
                }
                camera.bindToLifecycle(owner)
                onDispose {
                    camera.clearImageAnalysisAnalyzer()
                    camera.unbind()
                    executor.shutdown()
                }
            }
            AndroidView(factory = {
                PreviewView(it).apply {
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    controller = camera
                }
            }, modifier = Modifier.fillMaxSize())
        } else if (!granted) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Symbol("camera", Color.White, 48)
                Text("实时扫描需要相机权限", color = Color.White)
                MochiButton({ request.launch(permission) }) { Text("允许使用相机") }
            }
        }
        Row(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(16.dp)) {
            MochiBarIconButton({
                pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }) { Symbol("images", label = "选择照片") }
        }
        val code = imageCode ?: cameraCode
        Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
            .padding(bottom = 108.dp, start = 16.dp, end = 16.dp)) {
            MochiBlurCrossfade(
                targetState = code,
                direction = 1,
                contentAlignment = Alignment.BottomCenter,
                transition = remember {
                    MochiBlurTransition(
                        blur = 4.dp, scale = 0.8f, slide = 0.65f, exitScale = 0.94f,
                        enter = MochiSprings.bouncy(510, extraBounce = 0.16, visibilityThreshold = 0.001f),
                        exit = MochiSprings.smooth(260),
                    )
                },
            ) { detected ->
                if (detected == null) return@MochiBlurCrossfade
                MochiListSection {
                    MochiListRow("SGWCMAID 码", subtitle = "点击导入 maimai 国服成绩",
                        leading = { Symbol("qr-code") }, chevron = true, enabled = detected == code,
                        onClick = {
                            imageCode = null
                            cameraCode = null
                            openImport(detected)
                        },
                        trailing = if (imageCode != null) ({
                            MochiIconButton(onClick = { imageCode = null }) { Symbol("x", label = "关闭") }
                        }) else null)
                }
            }
        }
    }
}

@Composable
internal fun PhotoPreview(uri: Uri?, close: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { ImageView(it) }, modifier = Modifier.fillMaxSize(),
            update = { it.setImageURI(uri) })
        MochiBarIconButton(close, Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(16.dp)) {
            Symbol("x", label = "关闭照片")
        }
        Text("仅预览 · 成绩识别尚未接入", modifier = Modifier.align(Alignment.BottomCenter)
            .navigationBarsPadding().padding(bottom = 24.dp), color = Color.White,
            style = MochiTheme.textStyles.footnote)
    }
}

private fun readSgwCode(source: LuminanceSource): String? {
    val value = try {
        QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source))).text
    } catch (_: ReaderException) { return null }
    return SgwcmaidDeepLink.extractCode(value)
}
