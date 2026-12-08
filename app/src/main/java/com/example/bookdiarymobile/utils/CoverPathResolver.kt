package com.example.bookdiarymobile.utils

import android.content.Context
import java.io.File

/**
 * Допоміжний об'єкт для портативного зберігання та розв'язання шляхів до обкладинок книг.
 *
 * Нові обкладинки зберігаються у базі даних як відносний шлях (`covers/<uuid>.jpg`),
 * що забезпечує переносимість резервних копій між пристроями та профілями користувачів.
 * Для зворотної сумісності зі старими базами даних підтримуються також абсолютні шляхи.
 */
object CoverPathResolver {

    const val COVERS_DIR_NAME = "covers"

    fun getCoversDir(context: Context): File = File(context.filesDir, COVERS_DIR_NAME)

    fun toRelativePath(fileName: String): String = "$COVERS_DIR_NAME/$fileName"

    /**
     * Перетворює збережений у БД шлях (відносний або застарілий абсолютний) у локальний [File].
     * Якщо застарілий абсолютний шлях не існує на поточному пристрої/профілі,
     * виконується пошук файлу за його іменем у `files/covers/`.
     */
    fun resolve(context: Context, storedPath: String?): File? {
        if (storedPath.isNullOrBlank()) return null

        val candidate = File(storedPath)
        if (candidate.isAbsolute) {
            if (candidate.exists()) return candidate
            return File(getCoversDir(context), candidate.name)
        }

        val relativeFile = File(context.filesDir, storedPath)
        if (relativeFile.exists()) return relativeFile
        return File(getCoversDir(context), candidate.name)
    }
}
