package com.example.bookdiarymobile.ui

import android.Manifest
import android.app.Activity
import android.app.DatePickerDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.AppCompatEditText
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import com.bumptech.glide.Glide
import com.example.bookdiarymobile.R
import com.example.bookdiarymobile.data.BookStatus
import com.example.bookdiarymobile.databinding.FragmentAddEditBookBinding
import com.example.bookdiarymobile.utils.CoverPathResolver
import com.example.bookdiarymobile.utils.DateFormatter
import com.yalantis.ucrop.UCrop
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.Calendar
import java.util.UUID

/**
 * Фрагмент для додавання нової книги або редагування існуючої.
 */
@AndroidEntryPoint
class AddEditBookFragment : Fragment() {

    private var _binding: FragmentAddEditBookBinding? = null
    private val binding get() = _binding!!

    private val navArgs: AddEditBookFragmentArgs by navArgs()
    private val viewModel: AddEditBookViewModel by viewModels()

    private var datePickerDialog: DatePickerDialog? = null

    /**
     * Запит дозволу виключно на камеру (галерея використовує системний Photo Picker без дозволів).
     */
    private val requestCameraPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
            if (isGranted) {
                launchCamera()
            } else {
                Toast.makeText(
                    requireContext(),
                    R.string.permission_camera_required,
                    Toast.LENGTH_LONG
                ).show()
            }
        }

    /**
     * Системний Photo Picker для вибору зображення обкладинки без дозволів на сховище.
     */
    private val pickMediaLauncher =
        registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
            uri?.let { sourceUri ->
                launchUCrop(sourceUri)
            }
        }

    private val takePictureLauncher = registerForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success: Boolean ->
        if (success) {
            viewModel.cameraPhotoUri?.let { launchUCrop(it) }
                ?: run {
                    viewModel.cleanupCameraTempFile()
                    Toast.makeText(requireContext(), R.string.error_capture_image, Toast.LENGTH_SHORT).show()
                }
        } else {
            viewModel.cleanupCameraTempFile()
            Toast.makeText(requireContext(), R.string.error_capture_image, Toast.LENGTH_SHORT).show()
        }
    }

    private val cropImageLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            viewModel.cleanupCameraTempFile()
            if (result.resultCode == Activity.RESULT_OK) {
                val resultUri = result.data?.let { UCrop.getOutput(it) }
                resultUri?.let {
                    viewModel.onCroppedImageSelected(it, it.path)
                    _binding?.let { b -> Glide.with(this).load(it).into(b.imageViewAddCover) }
                }
            } else if (result.resultCode == UCrop.RESULT_ERROR) {
                val cropError = result.data?.let { UCrop.getError(it) }
                Toast.makeText(
                    requireContext(),
                    getString(R.string.error_crop_image, cropError?.message.orEmpty()),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentAddEditBookBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupSpinner()
        setupClickListeners()
        restoreOrInitTransientState()
        observeUiState()
    }

    private fun setupSpinner() {
        ArrayAdapter.createFromResource(
            requireContext(),
            R.array.book_genres,
            android.R.layout.simple_spinner_item
        ).also { adapter ->
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            binding.spinnerGenre.adapter = adapter
        }
    }

    private fun setupClickListeners() {
        binding.editTextDateRead.setOnClickListener { showDatePickerDialog(binding.editTextDateRead) }
        binding.buttonAddFromGallery.setOnClickListener {
            pickMediaLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }
        binding.buttonAddFromCamera.setOnClickListener {
            checkCameraPermissionAndLaunch()
        }
        binding.buttonSave.setOnClickListener { saveBook() }
    }

    private fun restoreOrInitTransientState() {
        val shouldSetDefaultDate = (navArgs.isTransitioningToRead || navArgs.bookStatus == BookStatus.READ.name)
        if (shouldSetDefaultDate && viewModel.selectedDateInMillis == null) {
            viewModel.selectedDateInMillis = System.currentTimeMillis()
        }
        viewModel.selectedDateInMillis?.let { date ->
            binding.editTextDateRead.setText(DateFormatter.formatDisplayDate(date))
        }
        viewModel.selectedImageUri?.let { uri ->
            Glide.with(this).load(uri).into(binding.imageViewAddCover)
        }
    }

    private fun observeUiState() {
        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.uiState.collect { book ->
                        val statusForVisibility = book?.status
                            ?: navArgs.bookStatus?.let { BookStatus.valueOf(it) }
                            ?: BookStatus.TO_READ
                        val isReadMode = (statusForVisibility == BookStatus.READ || navArgs.isTransitioningToRead)

                        binding.labelDateRead.isVisible = isReadMode
                        binding.editTextDateRead.isVisible = isReadMode
                        binding.labelRatingEdit.isVisible = isReadMode
                        binding.ratingBarEdit.isVisible = isReadMode

                        if (book != null && !viewModel.hasPopulatedForm) {
                            populateForm(book)
                            viewModel.hasPopulatedForm = true
                        }
                        updateCoverPreview(book?.coverImagePath)
                    }
                }
                launch {
                    viewModel.isSaving.collect { saving ->
                        binding.buttonSave.isEnabled = !saving
                    }
                }
                launch {
                    viewModel.events.collect { event ->
                        when (event) {
                            AddEditBookEvent.SaveSuccess -> {
                                if (findNavController().currentDestination?.id == R.id.addEditBookFragment) {
                                    findNavController().navigateUp()
                                }
                            }
                            AddEditBookEvent.CoverSaveFailed -> {
                                Toast.makeText(
                                    requireContext(),
                                    R.string.error_save_cover,
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                            AddEditBookEvent.BookNotLoaded -> {
                                Toast.makeText(
                                    requireContext(),
                                    R.string.error_book_still_loading,
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    }
                }
            }
        }
    }

    private fun populateForm(book: com.example.bookdiarymobile.data.Book) {
        val shouldSetDefaultDate = (navArgs.isTransitioningToRead || navArgs.bookStatus == BookStatus.READ.name)

        binding.editTextTitle.setText(book.title)
        binding.editTextAuthor.setText(book.author)
        binding.editTextDescription.setText(book.description)

        if (!shouldSetDefaultDate && viewModel.selectedDateInMillis == null) {
            book.dateRead?.let { date ->
                viewModel.selectedDateInMillis = date
                binding.editTextDateRead.setText(DateFormatter.formatDisplayDate(date))
            }
        }

        book.rating?.let { rating -> binding.ratingBarEdit.rating = rating.toFloat() }

        val genres = resources.getStringArray(R.array.book_genres)
        val genrePosition = genres.indexOf(book.genre)
        binding.spinnerGenre.setSelection(if (genrePosition >= 0) genrePosition else 0)
    }

    private fun updateCoverPreview(existingCoverPath: String?) {
        val selectedUri = viewModel.selectedImageUri
        val resolvedExistingFile = CoverPathResolver.resolve(requireContext(), existingCoverPath)
        when {
            selectedUri != null -> {
                Glide.with(this@AddEditBookFragment).load(selectedUri).into(binding.imageViewAddCover)
            }
            resolvedExistingFile != null -> {
                Glide.with(this@AddEditBookFragment)
                    .load(resolvedExistingFile)
                    .placeholder(R.drawable.placeholder_cover_sharp)
                    .error(R.drawable.placeholder_cover_sharp)
                    .fallback(R.drawable.placeholder_cover_sharp)
                    .into(binding.imageViewAddCover)
            }
            else -> {
                Glide.with(this@AddEditBookFragment).clear(binding.imageViewAddCover)
                binding.imageViewAddCover.setImageResource(R.drawable.placeholder_cover_sharp)
            }
        }
    }

    private fun saveBook() {
        val title = binding.editTextTitle.text.toString().trim()
        val author = binding.editTextAuthor.text.toString().trim()
        val description = binding.editTextDescription.text.toString().trim()
        val ratingValue = binding.ratingBarEdit.rating.toInt()
        val selectedGenre = binding.spinnerGenre.selectedItem.toString()

        if (!validateInputs(title, author)) return

        val isBecomingRead = (viewModel.isCurrentBookRead() || navArgs.isTransitioningToRead)

        if (isBecomingRead) {
            if (viewModel.selectedDateInMillis == null) {
                Toast.makeText(context, R.string.validation_select_read_date, Toast.LENGTH_SHORT).show()
                return
            }
            if (ratingValue == 0) {
                Toast.makeText(context, R.string.validation_select_rating, Toast.LENGTH_SHORT).show()
                return
            }
        }

        viewModel.saveBook(
            title = title,
            author = author,
            description = description,
            dateRead = if (isBecomingRead) viewModel.selectedDateInMillis else null,
            rating = if (isBecomingRead) ratingValue else null,
            genre = selectedGenre
        )
    }

    override fun onDestroyView() {
        super.onDestroyView()
        datePickerDialog?.dismiss()
        datePickerDialog = null
        _binding = null
    }

    private fun checkCameraPermissionAndLaunch() {
        val isGranted = ContextCompat.checkSelfPermission(
            requireContext(),
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED

        if (isGranted) {
            launchCamera()
        } else {
            requestCameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun launchCamera() {
        val context = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val created = withContext(Dispatchers.IO) {
                createImageFileAndUri(context)
            }
            if (created == null) {
                Toast.makeText(requireContext(), R.string.error_prepare_camera_file, Toast.LENGTH_SHORT).show()
                return@launch
            }
            val (file, uri) = created
            viewModel.cameraPhotoPath = file.absolutePath
            viewModel.cameraPhotoUri = uri
            try {
                takePictureLauncher.launch(uri)
            } catch (e: ActivityNotFoundException) {
                Log.e(TAG, "No camera app available", e)
                viewModel.cleanupCameraTempFile()
                Toast.makeText(requireContext(), R.string.error_no_camera_app, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun createImageFileAndUri(context: Context): Pair<File, Uri>? {
        return try {
            val timeStamp = DateFormatter.formatCameraTimestamp()
            val storageDir: File = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: return null
            if (!storageDir.exists()) storageDir.mkdirs()
            val file = File.createTempFile("JPEG_${timeStamp}_", ".jpg", storageDir)
            val authority = "${context.packageName}.fileprovider"
            val uri = FileProvider.getUriForFile(context, authority, file)
            file to uri
        } catch (e: IOException) {
            Log.e(TAG, "Failed to create temp camera file", e)
            null
        } catch (e: IllegalArgumentException) {
            Log.e(TAG, "Failed to obtain FileProvider URI", e)
            null
        }
    }

    private fun showDatePickerDialog(dateEditText: AppCompatEditText) {
        val calendar = Calendar.getInstance()
        viewModel.selectedDateInMillis?.let {
            calendar.timeInMillis = it
        }

        datePickerDialog?.dismiss()
        datePickerDialog = DatePickerDialog(
            requireContext(),
            R.style.App_DatePickerDialogTheme,
            { _, year, month, dayOfMonth ->
                val selectedCalendar = Calendar.getInstance().apply {
                    set(year, month, dayOfMonth)
                }
                val millis = selectedCalendar.timeInMillis
                viewModel.selectedDateInMillis = millis
                dateEditText.setText(DateFormatter.formatDisplayDate(millis))
            },
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH),
            calendar.get(Calendar.DAY_OF_MONTH)
        )
        datePickerDialog?.show()
    }

    private fun launchUCrop(sourceUri: Uri) {
        val destinationFileName = "${UUID.randomUUID()}.jpg"
        val destinationUri = Uri.fromFile(File(requireContext().cacheDir, destinationFileName))
        val options = UCrop.Options().apply {
            val backgroundColor = ContextCompat.getColor(requireContext(), R.color.background_dark)
            val textColor = ContextCompat.getColor(requireContext(), R.color.text_primary)
            val accentColor = ContextCompat.getColor(requireContext(), R.color.text_primary)
            setStatusBarColor(backgroundColor)
            setToolbarColor(backgroundColor)
            setRootViewBackgroundColor(backgroundColor)
            setActiveControlsWidgetColor(accentColor)
            setToolbarWidgetColor(textColor)
            setHideBottomControls(false)
            setFreeStyleCropEnabled(false)
        }
        val uCropIntent = UCrop.of(sourceUri, destinationUri)
            .withOptions(options)
            .withAspectRatio(2f, 3f)
            .withMaxResultSize(450, 675)
            .getIntent(requireContext())
        cropImageLauncher.launch(uCropIntent)
    }

    private fun validateInputs(title: String, author: String): Boolean {
        if (title.isBlank()) {
            Toast.makeText(context, R.string.validation_empty_title, Toast.LENGTH_SHORT).show()
            return false
        }
        if (author.isBlank()) {
            Toast.makeText(context, R.string.validation_empty_author, Toast.LENGTH_SHORT).show()
            return false
        }
        if (binding.spinnerGenre.selectedItemPosition == 0) {
            Toast.makeText(context, R.string.validation_select_genre, Toast.LENGTH_SHORT).show()
            return false
        }
        return true
    }

    companion object {
        private const val TAG = "AddEditBookFragment"
    }
}
