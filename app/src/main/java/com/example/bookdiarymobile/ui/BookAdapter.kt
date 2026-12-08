package com.example.bookdiarymobile.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.example.bookdiarymobile.R
import com.example.bookdiarymobile.data.Book
import com.example.bookdiarymobile.data.BookStatus
import com.example.bookdiarymobile.databinding.ListItemBookBinding
import com.example.bookdiarymobile.utils.CoverPathResolver
import com.example.bookdiarymobile.utils.DateFormatter
import com.example.bookdiarymobile.utils.RatingIconMapper

/**
 * Адаптер для [RecyclerView], призначений для відображення списку об'єктів [Book].
 */
class BookAdapter(
    private val onBookClicked: (Book) -> Unit
) : ListAdapter<Book, BookAdapter.BookViewHolder>(BookDiffCallback()) {

    class BookViewHolder(
        private val binding: ListItemBookBinding,
        private val onBookClicked: (Book) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {

        private var currentBook: Book? = null

        init {
            binding.root.setOnClickListener {
                currentBook?.let(onBookClicked)
            }
        }

        fun bind(book: Book) {
            currentBook = book
            binding.textViewTitle.text = book.title
            binding.textViewAuthor.text = book.author

            val hasDescription = book.description.isNotBlank()
            binding.textViewDescription.isVisible = hasDescription
            if (hasDescription) {
                binding.textViewDescription.text = book.description
            }

            binding.iconFavoriteCrown.isVisible = book.isFavorite

            if (book.status == BookStatus.READ) {
                if (book.dateRead != null) {
                    binding.textViewDate.text = DateFormatter.formatDisplayDate(book.dateRead)
                    binding.textViewDate.isVisible = true
                } else {
                    binding.textViewDate.isVisible = false
                }

                val starIconRes = book.rating?.let { RatingIconMapper.getStarIconRes(it) }
                if (book.rating != null && starIconRes != null) {
                    binding.textViewRating.text = book.rating.toString()
                    binding.iconRatingStar.setImageResource(starIconRes)
                    binding.textViewRating.isVisible = true
                    binding.iconRatingStar.isVisible = true
                } else {
                    binding.textViewRating.isVisible = false
                    binding.iconRatingStar.isVisible = false
                }
            } else {
                binding.iconRatingStar.isVisible = false
                binding.textViewRating.isVisible = false
                binding.textViewDate.text = DateFormatter.formatDisplayDate(book.dateAdded)
                binding.textViewDate.isVisible = true
            }

            val coverFile = CoverPathResolver.resolve(itemView.context, book.coverImagePath)
            if (coverFile != null) {
                Glide.with(itemView.context)
                    .load(coverFile)
                    .placeholder(R.drawable.placeholder_cover_sharp)
                    .error(R.drawable.placeholder_cover_sharp)
                    .fallback(R.drawable.placeholder_cover_sharp)
                    .into(binding.imageViewCover)
            } else {
                Glide.with(itemView.context).clear(binding.imageViewCover)
                binding.imageViewCover.setImageResource(R.drawable.placeholder_cover_sharp)
            }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): BookViewHolder {
        val binding = ListItemBookBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return BookViewHolder(binding, onBookClicked)
    }

    override fun onBindViewHolder(holder: BookViewHolder, position: Int) {
        holder.bind(getItem(position))
    }
}

class BookDiffCallback : DiffUtil.ItemCallback<Book>() {
    override fun areItemsTheSame(oldItem: Book, newItem: Book): Boolean = oldItem.id == newItem.id
    override fun areContentsTheSame(oldItem: Book, newItem: Book): Boolean = oldItem == newItem
}
