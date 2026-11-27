package com.nacm.tehranmetro

import android.app.LocaleManager
import android.os.Build
import android.os.LocaleList
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat

object LanguageManager {
    fun setLanguage(activity: AppCompatActivity, language: String) {
        require(language == "en" || language == "fa")
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(language))
        // AppCompat delegates to the framework on 33+. Keep that persisted system setting authoritative.
        if (Build.VERSION.SDK_INT >= 33) {
            val manager = activity.getSystemService(LocaleManager::class.java)
            if (manager.applicationLocales.toLanguageTags() != language) {
                manager.applicationLocales = LocaleList.forLanguageTags(language)
            }
        }
    }
}
