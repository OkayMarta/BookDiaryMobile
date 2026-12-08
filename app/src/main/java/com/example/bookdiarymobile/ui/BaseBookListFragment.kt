package com.example.bookdiarymobile.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import androidx.annotation.StringRes
import androidx.appcompat.widget.SearchView
import androidx.core.view.MenuProvider
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.fragment.app.setFragmentResultListener
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.bookdiarymobile.R
import com.example.bookdiarymobile.data.SortOrder
import com.example.bookdiarymobile.databinding.FragmentBookListBinding
import com.example.bookdiarymobile.utils.getSerializableCompat
import kotlinx.coroutines.launch

/**
 * Абстрактний базовий фрагмент для екранів, що відображають списки книг
 * ("Прочитані", "Хочу прочитати", "Улюблені").
 */
abstract class BaseBookListFragment<VM : BaseBookListViewModel> : Fragment() {

    private var _binding: FragmentBookListBinding? = null
    protected val binding get() = _binding!!

    protected abstract val viewModel: VM

    @get:StringRes
    protected abstract val emptyStateTextRes: Int

    protected open val hasFab: Boolean = true

    protected abstract fun navigateToBookDetail(bookId: Int)

    protected abstract fun navigateToSortOptions()

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentBookListBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val adapter = BookAdapter { clickedBook ->
            navigateToBookDetail(clickedBook.id)
        }

        binding.recyclerViewBooks.adapter = adapter
        if (hasFab) {
            val bottomPaddingPx = (88 * resources.displayMetrics.density).toInt()
            binding.recyclerViewBooks.updatePadding(bottom = bottomPaddingPx)
        }
        binding.textViewEmptyState.setText(emptyStateTextRes)

        setFragmentResultListener(SortOptionsFragment.REQUEST_KEY) { _, bundle ->
            val newSortOrder = bundle.getSerializableCompat<SortOrder>(SortOptionsFragment.RESULT_SORT_ORDER)
            newSortOrder?.let { viewModel.applySortOrder(it) }
        }

        setupMenu()

        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.books.collect { books ->
                    if (books == null) return@collect
                    val isEmpty = books.isEmpty()
                    binding.textViewEmptyState.isVisible = isEmpty
                    binding.recyclerViewBooks.isVisible = !isEmpty
                    adapter.submitList(books)
                }
            }
        }
    }

    private fun setupMenu() {
        requireActivity().addMenuProvider(object : MenuProvider {
            override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {
                menuInflater.inflate(R.menu.main_menu, menu)

                val searchItem = menu.findItem(R.id.action_search)
                val searchView = searchItem.actionView as SearchView

                val currentQuery = viewModel.searchQuery.value
                if (currentQuery.isNotEmpty()) {
                    searchItem.expandActionView()
                    searchView.setQuery(currentQuery, false)
                    searchView.clearFocus()
                }

                searchView.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
                    override fun onQueryTextSubmit(query: String?): Boolean = true
                    override fun onQueryTextChange(newText: String?): Boolean {
                        viewModel.applySearchQuery(newText.orEmpty())
                        return true
                    }
                })
            }

            override fun onMenuItemSelected(menuItem: MenuItem): Boolean {
                return if (menuItem.itemId == R.id.action_sort) {
                    navigateToSortOptions()
                    true
                } else {
                    false
                }
            }
        }, viewLifecycleOwner, Lifecycle.State.RESUMED)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
