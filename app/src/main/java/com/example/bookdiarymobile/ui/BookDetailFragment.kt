package com.example.bookdiarymobile.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.bumptech.glide.Glide
import com.example.bookdiarymobile.R
import com.example.bookdiarymobile.data.BookStatus
import com.example.bookdiarymobile.databinding.FragmentBookDetailBinding
import com.example.bookdiarymobile.utils.CoverPathResolver
import com.example.bookdiarymobile.utils.DateFormatter
import com.example.bookdiarymobile.utils.RatingIconMapper
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Фрагмент для перегляду детальної інформації про книгу.
 *
 * Цей екран отримує `book_id` через навігаційні аргументи та підписується на
 * [BookDetailViewModel] для отримання та відображення повних даних про книгу.
 * Інтерфейс адаптується залежно від статусу книги ([BookStatus.READ] чи [BookStatus.TO_READ]).
 * Надає користувачеві можливість редагувати, видаляти, додавати книгу в улюблені
 * або переносити її у статус "Прочитано".
 */
@AndroidEntryPoint
class BookDetailFragment : Fragment() {

    private var _binding: FragmentBookDetailBinding? = null
    private val binding get() = _binding!!

    /** ViewModel, що керує логікою та станом цього екрану. */
    private val viewModel: BookDetailViewModel by viewModels()

