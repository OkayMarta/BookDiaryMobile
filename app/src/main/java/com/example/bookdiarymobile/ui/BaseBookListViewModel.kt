package com.example.bookdiarymobile.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.bookdiarymobile.data.Book
import com.example.bookdiarymobile.data.BookRepository
import com.example.bookdiarymobile.data.ScreenType
import com.example.bookdiarymobile.data.SortOrder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn

/**
 * Абстрактна базова ViewModel для екранів, що відображають списки книг (наприклад, [ReadFragment], [ToReadFragment]).
 *
 * Інкапсулює спільну логіку для керування станом сортування та повнотекстового пошуку,
 * що дозволяє уникнути дублювання коду в дочірніх класах ViewModel.
 *
 * @property repository Репозиторій для доступу до даних.
 */
abstract class BaseBookListViewModel(
    private val repository: BookRepository,
    private val savedStateHandle: SavedStateHandle
) : ViewModel() {

    protected abstract val screenType: ScreenType

    protected abstract val defaultSortOrder: SortOrder

    private val _sortOrder by lazy {
        val restored = savedStateHandle.get<String>(KEY_SORT_ORDER)?.let {
            runCatching { SortOrder.valueOf(it) }.getOrNull()
        }
        MutableStateFlow(restored ?: defaultSortOrder)
    }

    val sortOrder: StateFlow<SortOrder> by lazy { _sortOrder }

    private val _searchQuery = MutableStateFlow(savedStateHandle.get<String>(KEY_SEARCH_QUERY).orEmpty())

    val searchQuery: StateFlow<String> = _searchQuery

    @OptIn(ExperimentalCoroutinesApi::class)
    val books: StateFlow<List<Book>?> by lazy {
        combine(
            _sortOrder,
            _searchQuery
        ) { sort, query ->
            Pair(sort, query)
        }.flatMapLatest { (sort, query) ->
            repository.getFilteredAndSortedBooks(screenType, sort, query)
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = null
        )
    }

    fun applySortOrder(newOrder: SortOrder) {
        savedStateHandle[KEY_SORT_ORDER] = newOrder.name
        _sortOrder.value = newOrder
    }

    fun applySearchQuery(query: String) {
        savedStateHandle[KEY_SEARCH_QUERY] = query
        _searchQuery.value = query
    }

    companion object {
        private const val KEY_SORT_ORDER = "list_sort_order"
        private const val KEY_SEARCH_QUERY = "list_search_query"
    }
}