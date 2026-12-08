package dev.butterfin.app.ui.shared

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.butterfin.app.R
import java.util.Locale

@Immutable
internal data class SupportedAppLocale(
    val languageTag: String,
    val resourceQualifier: String,
    val nativeName: String,
)

internal val SUPPORTED_APP_LOCALES: List<SupportedAppLocale> =
    listOf(
        SupportedAppLocale("en-US", "", "English"),
        SupportedAppLocale("cs", "cs", "Čeština"),
        SupportedAppLocale("de", "de", "Deutsch"),
        SupportedAppLocale("es", "es", "Español"),
        SupportedAppLocale("fr", "fr", "Français"),
        SupportedAppLocale("it", "it", "Italiano"),
        SupportedAppLocale("pt", "pt", "Português"),
        SupportedAppLocale("nl", "nl", "Nederlands"),
        SupportedAppLocale("pl", "pl", "Polski"),
        SupportedAppLocale("ja", "ja", "日本語"),
        SupportedAppLocale("zh-CN", "zh-rCN", "简体中文"),
        SupportedAppLocale("ko", "ko", "한국어"),
    )

internal sealed interface AppLanguageChoice {
    data object SystemDefault : AppLanguageChoice

    @Immutable
    data class Supported(
        val locale: SupportedAppLocale,
    ) : AppLanguageChoice
}

internal val APP_LANGUAGE_CHOICES: List<AppLanguageChoice> =
    listOf(AppLanguageChoice.SystemDefault) + SUPPORTED_APP_LOCALES.map(AppLanguageChoice::Supported)

internal fun resolveAppLanguageChoice(languageTag: String?): AppLanguageChoice? {
    val trimmed = languageTag?.trim()?.takeIf { it.isNotEmpty() } ?: return AppLanguageChoice.SystemDefault
    return resolveSupportedAppLocale(trimmed)?.let(AppLanguageChoice::Supported)
}

internal fun resolveSupportedAppLocale(languageTag: String?): SupportedAppLocale? {
    val trimmed = languageTag?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val normalizedTag = trimmed.replace('_', '-')
    SUPPORTED_APP_LOCALES
        .firstOrNull { it.languageTag.equals(normalizedTag, ignoreCase = true) }
        ?.let { return it }

    val locale = Locale.forLanguageTag(normalizedTag)
    val language = locale.language.lowercase(Locale.ROOT)
    if (language.isEmpty() || language == "und") return null

    return when (language) {
        "en" -> SUPPORTED_APP_LOCALES.first { it.languageTag == "en-US" }

        "zh" -> {
            val script = locale.script.lowercase(Locale.ROOT)
            val country = locale.country.uppercase(Locale.ROOT)
            when {
                script == "hant" -> null

                script == "hans" -> SUPPORTED_APP_LOCALES.first { it.languageTag == "zh-CN" }

                script.isEmpty() && (country.isEmpty() || country == "CN" || country == "SG") -> {
                    SUPPORTED_APP_LOCALES.first { it.languageTag == "zh-CN" }
                }

                else -> null
            }
        }

        "cs",
        "de",
        "es",
        "fr",
        "it",
        "pt",
        "nl",
        "pl",
        "ja",
        "ko",
        -> SUPPORTED_APP_LOCALES.firstOrNull { it.languageTag.equals(language, ignoreCase = true) }

        else -> null
    }
}

internal fun appLocaleDisplaySubtitle(
    option: SupportedAppLocale,
    displayLocale: Locale,
): String? {
    if (resolveSupportedAppLocale(displayLocale.toLanguageTag()) == option) {
        return null
    }
    val raw =
        Locale
            .forLanguageTag(option.languageTag)
            .getDisplayName(displayLocale)
            .trim()
    if (raw.isEmpty()) return null
    val formatted = capitalizeFirstForLocale(raw, displayLocale)
    return if (formatted.equals(option.nativeName, ignoreCase = true)) {
        null
    } else {
        formatted
    }
}

internal fun appLanguageSummaryLabel(languageTag: String?): String? {
    val trimmed = languageTag?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    resolveSupportedAppLocale(trimmed)?.let { return it.nativeName }
    val locale = Locale.forLanguageTag(trimmed.replace('_', '-'))
    val display = locale.getDisplayName(locale).trim()
    return if (display.isEmpty()) trimmed else capitalizeFirstForLocale(display, locale)
}

@Composable
internal fun appLanguageLabel(languageTag: String?): String =
    appLanguageSummaryLabel(languageTag) ?: stringResource(R.string.settings_app_language_system)

@Composable
internal fun rememberCurrentAppLanguageTag(): String? {
    val context = LocalContext.current
    val displayLocale = currentDisplayLocale()
    val lifecycleOwner = LocalLifecycleOwner.current
    var currentTag by remember(context, displayLocale) {
        mutableStateOf(AppLocaleManager.currentAppLanguageTag(context))
    }
    DisposableEffect(lifecycleOwner, context) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    currentTag = AppLocaleManager.currentAppLanguageTag(context)
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
    return currentTag
}

