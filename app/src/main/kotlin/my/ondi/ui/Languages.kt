package my.ondi.ui

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList

/** Each language goes by its own name, so people can find theirs whatever the app is showing. */
enum class AppLanguage(val tag: String, val ownName: String?) {
    PHONE("", null),
    ENGLISH("en", "English"),
    MALAY("ms", "Bahasa Melayu"),
    CHINESE("zh-Hans", "中文"),
}

/**
 * From Android 13 the system remembers an app's language, and shows the same choice in its own settings. Before that the app
 * has to: the choice is kept here and applied each time the activity starts.
 */
object Languages {
    private const val FILE = "language"
    private const val TAG = "tag"
    private val systemRemembers = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    fun current(context: Context): AppLanguage {
        val tag = if (systemRemembers) context.getSystemService(LocaleManager::class.java).applicationLocales.toLanguageTags() else saved(context)
        // The system may hand back a longer tag than it was given, such as zh-Hans-MY.
        return AppLanguage.entries.firstOrNull { it.tag.isNotEmpty() && tag.startsWith(it.tag) } ?: AppLanguage.PHONE
    }

    fun choose(activity: Activity, language: AppLanguage) {
        if (language == current(activity)) return
        if (systemRemembers) {
            activity.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(language.tag)
        } else {
            activity.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(TAG, language.tag).apply()
            activity.recreate()
        }
    }

    /** Call from attachBaseContext, before anything reads a resource. */
    fun applySaved(activity: Activity, base: Context) {
        val tag = if (systemRemembers) "" else saved(base)
        if (tag.isEmpty()) return
        activity.applyOverrideConfiguration(
            Configuration().apply {
                fontScale = 0f // "not set", so the phone's own text size still applies
                setLocales(LocaleList.forLanguageTags(tag))
            },
        )
    }

    /** For words outside the app's own screens, such as in a notification. */
    fun localized(context: Context): Context {
        val tag = if (systemRemembers) "" else saved(context)
        if (tag.isEmpty()) return context
        return context.createConfigurationContext(Configuration(context.resources.configuration).apply { setLocales(LocaleList.forLanguageTags(tag)) })
    }

    /** The same words in the language the phone itself is set to, for pointing at the phone's own menus. */
    fun phoneWords(context: Context): Resources {
        val phone = if (systemRemembers) context.getSystemService(LocaleManager::class.java).systemLocales else Resources.getSystem().configuration.locales
        return context.createConfigurationContext(Configuration(context.resources.configuration).apply { setLocales(phone) }).resources
    }

    private fun saved(context: Context): String = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(TAG, null).orEmpty()
}
