package com.example.bookdiarymobile.ui

import android.Manifest
import android.app.Activity
import android.app.DatePickerDialog
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Toast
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
import com.yalantis.ucrop.UCrop
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Фрагмент для додавання нової книги або редагування існуючої.
 *
 * Цей екран є універсальним і адаптує свій вигляд та логіку залежно від
 * переданих навігаційних аргументів (`book_id`, `book_status`).
 * Він відповідає за:
 * - Відображення полів для введення даних про книгу.
 * - Завантаження та відображення даних існуючої книги для редагування.
 * - Взаємодію з галереєю та камерою для вибору обкладинки.
 * - Обрізку зображення за допомогою бібліотеки UCrop.
 * - Збереження даних (нових або оновлених) через [AddEditBookViewModel].
 * - Валідацію введених даних.
 */
@AndroidEntryPoint
class AddEditBookFragment : Fragment() {

    private var _binding: FragmentAddEditBookBinding? = null
    private val binding get() = _binding!!

    /** Навігаційні аргументи, що передаються з попереднього екрану. */
    private val navArgs: AddEditBookFragmentArgs by navArgs()
    /** ViewModel, що керує логікою та станом цього екрану. */
    private val viewModel: AddEditBookViewModel by viewModels()

    private var datePickerDialog: DatePickerDialog? = null

    /**
     * Перелічення для визначення дії, яку потрібно виконати після
     * отримання дозволів від користувача.
     */
    private enum class PendingAction { NONE, SELECT_FROM_GALLERY, TAKE_PHOTO }

    private var pendingAction: PendingAction
        get() = viewModel.pendingActionName?.let {
            runCatching { PendingAction.valueOf(it) }.getOrDefault(PendingAction.NONE)
        } ?: PendingAction.NONE
        set(value) {
            viewModel.pendingActionName = value.name
        }

