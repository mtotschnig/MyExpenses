package org.totschnig.ocr

import android.app.Activity
import android.content.ContentResolver
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.Keep
import androidx.exifinterface.media.ExifInterface
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.theartofdev.edmodo.cropper.CropImage
import com.theartofdev.edmodo.cropper.CropImageView
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.totschnig.myexpenses.activity.BaseActivity
import org.totschnig.myexpenses.feature.OcrFeature
import org.totschnig.myexpenses.preference.PrefKey
import org.totschnig.myexpenses.util.PictureDirHelper
import org.totschnig.myexpenses.util.io.FileCopyUtils

const val FRAGMENT_TAG = "SCAN_PREVIEW"
const val CROP_IMAGE_REQUEST_KEY = "CropImageRequest"
const val PICK_IMAGE_REQUEST_KEY = "PickImageRequest"

private const val JPEG_QUALITY = 95
private const val ROTATE_90 = 90f
private const val ROTATE_180 = 180f
private const val ROTATE_270 = 270f

private val EXIF_TRANSFORMS = mapOf(
    ExifInterface.ORIENTATION_FLIP_HORIZONTAL to (0f to true),
    ExifInterface.ORIENTATION_ROTATE_180 to (ROTATE_180 to false),
    ExifInterface.ORIENTATION_FLIP_VERTICAL to (ROTATE_180 to true),
    ExifInterface.ORIENTATION_TRANSPOSE to (ROTATE_90 to true),
    ExifInterface.ORIENTATION_ROTATE_90 to (ROTATE_90 to false),
    ExifInterface.ORIENTATION_TRANSVERSE to (ROTATE_270 to true),
    ExifInterface.ORIENTATION_ROTATE_270 to (ROTATE_270 to false)
)

data class CropCaptureBinding(
    val cropLauncher: ActivityResultLauncher<Intent>,
    val pickLauncher: ActivityResultLauncher<Intent>,
    val onException: (Exception) -> Unit
)

@Keep
abstract class OcrFeature : OcrFeature {
    protected val cropBindings = HashMap<BaseActivity, CropCaptureBinding>()

    override fun showPreview(scanUri: Uri, fragmentManager: FragmentManager) {
        ScanPreviewFragment.with(scanUri).show(fragmentManager, FRAGMENT_TAG)
    }

