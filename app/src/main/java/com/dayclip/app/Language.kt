package com.dayclip.app

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.res.Configuration
import java.util.Locale

enum class AppLanguage(val tag: String?) { SYSTEM(null), RUSSIAN("ru"), ENGLISH("en") }

/** Язык приложения можно выбрать в настройках, он не зависит от языка телефона. */
object Language {
    private const val KEY = "language"

    fun current(context: Context): AppLanguage {
        val saved = context.getSharedPreferences("dayclip", Context.MODE_PRIVATE).getString(KEY, null)
        return AppLanguage.entries.firstOrNull { it.name == saved } ?: AppLanguage.SYSTEM
    }

    /** Возвращает контекст с выбранным языком. Вызывается раньше, чем готов контекст приложения. */
    fun wrap(base: Context): Context {
        val tag = current(base).tag
        if (tag == null) {
            Locale.setDefault(base.resources.configuration.locales[0])
            return base
        }
        val locale = Locale.forLanguageTag(tag)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration).apply { setLocale(locale) }
        return base.createConfigurationContext(config)
    }

    fun set(activity: Activity, language: AppLanguage) {
        activity.getSharedPreferences("dayclip", Context.MODE_PRIVATE).edit().putString(KEY, language.name).commit()
        CameraWidget.refresh(wrap(activity.applicationContext))
        activity.recreate()
    }
}

class DaywinkApp : Application() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(Language.wrap(base))
    }
}
