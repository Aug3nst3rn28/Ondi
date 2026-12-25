package my.ondi.ui.receipt

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import my.ondi.R
import my.ondi.receipt.ReceiptPhoto
import my.ondi.ui.common.AppIcon
import my.ondi.ui.common.Window

@Composable
fun CameraCapture(onPhoto: (Bitmap) -> Unit, onGallery: () -> Unit, onError: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val executor = remember { ContextCompat.getMainExecutor(context) }
    val capture = remember { ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).build() }
    val view = remember { PreviewView(context) }
    var torch by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var control by remember { mutableStateOf<androidx.camera.core.CameraControl?>(null) }

    DisposableEffect(owner) {
        val future = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        var disposed = false
        future.addListener({
            if (disposed) return@addListener
            try {
                val p = future.get()
                provider = p
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
                p.unbindAll()
                control = p.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture).cameraControl
            } catch (_: Exception) {
                onError()
            }
        }, executor)
        onDispose { disposed = true; provider?.unbindAll() }
    }

    fun shoot() {
        busy = true
        // The screen may have been turned since the camera opened.
        view.display?.let { capture.targetRotation = it.rotation }
        capture.takePicture(executor, object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                val bitmap = image.use { it.upright() }
                busy = false
                onPhoto(bitmap)
            }

            override fun onError(exception: ImageCaptureException) {
                busy = false
                onError()
            }
        })
    }

    val buttons = @Composable {
        FilledIconButton(onClick = onGallery) { AppIcon(R.drawable.ic_image, stringResource(R.string.choose_from_gallery)) }
        FilledIconButton(onClick = ::shoot, enabled = !busy, modifier = Modifier.size(76.dp), shape = CircleShape) {
            AppIcon(R.drawable.ic_photo_camera, stringResource(R.string.take_photo), Modifier.size(32.dp))
        }
        FilledIconButton(onClick = { torch = !torch; control?.enableTorch(torch) }) {
            AppIcon(if (torch) R.drawable.ic_flash_on else R.drawable.ic_flash_off, stringResource(if (torch) R.string.light_off else R.string.light_on))
        }
    }
    val insets = Window.insets
    Box(modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
        // Along whichever edge is the short one, so the receipt gets the most room.
        if (Window.size.width > Window.size.height) {
            Column(
                Modifier.align(Alignment.CenterEnd).fillMaxHeight().background(Color.Black.copy(alpha = 0.5f))
                    .windowInsetsPadding(insets.only(WindowInsetsSides.End + WindowInsetsSides.Bottom)).padding(16.dp),
                verticalArrangement = Arrangement.SpaceEvenly, horizontalAlignment = Alignment.CenterHorizontally,
            ) { buttons() }
        } else {
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.5f))
                    .windowInsetsPadding(insets.only(WindowInsetsSides.Bottom)).padding(24.dp),
                horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically,
            ) { buttons() }
        }
    }
}

/** Sensor images arrive sideways, and at up to 200 MP on recent Galaxy phones, so rotate and shrink in one step. */
private fun ImageProxy.upright(): Bitmap {
    val src = toBitmap()
    val scale = minOf(1f, ReceiptPhoto.MAX_EDGE.toFloat() / maxOf(src.width, src.height))
    val m = Matrix().apply { postScale(scale, scale); postRotate(imageInfo.rotationDegrees.toFloat()) }
    return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
}
