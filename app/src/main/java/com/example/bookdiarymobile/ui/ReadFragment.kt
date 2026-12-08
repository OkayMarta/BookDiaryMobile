package com.example.bookdiarymobile.ui

import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import com.example.bookdiarymobile.R
import com.example.bookdiarymobile.data.ScreenType
import dagger.hilt.android.AndroidEntryPoint

/**
 * Фрагмент для відображення списку прочитаних книг.
 */
@AndroidEntryPoint
class ReadFragment : BaseBookListFragment<ReadViewModel>() {

    override val viewModel: ReadViewModel by viewModels()

    override val emptyStateTextRes: Int = R.string.empty_state_read

    override fun navigateToBookDetail(bookId: Int) {
        val navController = findNavController()
        if (navController.currentDestination?.id != R.id.readFragment) return
        val action = ReadFragmentDirections.actionReadFragmentToBookDetailFragment(bookId)
        navController.navigate(action)
    }

    override fun navigateToSortOptions() {
        val navController = findNavController()
        if (navController.currentDestination?.id != R.id.readFragment) return
        val action = ReadFragmentDirections.actionReadFragmentToSortOptionsFragment(
            currentSortOrder = viewModel.sortOrder.value,
            sourceScreen = ScreenType.READ
        )
        navController.navigate(action)
    }
}