    override fun registerCaptureLaunchers(
        activity: BaseActivity,
        onResult: (Uri) -> Unit,
        onException: (Exception) -> Unit,
        onCancel: (() -> Unit)?
    ) {
        val contract = ActivityResultContracts.StartActivityForResult()
        val cropLauncher = activity.activityResultRegistry.register(
            CROP_IMAGE_REQUEST_KEY,
            contract
        ) { activityResult ->
            val cropResult = CropImage.getActivityResult(activityResult.data)
            when (activityResult.resultCode) {
                Activity.RESULT_OK if cropResult != null -> {
                    activity.baseViewModel.cleanupOrigFile(cropResult.originalUri)
                    onResult(cropResult.uri)
                }

                CropImage.CROP_IMAGE_ACTIVITY_RESULT_ERROR_CODE -> onException(cropResult.error)

                Activity.RESULT_CANCELED -> onCancel?.invoke()
            }
        }

        val pickLauncher = activity.activityResultRegistry.register(
            PICK_IMAGE_REQUEST_KEY,
            contract
        ) { activityResult ->
            val pendingCaptureUri = activity.ocrViewModel.pendingCaptureUri
            activity.ocrViewModel.pendingCaptureUri = null
            when (activityResult.resultCode) {
                Activity.RESULT_OK -> {
                    val pickedUri = if (pendingCaptureUri != null) {
                        CropImage.getPickImageResultUri(
                            activity,
                            activityResult.data,
                            pendingCaptureUri
                        )
                    } else {
                        activityResult.data?.data
                    }
                    if (pickedUri == null) {
                        onException(IllegalStateException("Could not determine captured image URI"))
                        return@register
                    }
                    activity.lifecycleScope.launch {
                        try {
                            val resultUri = withContext(Dispatchers.IO) {
                                prepareDirectCaptureUri(activity, pickedUri, pendingCaptureUri)
                            }
                            onResult(resultUri)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                            onException(e)
                        }
                    }
                }

                Activity.RESULT_CANCELED -> {
                    pendingCaptureUri?.let { activity.baseViewModel.cleanupOrigFile(it) }
                    onCancel?.invoke()
                }
            }
        }

        cropBindings[activity] = CropCaptureBinding(cropLauncher, pickLauncher, onException)

        activity.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) {
                cropBindings.remove(activity)
            }
        })
    }

    override fun startCapture(
        activity: BaseActivity,
        fileName: String,
        withCrop: Boolean
    ) {
        startFallbackCapture(activity, fileName, withCrop)
    }

    fun startFallbackCapture(
        activity: BaseActivity,
        fileName: String,
        withCrop: Boolean = true
    ) {
        val binding = cropBindings[activity] ?: return
        activity.lifecycleScope.launch {
            val cameraChooser = activity.prefHandler.getBoolean(PrefKey.CAMERA_CHOOSER, false)
            val cameraPackage =
                activity.prefHandler.getString(PrefKey.CAMERA_APP)?.takeIf { it.isNotEmpty() }
            if (withCrop) {
                val uris = withContext(Dispatchers.IO) {
                    PictureDirHelper.getOutputMediaUri(
                        temp = true,
                        application = activity.requireApplication(),
                        fileName = fileName
                    ) to PictureDirHelper.getOutputMediaUri(
                        temp = true,
                        application = activity.requireApplication(),
                        fileName = "${fileName}_CROPPED"
                    )
                }
                val intent = CropImage.activity()
                    .setCameraOnly(!cameraChooser)
                    .setCameraPackage(cameraPackage)
                    .setAllowFlipping(false)
                    .setCaptureImageOutputUri(uris.first)
                    .setOutputUri(uris.second)
                    .setGuidelines(CropImageView.Guidelines.ON)
                    .setInitialCropWindowPaddingRatio(0f)
                    .getIntent(activity)

                binding.cropLauncher.launch(intent)
            } else {
                val captureOutputUri = withContext(Dispatchers.IO) {
                    PictureDirHelper.getOutputMediaUri(
                        temp = true,
                        application = activity.requireApplication(),
                        fileName = fileName
                    )
                }
                activity.ocrViewModel.pendingCaptureUri = captureOutputUri
                val intent = if (cameraChooser) {
                    CropImage.getPickImageChooserIntent(activity, captureOutputUri, cameraPackage)
                } else {
                    CropImage.getCameraIntent(activity, captureOutputUri, cameraPackage)
                }
                try {
                    binding.pickLauncher.launch(intent)
                } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                    activity.ocrViewModel.pendingCaptureUri = null
                    activity.baseViewModel.cleanupOrigFile(captureOutputUri)
                    binding.onException(e)
                }
            }
        }
    }

    private fun prepareDirectCaptureUri(
        activity: BaseActivity,
        pickedUri: Uri,
        pendingCaptureUri: Uri?
    ): Uri {
        val contentResolver = activity.contentResolver
        val targetUri = pendingCaptureUri ?: PictureDirHelper.getOutputMediaUri(
            temp = true,
            application = activity.requireApplication(),
            fileName = "SCAN"
        )
        val matrix = exifOrientationMatrix(readExifOrientation(contentResolver, pickedUri))
        if (isJpeg(contentResolver, pickedUri) && matrix == null) {
            if (pickedUri != pendingCaptureUri) {
                FileCopyUtils.copy(contentResolver, pickedUri, targetUri)
            }
            return targetUri
        }
        reencodeAsJpeg(contentResolver, pickedUri, targetUri, matrix)
        return targetUri
    }

    private fun isJpeg(contentResolver: ContentResolver, uri: Uri): Boolean {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, options)
        }
        return options.outMimeType == "image/jpeg"
    }

    private fun readExifOrientation(contentResolver: ContentResolver, uri: Uri): Int =
        runCatching {
            contentResolver.openInputStream(uri)?.use { input ->
                ExifInterface(input).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL

    private fun reencodeAsJpeg(
        contentResolver: ContentResolver,
        sourceUri: Uri,
        targetUri: Uri,
        matrix: Matrix?
    ) {
        val decoded = contentResolver.openInputStream(sourceUri)?.use { input ->
            BitmapFactory.decodeStream(input)
        } ?: throw IOException("Could not decode image $sourceUri")

        val transformed = if (matrix != null) {
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true).also {
                if (it !== decoded) decoded.recycle()
            }
        } else {
            decoded
        }

        try {
            val saved = contentResolver.openOutputStream(targetUri)?.use { output ->
                transformed.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, output)
            } == true
            if (!saved) {
                throw IOException("Failed to save image to $targetUri")
            }
        } finally {
            transformed.recycle()
        }
    }

    private fun exifOrientationMatrix(orientation: Int): Matrix? =
        EXIF_TRANSFORMS[orientation]?.let { (rotation, flipHorizontal) ->
            Matrix().apply {
                if (rotation != 0f) setRotate(rotation)
                if (flipHorizontal) postScale(-1f, 1f)
            }
        }
}