private fun capitalizeFirstForLocale(
    value: String,
    locale: Locale,
): String =
    value.replaceFirstChar { ch ->
        if (ch.isLowerCase()) ch.titlecase(locale) else ch.toString()
    }

internal object AppLocaleManager {
    private const val PREFS_NAME = "butterfin_app_locale"
    private const val KEY_APP_LOCALE_TAG = "app_locale_tag"

    internal fun readStoredLanguageTag(context: Context): String? {
        val raw =
            context
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_APP_LOCALE_TAG, null)
        return normalizeRequestedLanguageTag(raw)
    }

    internal fun writeStoredLanguageTag(
        context: Context,
        languageTag: String?,
    ) {
        val normalized = normalizeRequestedLanguageTag(languageTag)
        context
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit(commit = true) {
                if (normalized == null) {
                    remove(KEY_APP_LOCALE_TAG)
                } else {
                    putString(KEY_APP_LOCALE_TAG, normalized)
                }
            }
    }

    fun currentAppLanguageTag(
        context: Context,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && sdkInt >= Build.VERSION_CODES.TIRAMISU) {
            val applicationLocales = readSystemApplicationLocales(context)
            if (applicationLocales != null) {
                if (applicationLocales.isEmpty) return null
                val firstTag = applicationLocales[0].toLanguageTag()
                return resolveSupportedAppLocale(firstTag)?.languageTag ?: firstTag
            }
        }
        return readStoredLanguageTag(context)
    }

    fun setAppLanguage(
        context: Context,
        languageTag: String?,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ) {
        val normalized = normalizeRequestedLanguageTag(languageTag)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && sdkInt >= Build.VERSION_CODES.TIRAMISU) {
            if (writeSystemApplicationLocales(context, normalized)) {
                return
            }
        }
        val previous = readStoredLanguageTag(context)
        writeStoredLanguageTag(context, normalized)
        val targetLocale =
            if (normalized == null) {
                systemDefaultLocale()
            } else {
                Locale.forLanguageTag(normalized)
            }
        Locale.setDefault(targetLocale)
        if (previous != normalized) {
            findActivity(context)?.recreate()
        }
    }

    fun wrapBaseContext(
        base: Context,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && sdkInt >= Build.VERSION_CODES.TIRAMISU) {
            return base
        }
        val tag = readStoredLanguageTag(base) ?: return base
        Locale.setDefault(Locale.forLanguageTag(tag))
        return wrapContextForLocaleTag(base, tag)
    }

    internal fun wrapContextForLocaleTag(
        base: Context,
        languageTag: String?,
    ): Context {
        val normalized = normalizeRequestedLanguageTag(languageTag)
        val targetLocales =
            if (normalized == null) {
                systemDefaultLocaleList()
            } else {
                LocaleList(Locale.forLanguageTag(normalized))
            }
        val targetPrimary = targetLocales[0]
        val currentLocales = base.resources.configuration.locales
        val currentPrimary = if (!currentLocales.isEmpty) currentLocales[0] else null
        if (
            currentPrimary != null &&
            currentPrimary.toLanguageTag().equals(targetPrimary.toLanguageTag(), ignoreCase = true)
        ) {
            return base
        }
        val config = Configuration()
        config.fontScale = 0f
        config.setLocales(targetLocales)
        return base.createConfigurationContext(config)
    }

    fun localizedContext(
        context: Context,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && sdkInt >= Build.VERSION_CODES.TIRAMISU) {
            return context
        }
        return wrapContextForLocaleTag(context, readStoredLanguageTag(context))
    }

    fun onApplicationConfigurationChanged(
        context: Context,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && sdkInt >= Build.VERSION_CODES.TIRAMISU) {
            return
        }
        val tag = readStoredLanguageTag(context) ?: return
        Locale.setDefault(Locale.forLanguageTag(tag))
    }

    private fun normalizeRequestedLanguageTag(languageTag: String?): String? {
        val trimmed = languageTag?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return resolveSupportedAppLocale(trimmed)?.languageTag ?: trimmed
    }

    private fun systemDefaultLocale(): Locale = systemDefaultLocaleList()[0]

    private fun systemDefaultLocaleList(): LocaleList {
        val systemLocales = Resources.getSystem().configuration.locales
        return if (!systemLocales.isEmpty) systemLocales else LocaleList(Locale.getDefault())
    }

    private tailrec fun findActivity(context: Context): Activity? =
        when (context) {
            is Activity -> context

            is ContextWrapper -> {
                val next = context.baseContext
                if (next == null || next === context) null else findActivity(next)
            }

            else -> null
        }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun readSystemApplicationLocales(context: Context): LocaleList? =
        context.getSystemService(LocaleManager::class.java)?.applicationLocales

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun writeSystemApplicationLocales(
        context: Context,
        languageTag: String?,
    ): Boolean {
        val localeManager = context.getSystemService(LocaleManager::class.java) ?: return false
        localeManager.applicationLocales =
            if (languageTag == null) {
                LocaleList.getEmptyLocaleList()
            } else {
                LocaleList.forLanguageTags(languageTag)
            }
        return true
    }
}
