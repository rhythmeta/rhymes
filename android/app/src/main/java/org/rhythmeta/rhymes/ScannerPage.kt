package org.rhythmeta.rhymes

import android.Manifest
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
import ui.feice.mochi.basic.*
import ui.feice.mochi.theme.MochiTheme

@Composable
internal fun ScannerPage(active: Boolean, preview: (Uri) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val permission = Manifest.permission.CAMERA
    var granted by remember(active) { mutableStateOf(context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(preview) }
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        if (granted && active) {
            val camera = remember(context) {
                LifecycleCameraController(context).apply { setEnabledUseCases(0) }
            }
            DisposableEffect(camera, owner) {
                camera.bindToLifecycle(owner)
                onDispose { camera.unbind() }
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
        Text("仅预览 · 成绩识别尚未接入", modifier = Modifier.align(Alignment.BottomCenter)
            .navigationBarsPadding().padding(bottom = 108.dp), color = Color.White,
            style = MochiTheme.textStyles.footnote)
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
