package com.example.bookdiarymobile.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.bookdiarymobile.data.Book
import com.example.bookdiarymobile.data.BookRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface BookDetailEvent {
    data object BookDeleted : BookDetailEvent
}

/**
 * ViewModel для екрану деталей книги ([BookDetailFragment]).
 *
 * Відповідає за:
 * - Отримання `book_id` з навігаційних аргументів через [SavedStateHandle].
 * - Завантаження та надання даних конкретної книги для UI через [StateFlow].
 * - Обробку дій користувача, таких як видалення книги або додавання її до улюблених.
 *
 * @param repository Репозиторій для доступу до даних книг.
 * @param savedStateHandle Об'єкт, що надається Hilt для доступу до навігаційних аргументів.
 */
@HiltViewModel
class BookDetailViewModel @Inject constructor(
    private val repository: BookRepository,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    /** Ідентифікатор книги, отриманий з навігаційних аргументів. */
    private val bookId: Int = savedStateHandle.get<Int>("book_id") ?: -1

    private val _events = Channel<BookDetailEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    private var isDeleting = false

    val book: StateFlow<Book?> = if (bookId != -1) {
        repository.getBookById(bookId)
    } else {
        flowOf(null)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = null
    )

    /**
     * Асинхронно видаляє поточну книгу з репозиторію та сповіщає UI після завершення.
     */
    fun deleteBook() {
        if (isDeleting) return
        val currentBook = book.value ?: return
        isDeleting = true
        viewModelScope.launch {
            try {
                repository.deleteBook(currentBook)
                _events.send(BookDetailEvent.BookDeleted)
            } finally {
                isDeleting = false
            }
        }
    }

    /**
     * Асинхронно перемикає статус "Улюблене" для поточної книги.
     */
    fun toggleFavoriteStatus() {
        val currentBook = book.value ?: return
        viewModelScope.launch {
            val updatedBook = currentBook.copy(
                isFavorite = !currentBook.isFavorite
            )
            repository.updateBook(updatedBook)
        }
    }
}