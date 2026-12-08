package com.example.bookdiarymobile.utils

import androidx.annotation.DrawableRes
import com.example.bookdiarymobile.R

/**
 * Централізоване перетворення числового рейтингу (1..5) у відповідний ресурс іконки зірки.
 */
object RatingIconMapper {

    @DrawableRes
    fun getStarIconRes(rating: Int): Int? = when (rating) {
        5, 4 -> R.drawable.ic_star_filled
        3 -> R.drawable.ic_star_half
        2, 1 -> R.drawable.ic_star_outline
        else -> null
    }
}