    /**
     * ActivityResultLauncher для запиту дозволів (камера, доступ до сховища).
     * Після отримання результату, він перевіряє, чи надано дозвіл для
     * відкладеної дії (`pendingAction`), і виконує її.
     */
    private val requestPermissionsLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permissions ->
            val isGranted = when (pendingAction) {
                PendingAction.TAKE_PHOTO -> permissions[Manifest.permission.CAMERA] ?: false
                PendingAction.SELECT_FROM_GALLERY -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        permissions[Manifest.permission.READ_MEDIA_IMAGES] ?: false
                    } else {
                        permissions[Manifest.permission.READ_EXTERNAL_STORAGE] ?: false
                    }
                }
                else -> false
            }

            if (isGranted) {
                when (pendingAction) {
                    PendingAction.SELECT_FROM_GALLERY -> openGalleryLauncher.launch("image/*")
                    PendingAction.TAKE_PHOTO -> launchCamera()
                    else -> {}
                }
            } else {
                Toast.makeText(requireContext(), "Permissions are required to continue.", Toast.LENGTH_LONG).show()
            }
            pendingAction = PendingAction.NONE
        }

    /**
     * ActivityResultLauncher для вибору зображення з галереї.
     * Отриманий URI передається в UCrop для обрізки.
     */
    private val openGalleryLauncher =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            uri?.let { sourceUri ->
                launchUCrop(sourceUri)
            }
        }

    /**
     * ActivityResultLauncher для запуску камери.
     * Якщо фото зроблено успішно, його URI передається в UCrop для обрізки.
     */
    private val takePictureLauncher = registerForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success: Boolean ->
        if (success) {
            viewModel.cameraPhotoUri?.let { launchUCrop(it) }
                ?: run {
                    viewModel.cleanupCameraTempFile()
                    Toast.makeText(requireContext(), "Failed to capture image.", Toast.LENGTH_SHORT).show()
                }
        } else {
            viewModel.cleanupCameraTempFile()
            Toast.makeText(requireContext(), "Failed to capture image.", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * ActivityResultLauncher для отримання результату від UCrop.
     * Якщо обрізка успішна, оновлює `selectedImageUri` та відображає
     * нове зображення в `ImageView`.
     */
    private val cropImageLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        viewModel.cleanupCameraTempFile()
        if (result.resultCode == Activity.RESULT_OK) {
            val resultUri = result.data?.let { UCrop.getOutput(it) }
            resultUri?.let {
                viewModel.onCroppedImageSelected(it, it.path)
                _binding?.let { b -> Glide.with(this).load(it).into(b.imageViewAddCover) }
            }
        } else if (result.resultCode == UCrop.RESULT_ERROR) {
            val cropError = result.data?.let { UCrop.getError(it) }
            Toast.makeText(requireContext(), "Crop error: ${cropError?.message}", Toast.LENGTH_SHORT).show()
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

    /**
     * Ініціалізує випадаючий список (Spinner) для вибору жанру.
     */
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

    /**
     * Налаштовує обробники натискань для кнопок та полів вводу.
     */
    private fun setupClickListeners() {
        binding.editTextDateRead.setOnClickListener { showDatePickerDialog(binding.editTextDateRead) }
        binding.buttonAddFromGallery.setOnClickListener {
            pendingAction = PendingAction.SELECT_FROM_GALLERY
            checkAndRequestPermissions()
        }
        binding.buttonAddFromCamera.setOnClickListener {
            pendingAction = PendingAction.TAKE_PHOTO
            checkAndRequestPermissions()
        }
        binding.buttonSave.setOnClickListener { saveBook() }
    }

    /**
     * Відновлює дату та вибрану обкладинку зі стану ViewModel або встановлює
     * поточну дату за замовчуванням для нової прочитаної книги / переходу в "Прочитано".
     */
    private fun restoreOrInitTransientState() {
        val shouldSetDefaultDate = (navArgs.isTransitioningToRead || navArgs.bookStatus == "READ")
        if (shouldSetDefaultDate && viewModel.selectedDateInMillis == null) {
            viewModel.selectedDateInMillis = System.currentTimeMillis()
        }
        viewModel.selectedDateInMillis?.let { date ->
            binding.editTextDateRead.setText(formatDate(date))
        }
        viewModel.selectedImageUri?.let { uri ->
            Glide.with(this).load(uri).into(binding.imageViewAddCover)
        }
    }

    /**
     * Підписується на оновлення стану UI ([AddEditBookViewModel.uiState]),
     * стан збереження та одноразові події.
     */
    private fun observeUiState() {
        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.uiState.collect { book ->
                        val statusForVisibility = book?.status ?: navArgs.bookStatus?.let { BookStatus.valueOf(it) } ?: BookStatus.TO_READ
                        val isReadMode = (statusForVisibility == BookStatus.READ || navArgs.isTransitioningToRead)

                        // Адаптація UI залежно від статусу книги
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
                                    "Failed to save cover image. Please try again.",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                            AddEditBookEvent.BookNotLoaded -> {
                                Toast.makeText(
                                    requireContext(),
                                    "Book data is still loading. Please try again.",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Заповнює редаговані поля форми даними з об'єкта [com.example.bookdiarymobile.data.Book]
     * один раз на початку сесії редагування.
     */
    private fun populateForm(book: com.example.bookdiarymobile.data.Book) {
        val shouldSetDefaultDate = (navArgs.isTransitioningToRead || navArgs.bookStatus == "READ")

        binding.editTextTitle.setText(book.title)
        binding.editTextAuthor.setText(book.author)
        binding.editTextDescription.setText(book.description)

        if (!shouldSetDefaultDate && viewModel.selectedDateInMillis == null) {
            book.dateRead?.let { date ->
                viewModel.selectedDateInMillis = date
                binding.editTextDateRead.setText(formatDate(date))
            }
        }

        book.rating?.let { rating -> binding.ratingBarEdit.rating = rating.toFloat() }

        val genres = resources.getStringArray(R.array.book_genres)
        val genrePosition = genres.indexOf(book.genre)
        binding.spinnerGenre.setSelection(if (genrePosition >= 0) genrePosition else 0)
    }

    /**
     * Оновлює прев'ю обкладинки з пріоритетом для щойно вибраного зображення.
     */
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

    /**
     * Збирає дані з полів, валідує їх та викликає метод збереження у ViewModel.
     */
    private fun saveBook() {
        val title = binding.editTextTitle.text.toString().trim()
        val author = binding.editTextAuthor.text.toString().trim()
        val description = binding.editTextDescription.text.toString().trim()
        val ratingValue = binding.ratingBarEdit.rating.toInt()
        val selectedGenre = binding.spinnerGenre.selectedItem.toString()

        if (!validateInputs(title, author)) return

        val isBecomingRead = (viewModel.isCurrentBookRead() || navArgs.isTransitioningToRead)

        // Додаткова валідація для книг зі статусом "Прочитано"
        if (isBecomingRead) {
            if (viewModel.selectedDateInMillis == null) {
                Toast.makeText(context, "Please select a read date", Toast.LENGTH_SHORT).show()
                return
            }
            if (ratingValue == 0) {
                Toast.makeText(context, "Please provide a rating (1 to 5 stars)", Toast.LENGTH_SHORT).show()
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
        _binding = null // Запобігання витоку пам'яті
    }

    /**
     * Перевіряє наявність необхідних дозволів. Якщо вони є, виконує дію.
     * Якщо немає, запускає запит дозволів.
     */
    private fun checkAndRequestPermissions() {
        val permissionsToRequest = when (pendingAction) {
            PendingAction.TAKE_PHOTO -> listOf(Manifest.permission.CAMERA)
            PendingAction.SELECT_FROM_GALLERY -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                listOf(Manifest.permission.READ_MEDIA_IMAGES)
            } else {
                listOf(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
            else -> return
        }

        val permissionsGranted = permissionsToRequest.all {
            ContextCompat.checkSelfPermission(requireContext(), it) == PackageManager.PERMISSION_GRANTED
        }

        if (permissionsGranted) {
            when (pendingAction) {
                PendingAction.SELECT_FROM_GALLERY -> openGalleryLauncher.launch("image/*")
                PendingAction.TAKE_PHOTO -> launchCamera()
                else -> {}
            }
        } else {
            requestPermissionsLauncher.launch(permissionsToRequest.toTypedArray())
        }
    }

    /**
     * Створює тимчасовий файл для фото у фоновому потоці та безпечно запускає камеру.
     */
    private fun launchCamera() {
        val context = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val created = withContext(Dispatchers.IO) {
                createImageFileAndUri(context)
            }
            if (created == null) {
                Toast.makeText(requireContext(), "Failed to prepare camera file.", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val (file, uri) = created
            viewModel.cameraPhotoPath = file.absolutePath
            viewModel.cameraPhotoUri = uri
            try {
                takePictureLauncher.launch(uri)
            } catch (e: ActivityNotFoundException) {
                Log.e("AddEditBookFragment", "No camera app available", e)
                viewModel.cleanupCameraTempFile()
                Toast.makeText(requireContext(), "No camera app found on this device.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /**
     * Створює тимчасовий файл у зовнішньому сховищі та повертає пару (File, Uri).
     */
    private fun createImageFileAndUri(context: android.content.Context): Pair<File, Uri>? {
        return try {
            val timeStamp: String = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val storageDir: File = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: return null
            if (!storageDir.exists()) storageDir.mkdirs()
            val file = File.createTempFile("JPEG_${timeStamp}_", ".jpg", storageDir)
            val authority = "${context.packageName}.fileprovider"
            val uri = FileProvider.getUriForFile(context, authority, file)
            file to uri
        } catch (e: IOException) {
            Log.e("AddEditBookFragment", "Failed to create temp camera file", e)
            null
        } catch (e: IllegalArgumentException) {
            Log.e("AddEditBookFragment", "Failed to obtain FileProvider URI", e)
            null
        }
    }

    /**
     * Відображає діалогове вікно для вибору дати.
     * Після вибору дати оновлює `selectedDateInMillis` та відповідне поле вводу.
     * @param dateEditText Поле, в яке буде вставлена вибрана дата.
     */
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
                dateEditText.setText(formatDate(millis))
            },
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH),
            calendar.get(Calendar.DAY_OF_MONTH)
        )
        datePickerDialog?.show()
    }

    /**
     * Форматує час у мілісекундах у рядок дати формату "dd.MM.yyyy".
     * @param millis Час у мілісекундах.
     * @return Відформатований рядок з датою.
     */
    private fun formatDate(millis: Long): String {
        val formatter = SimpleDateFormat("dd.MM.yyyy", Locale.getDefault())
        return formatter.format(Date(millis))
    }

    /**
     * Запускає екран обрізки зображення (UCrop) з заданими параметрами.
     * @param sourceUri URI вихідного зображення.
     */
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
            .withAspectRatio(2f, 3f) // Співвідношення сторін для обкладинки
            .withMaxResultSize(450, 675) // Максимальний розмір зображення
            .getIntent(requireContext())
        cropImageLauncher.launch(uCropIntent)
    }

    /**
     * Перевіряє, чи заповнені обов'язкові поля.
     * @param title Назва книги.
     * @param author Автор книги.
     * @return `true`, якщо валідація пройшла успішно, інакше `false`.
     */
    private fun validateInputs(title: String, author: String): Boolean {
        if (title.isBlank()) {
            Toast.makeText(context, "Title cannot be empty", Toast.LENGTH_SHORT).show()
            return false
        }
        if (author.isBlank()) {
            Toast.makeText(context, "Author cannot be empty", Toast.LENGTH_SHORT).show()
            return false
        }
        if (binding.spinnerGenre.selectedItemPosition == 0) { // 0 - це "Select genre"
            Toast.makeText(context, R.string.validation_select_genre, Toast.LENGTH_SHORT).show()
            return false
        }
        return true
    }
}