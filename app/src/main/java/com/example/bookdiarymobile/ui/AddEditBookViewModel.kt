package com.example.bookdiarymobile.ui

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.bookdiarymobile.data.Book
import com.example.bookdiarymobile.data.BookRepository
import com.example.bookdiarymobile.data.BookStatus
import com.example.bookdiarymobile.utils.CoverPathResolver
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import javax.inject.Inject

sealed interface AddEditBookEvent {
    data object SaveSuccess : AddEditBookEvent
    data object CoverSaveFailed : AddEditBookEvent
    data object BookNotLoaded : AddEditBookEvent
}

/**
 * ViewModel для екрану додавання/редагування книги ([AddEditBookFragment]).
 *
 * Відповідає за:
 * - Отримання навігаційних аргументів (`book_id`, `book_status`) через [SavedStateHandle].
 * - Завантаження даних існуючої книги для режиму редагування.
 * - Збереження нової або оновленої книги в [BookRepository].
 * - Керування станом UI через [StateFlow].
 *
 * @param repository Репозиторій для доступу до даних книг.
 * @param savedStateHandle Об'єкт, що надається Hilt для доступу до навігаційних аргументів
 *                         та збереження стану ViewModel.
 */
@HiltViewModel
class AddEditBookViewModel @Inject constructor(
    private val repository: BookRepository,
    private val savedStateHandle: SavedStateHandle,
    @ApplicationContext private val appContext: Context
) : ViewModel() {

    /** Ідентифікатор книги для редагування. -1, якщо створюється нова книга. */
    private val bookId: Int = savedStateHandle.get<Int>("book_id") ?: -1

    /** Статус для нової книги, переданий з попереднього екрану. */
    private val bookStatusForNew: BookStatus? = savedStateHandle.get<String>("book_status")?.let { BookStatus.valueOf(it) }

    /** Прапорець, що вказує, чи книга переноситься зі статусу "Хочу прочитати" у "Прочитано". */
    private val isTransitioningToRead: Boolean = savedStateHandle.get<Boolean>("is_transitioning_to_read") ?: false

    private val _uiState = MutableStateFlow<Book?>(null)
    val uiState = _uiState.asStateFlow()

    private val _isSaving = MutableStateFlow(false)
    val isSaving = _isSaving.asStateFlow()

    private val _events = Channel<AddEditBookEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    var selectedImageUri: Uri?
        get() = savedStateHandle.get<String>(KEY_SELECTED_IMAGE_URI)?.let { Uri.parse(it) }
        set(value) {
            savedStateHandle[KEY_SELECTED_IMAGE_URI] = value?.toString()
        }

    var selectedDateInMillis: Long?
        get() = savedStateHandle.get<Long>(KEY_SELECTED_DATE_MILLIS)
        set(value) {
            savedStateHandle[KEY_SELECTED_DATE_MILLIS] = value
        }

    var cameraPhotoUri: Uri?
        get() = savedStateHandle.get<String>(KEY_CAMERA_PHOTO_URI)?.let { Uri.parse(it) }
        set(value) {
            savedStateHandle[KEY_CAMERA_PHOTO_URI] = value?.toString()
        }

    var cameraPhotoPath: String?
        get() = savedStateHandle.get<String>(KEY_CAMERA_PHOTO_PATH)
        set(value) {
            savedStateHandle[KEY_CAMERA_PHOTO_PATH] = value
        }

    var croppedCachePath: String?
        get() = savedStateHandle.get<String>(KEY_CROPPED_CACHE_PATH)
        set(value) {
            savedStateHandle[KEY_CROPPED_CACHE_PATH] = value
        }

    var pendingActionName: String?
        get() = savedStateHandle.get<String>(KEY_PENDING_ACTION)
        set(value) {
            savedStateHandle[KEY_PENDING_ACTION] = value
        }

    var hasPopulatedForm: Boolean
        get() = savedStateHandle.get<Boolean>(KEY_HAS_POPULATED_FORM) ?: false
        set(value) {
            savedStateHandle[KEY_HAS_POPULATED_FORM] = value
        }

    init {
        if (bookId != -1) {
            viewModelScope.launch {
                repository.getBookById(bookId).collect { existingBook ->
                    _uiState.value = existingBook
                }
            }
        }
    }

    fun onCroppedImageSelected(uri: Uri, cacheFilePath: String?) {
        val previousCachePath = croppedCachePath
        if (previousCachePath != null && previousCachePath != cacheFilePath) {
            deleteFileAsync(previousCachePath)
        }
        selectedImageUri = uri
        croppedCachePath = cacheFilePath
    }

    fun cleanupCameraTempFile() {
        val path = cameraPhotoPath
        cameraPhotoPath = null
        cameraPhotoUri = null
        if (path != null) {
            deleteFileAsync(path)
        }
    }

    private fun deleteFileAsync(path: String) {
        viewModelScope.launch(Dispatchers.IO) {
            deleteFileSafely(path)
        }
    }

    private fun deleteFileSafely(path: String) {
        try {
            val file = File(path)
            if (file.exists()) {
                file.delete()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to delete file: $path", e)
        }
    }

    /**
     * Універсальна функція для збереження книги (створення або оновлення).
     * Виконує копіювання обкладинки та видалення тимчасових/старих файлів у фоновому потоці
     * і надсилає подію [AddEditBookEvent.SaveSuccess] лише після завершення запису в БД.
     */
    fun saveBook(
        title: String,
        author: String,
        description: String,
        dateRead: Long?,
        rating: Int?,
        genre: String
    ) {
        if (_isSaving.value) return
        _isSaving.value = true

        viewModelScope.launch {
            try {
                val existingBook = if (bookId != -1) {
                    uiState.value ?: run {
                        _events.send(AddEditBookEvent.BookNotLoaded)
                        return@launch
                    }
                } else {
                    null
                }

                val pendingUri = selectedImageUri
                val newCoverPath = if (pendingUri != null) {
                    val copiedPath = withContext(Dispatchers.IO) {
                        copyImageToInternalStorage(pendingUri)
                    }
                    if (copiedPath == null) {
                        _events.send(AddEditBookEvent.CoverSaveFailed)
                        return@launch
                    }
                    copiedPath
                } else {
                    existingBook?.coverImagePath
                }

                if (existingBook == null) {
                    val finalStatus = bookStatusForNew ?: BookStatus.TO_READ
                    val newBook = Book(
                        title = title,
                        author = author,
                        genre = genre,
                        description = description,
                        coverImagePath = newCoverPath,
                        status = finalStatus,
                        dateAdded = System.currentTimeMillis(),
                        dateRead = if (finalStatus == BookStatus.READ) dateRead else null,
                        rating = if (finalStatus == BookStatus.READ) rating else null,
                        isFavorite = false
                    )
                    repository.addBook(newBook)
                } else {
                    val finalStatus = if (isTransitioningToRead) BookStatus.READ else existingBook.status
                    val updatedBook = existingBook.copy(
                        title = title,
                        author = author,
                        genre = genre,
                        description = description,
                        coverImagePath = newCoverPath,
                        status = finalStatus,
                        dateRead = if (finalStatus == BookStatus.READ) dateRead else null,
                        rating = if (finalStatus == BookStatus.READ) rating else null
                    )
                    repository.updateBook(updatedBook)

                    // Видаляємо старий файл обкладинки лише ПІСЛЯ успішного оновлення в БД
                    if (newCoverPath != null && newCoverPath != existingBook.coverImagePath) {
                        existingBook.coverImagePath?.let { oldPath ->
                            withContext(Dispatchers.IO) {
                                CoverPathResolver.resolve(appContext, oldPath)?.let { oldFile ->
                                    deleteFileSafely(oldFile.absolutePath)
                                }
                            }
                        }
                    }
                }

                // Очищаємо тимчасові файли камери та uCrop після успішного збереження
                val tempCropPath = croppedCachePath
                val tempCamPath = cameraPhotoPath
                croppedCachePath = null
                cameraPhotoPath = null
                cameraPhotoUri = null
                withContext(Dispatchers.IO) {
                    tempCropPath?.let { deleteFileSafely(it) }
                    tempCamPath?.let { deleteFileSafely(it) }
                }

                _events.send(AddEditBookEvent.SaveSuccess)
            } finally {
                _isSaving.value = false
            }
        }
    }

    private fun copyImageToInternalStorage(uri: Uri): String? {
        return try {
            val inputStream = appContext.contentResolver.openInputStream(uri) ?: return null
            val coversDir = CoverPathResolver.getCoversDir(appContext)
            if (!coversDir.exists()) coversDir.mkdirs()
            val fileName = "${UUID.randomUUID()}.jpg"
            val file = File(coversDir, fileName)
            inputStream.use { input ->
                FileOutputStream(file).use { output ->
                    input.copyTo(output)
                }
            }
            CoverPathResolver.toRelativePath(fileName)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to copy cover image to internal storage", e)
            null
        }
    }

    override fun onCleared() {
        super.onCleared()
        val tempCropPath = croppedCachePath
        val tempCamPath = cameraPhotoPath
        if (tempCropPath != null || tempCamPath != null) {
            CoroutineScope(Dispatchers.IO).launch {
                tempCropPath?.let { deleteFileSafely(it) }
                tempCamPath?.let { deleteFileSafely(it) }
            }
        }
    }

    /**
     * Допоміжна функція, яка перевіряє, чи повинна поточна книга
     * (нова або та, що редагується) відображатися з полями для статусу "Прочитано".
     *
     * @return `true`, якщо статус книги `READ`, інакше `false`.
     */
    fun isCurrentBookRead(): Boolean {
        if (bookId != -1) {
            return uiState.value?.status == BookStatus.READ
        }
        return bookStatusForNew == BookStatus.READ
    }

    companion object {
        private const val TAG = "AddEditBookViewModel"
        private const val KEY_SELECTED_IMAGE_URI = "selected_image_uri"
        private const val KEY_SELECTED_DATE_MILLIS = "selected_date_millis"
        private const val KEY_CAMERA_PHOTO_URI = "camera_photo_uri"
        private const val KEY_CAMERA_PHOTO_PATH = "camera_photo_path"
        private const val KEY_CROPPED_CACHE_PATH = "cropped_cache_path"
        private const val KEY_PENDING_ACTION = "pending_action"
        private const val KEY_HAS_POPULATED_FORM = "has_populated_form"
    }
}