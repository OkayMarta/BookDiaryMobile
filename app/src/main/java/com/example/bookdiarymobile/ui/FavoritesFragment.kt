package com.example.bookdiarymobile.ui

import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import com.example.bookdiarymobile.R
import com.example.bookdiarymobile.data.ScreenType
import dagger.hilt.android.AndroidEntryPoint

/**
 * Фрагмент для відображення списку улюблених книг.
 */
@AndroidEntryPoint
class FavoritesFragment : BaseBookListFragment<FavoritesViewModel>() {

    override val viewModel: FavoritesViewModel by viewModels()

    override val emptyStateTextRes: Int = R.string.empty_state_favorites

    override val hasFab: Boolean = false

    override fun navigateToBookDetail(bookId: Int) {
        val navController = findNavController()
        if (navController.currentDestination?.id != R.id.favoritesFragment) return
        val action = FavoritesFragmentDirections.actionFavoritesFragmentToBookDetailFragment(bookId)
        navController.navigate(action)
    }

    override fun navigateToSortOptions() {
        val navController = findNavController()
        if (navController.currentDestination?.id != R.id.favoritesFragment) return
        val action = FavoritesFragmentDirections.actionFavoritesFragmentToSortOptionsFragment(
            currentSortOrder = viewModel.sortOrder.value,
            sourceScreen = ScreenType.FAVORITES
        )
        navController.navigate(action)
    }
}
