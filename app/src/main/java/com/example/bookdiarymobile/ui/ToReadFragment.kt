package com.example.bookdiarymobile.ui

import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import com.example.bookdiarymobile.R
import com.example.bookdiarymobile.data.ScreenType
import dagger.hilt.android.AndroidEntryPoint

/**
 * Фрагмент для відображення списку книг, запланованих до прочитання ("Хочу прочитати").
 */
@AndroidEntryPoint
class ToReadFragment : BaseBookListFragment<ToReadViewModel>() {

    override val viewModel: ToReadViewModel by viewModels()

    override val emptyStateTextRes: Int = R.string.empty_state_to_read

    override fun navigateToBookDetail(bookId: Int) {
        val navController = findNavController()
        if (navController.currentDestination?.id != R.id.toReadFragment) return
        val action = ToReadFragmentDirections.actionToReadFragmentToBookDetailFragment(bookId)
        navController.navigate(action)
    }

    override fun navigateToSortOptions() {
        val navController = findNavController()
        if (navController.currentDestination?.id != R.id.toReadFragment) return
        val action = ToReadFragmentDirections.actionToReadFragmentToSortOptionsFragment(
            currentSortOrder = viewModel.sortOrder.value,
            sourceScreen = ScreenType.TO_READ
        )
        navController.navigate(action)
    }
}
