package com.qomarhsn.pdfshelf.core.backup

import com.qomarhsn.pdfshelf.core.datastore.LibrarySort
import com.qomarhsn.pdfshelf.core.datastore.LibraryViewMode
import com.qomarhsn.pdfshelf.core.datastore.ReadingMode
import com.qomarhsn.pdfshelf.core.datastore.ThemeMode
import com.qomarhsn.pdfshelf.core.datastore.UserSettings

/** Tolerant enum decoding: an unknown name from another build falls back to this build's default. */
inline fun <reified E : Enum<E>> String.toEnumOrDefault(default: E): E =
    enumValues<E>().firstOrNull { it.name == this } ?: default

fun BackupSettings.toUserSettings() = UserSettings(
    themeMode = themeMode.toEnumOrDefault(ThemeMode.SYSTEM),
    amoled = amoled,
    dynamicColor = dynamicColor,
    libraryViewMode = libraryViewMode.toEnumOrDefault(LibraryViewMode.GRID),
    defaultReadingMode = defaultReadingMode.toEnumOrDefault(ReadingMode.CONTINUOUS),
    librarySort = librarySort.toEnumOrDefault(LibrarySort.ADDED_DESC),
    keepScreenOn = keepScreenOn,
    cropMarginsByDefault = cropMarginsByDefault,
)

fun UserSettings.toBackup() = BackupSettings(
    themeMode = themeMode.name,
    amoled = amoled,
    dynamicColor = dynamicColor,
    libraryViewMode = libraryViewMode.name,
    defaultReadingMode = defaultReadingMode.name,
    librarySort = librarySort.name,
    keepScreenOn = keepScreenOn,
    cropMarginsByDefault = cropMarginsByDefault,
)
