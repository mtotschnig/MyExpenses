package org.totschnig.ocr

import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.os.BundleCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.google.android.material.snackbar.Snackbar
import com.squareup.picasso.Picasso
import com.theartofdev.edmodo.cropper.CropImage
import com.theartofdev.edmodo.cropper.CropImageView
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.totschnig.myexpenses.MyApplication
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.activity.BaseActivity
import org.totschnig.myexpenses.dialog.DialogViewBinding
import org.totschnig.myexpenses.feature.OcrHost
import org.totschnig.myexpenses.util.PictureDirHelper
import org.totschnig.ocr.databinding.ScanPreviewBinding

class ScanPreviewFragment : DialogViewBinding<ScanPreviewBinding>() {
    @Inject
    lateinit var picasso: Picasso
    private lateinit var viewModel: ScanPreviewViewModel
    private lateinit var scanUri: Uri

    private val cropLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { activityResult ->
        val cropResult = CropImage.getActivityResult(activityResult.data)
        when (activityResult.resultCode) {
            Activity.RESULT_OK if cropResult != null -> {
                val oldUri = scanUri
                scanUri = cropResult.uri
                (activity as? BaseActivity)?.baseViewModel?.cleanupOrigFile(oldUri)
                loadImage()
            }

            CropImage.CROP_IMAGE_ACTIVITY_RESULT_ERROR_CODE -> {
                cropResult?.error?.let {
                    (activity as? BaseActivity)?.processImageCaptureError(it)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scanUri = savedInstanceState?.let {
            BundleCompat.getParcelable(it, KEY_FILE, Uri::class.java)
        } ?: BundleCompat.getParcelable(requireArguments(), KEY_FILE, Uri::class.java)!!
        DaggerOcrComponent.builder()
            .appComponent((requireActivity().application as MyApplication).appComponent).build()
            .inject(this)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putParcelable(KEY_FILE, scanUri)
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        viewModel = ViewModelProvider(this)[ScanPreviewViewModel::class.java]
        viewModel.getResult().observe(this) { result ->
            (activity as? OcrHost)?.processOcrResult(result, scanUri)
            dismiss()
        }
        return initBuilder {
            ScanPreviewBinding.inflate(it)
        }
            .setCancelable(false)
            .setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(com.theartofdev.edmodo.cropper.R.string.crop_image_menu_crop, null)
            .setPositiveButton(R.string.button_scan, null)
            .create()
            .apply {
                setOnShowListener {
                    loadImage()
                    getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                        launchCrop()
                    }
                    getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = false
                        getButton(AlertDialog.BUTTON_NEUTRAL)?.isEnabled = false
                        showSnackBar(
                            getString(
                                R.string.ocr_recognition_info,
                                viewModel.getOcrInfo(requireContext())
                            ),
                            Snackbar.LENGTH_INDEFINITE,
                            null
                        )
                        activity?.let { viewModel.runTextRecognition(scanUri, it) }
                    }
                }
            }
    }

    private fun launchCrop() {
        val baseActivity = activity as? BaseActivity ?: return
        lifecycleScope.launch {
            val outputUri = withContext(Dispatchers.IO) {
                PictureDirHelper.getOutputMediaUri(
                    temp = true,
                    application = baseActivity.requireApplication(),
                    fileName = "SCAN_CROPPED"
                )
            }
            val intent = CropImage.activity(scanUri)
                .setAllowFlipping(false)
                .setOutputUri(outputUri)
                .setGuidelines(CropImageView.Guidelines.ON)
                .setInitialCropWindowPaddingRatio(0f)
                .getIntent(requireContext())
            cropLauncher.launch(intent)
        }
    }

    private fun loadImage() {
        scanUri.let {
            picasso.invalidate(it)
            val requestCreator = picasso.load(it)
            with(binding.imageView) {
                if (width > 0 || height > 0) {
                    requestCreator.resize(width, height).onlyScaleDown()
                }
                requestCreator.into(this)
            }
        }
    }

    fun handleData(intent: Intent?) {
        viewModel.handleData(intent)
    }

    companion object {
        const val KEY_FILE = "file"
        fun with(uri: Uri) = ScanPreviewFragment().apply {
            isCancelable = false
            arguments = Bundle().apply {
                putParcelable(KEY_FILE, uri)
            }
        }
    }
}