    private var deleteDialog: AlertDialog? = null

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentBookDetailBinding.inflate(inflater, container, false)
        return binding.root
    }

    /**
     * Налаштовує спостереження за даними книги з ViewModel та ініціалізує обробники
     * натискань на кнопки.
     */
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.book.collectLatest { book ->
                        if (book == null) return@collectLatest

                        updateToolbarTitle(book.title)
                        populateBookDetails(book)
                    }
                }
                launch {
                    viewModel.events.collect { event ->
                        when (event) {
                            BookDetailEvent.BookDeleted -> {
                                if (findNavController().currentDestination?.id == R.id.bookDetailFragment) {
                                    findNavController().popBackStack()
                                }
                            }
                        }
                    }
                }
            }
        }
        setupClickListeners()
    }

    /**
     * Оновлює заголовок у кастомному Toolbar'і головної активності.
     * Обрізає довгі назви для кращого відображення.
     * @param title Назва книги.
     */
    private fun updateToolbarTitle(title: String) {
        (activity as? MainActivity)?.setToolbarTitle(title)
    }

    /**
     * Заповнює всі елементи UI даними з об'єкта [com.example.bookdiarymobile.data.Book].
     * @param book Об'єкт книги, дані якої потрібно відобразити.
     */
    private fun populateBookDetails(book: com.example.bookdiarymobile.data.Book) {
        binding.detailTextTitle.text = book.title
        binding.detailTextAuthor.text = book.author
        binding.detailTextGenre.text = book.genre

        binding.detailTextDescription.text = book.description
        binding.detailTextDescription.isVisible = book.description.isNotBlank()

        // Адаптація UI залежно від статусу книги
        if (book.status == BookStatus.READ) {
            setupReadStatusUI(book)
        } else { // TO_READ
            setupToReadStatusUI(book)
        }

        // Завантаження обкладинки
        loadCoverImage(book.coverImagePath)
    }

    /**
     * Налаштовує видимість та вміст елементів для книги зі статусом "Прочитано".
     */
    private fun setupReadStatusUI(book: com.example.bookdiarymobile.data.Book) {
        binding.buttonFavorite.isVisible = true
        binding.buttonMoveToRead.isVisible = false

        val starIconRes = book.rating?.let { RatingIconMapper.getStarIconRes(it) }
        val hasValidRating = book.rating != null && starIconRes != null
        binding.labelRating.isVisible = hasValidRating
        binding.iconRatingStar.isVisible = hasValidRating
        binding.detailTextRating.isVisible = hasValidRating
        if (hasValidRating) {
            binding.detailTextRating.text = book.rating.toString()
            binding.iconRatingStar.setImageResource(starIconRes!!)
        }

        binding.detailTextDate.isVisible = book.dateRead != null
        book.dateRead?.let {
            binding.detailTextDate.text = DateFormatter.formatDisplayDate(it)
        }

        updateFavoriteButtonState(book.isFavorite)
    }

    /**
     * Налаштовує видимість та вміст елементів для книги зі статусом "Хочу прочитати".
     */
    private fun setupToReadStatusUI(book: com.example.bookdiarymobile.data.Book) {
        binding.buttonFavorite.isVisible = false
        binding.labelRating.isVisible = false
        binding.iconRatingStar.isVisible = false
        binding.detailTextRating.isVisible = false
        binding.buttonMoveToRead.isVisible = true
        binding.detailTextDate.isVisible = true
        binding.detailTextDate.text = getString(R.string.added_on_date, DateFormatter.formatDisplayDate(book.dateAdded))
    }

    /**
     * Оновлює візуальний стан кнопки "Улюблене" (колір іконки).
     * @param isFavorite `true`, якщо книга є улюбленою.
     */
    private fun updateFavoriteButtonState(isFavorite: Boolean) {
        binding.buttonFavorite.isSelected = isFavorite
        val tint = if (isFavorite) ContextCompat.getColor(requireContext(), R.color.text_primary) else ContextCompat.getColor(requireContext(), R.color.text_secondary)
        binding.buttonFavorite.setColorFilter(tint)
    }

    /**
     * Завантажує зображення обкладинки за допомогою Glide.
     * @param coverPath Шлях до файлу обкладинки або null.
     */
    private fun loadCoverImage(coverPath: String?) {
        val coverFile = CoverPathResolver.resolve(requireContext(), coverPath)
        if (coverFile != null) {
            Glide.with(this@BookDetailFragment)
                .load(coverFile)
                .placeholder(R.drawable.placeholder_cover_sharp)
                .error(R.drawable.placeholder_cover_sharp)
                .fallback(R.drawable.placeholder_cover_sharp)
                .into(binding.detailImageCover)
        } else {
            Glide.with(this@BookDetailFragment).clear(binding.detailImageCover)
            binding.detailImageCover.setImageResource(R.drawable.placeholder_cover_sharp)
        }
    }

    /**
     * Налаштовує обробники натискань для всіх кнопок на екрані.
     */
    private fun setupClickListeners() {
        binding.buttonFavorite.setOnClickListener { viewModel.toggleFavoriteStatus() }
        binding.buttonDelete.setOnClickListener {
            if (viewModel.book.value != null) {
                showDeleteDialog()
            }
        }
        binding.buttonEdit.setOnClickListener { navigateToEdit() }
        binding.buttonMoveToRead.setOnClickListener {
            val currentBook = viewModel.book.value ?: return@setOnClickListener
            val navController = findNavController()
            if (navController.currentDestination?.id != R.id.bookDetailFragment) return@setOnClickListener
            val action = BookDetailFragmentDirections
                .actionBookDetailFragmentToAddEditBookFragment(
                    bookId = currentBook.id,
                    isTransitioningToRead = true
                )
            navController.navigate(action)
        }
    }

    /**
     * Створює та виконує дію навігації до екрану редагування [AddEditBookFragment].
     */
    private fun navigateToEdit() {
        val currentBook = viewModel.book.value ?: return
        val navController = findNavController()
        if (navController.currentDestination?.id != R.id.bookDetailFragment) return
        val action = BookDetailFragmentDirections
            .actionBookDetailFragmentToAddEditBookFragment(
                bookId = currentBook.id
            )
        navController.navigate(action)
    }

    /**
     * Відображає діалогове вікно для підтвердження видалення книги.
     * При підтвердженні викликає метод видалення у ViewModel; навігація назад
     * відбувається після завершення видалення через подію [BookDetailEvent.BookDeleted].
     */
    private fun showDeleteDialog() {
        deleteDialog?.dismiss()
        deleteDialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(R.string.dialog_delete_title))
            .setMessage(getString(R.string.dialog_delete_message))
            .setNegativeButton(getString(R.string.dialog_cancel), null)
            .setPositiveButton(getString(R.string.dialog_delete)) { _, _ ->
                viewModel.deleteBook()
            }
            .show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        deleteDialog?.dismiss()
        deleteDialog = null
        _binding = null
    }
}