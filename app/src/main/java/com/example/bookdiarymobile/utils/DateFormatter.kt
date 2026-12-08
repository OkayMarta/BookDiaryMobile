package com.example.bookdiarymobile.utils

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Потокобезпечний утилітний об'єкт для форматування дат без повторного створення
 * [SimpleDateFormat] при кожному біндингу елементів списку.
 */
object DateFormatter {

    private val displayFormatter = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat =
            SimpleDateFormat("dd.MM.yyyy", Locale.getDefault())
    }

    private val backupFormatter = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat =
            SimpleDateFormat("yyyy-MM-dd", Locale.US)
    }

    private val cameraFileFormatter = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat =
            SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
    }

    fun formatDisplayDate(millis: Long): String =
        displayFormatter.get()!!.format(Date(millis))

    fun formatBackupDate(millis: Long = System.currentTimeMillis()): String =
        backupFormatter.get()!!.format(Date(millis))

    fun formatCameraTimestamp(millis: Long = System.currentTimeMillis()): String =
        cameraFileFormatter.get()!!.format(Date(millis))
}
