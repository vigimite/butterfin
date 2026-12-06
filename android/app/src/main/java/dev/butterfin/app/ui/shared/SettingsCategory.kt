package dev.butterfin.app.ui.shared

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import dev.butterfin.app.R

internal enum class SettingsCategory {
    Playback,
    AudioAndSubtitles,
    Appearance,
    AccountAndServer,
    About,
}

@Composable
internal fun settingsCategoryLabel(category: SettingsCategory): String =
    stringResource(
        when (category) {
            SettingsCategory.Playback -> R.string.settings_category_playback
            SettingsCategory.AudioAndSubtitles -> R.string.settings_audio_subtitles_section
            SettingsCategory.Appearance -> R.string.settings_category_appearance
            SettingsCategory.AccountAndServer -> R.string.settings_category_account_server
            SettingsCategory.About -> R.string.settings_about_section
        },
    )

internal fun settingsCategoryIcon(category: SettingsCategory): ImageVector =
    when (category) {
        SettingsCategory.Playback -> ButterfinIcons.Play
        SettingsCategory.AudioAndSubtitles -> ButterfinIcons.Subtitles
        SettingsCategory.Appearance -> ButterfinIcons.Palette
        SettingsCategory.AccountAndServer -> ButterfinIcons.Person
        SettingsCategory.About -> ButterfinIcons.Info
    }

@Composable
internal fun idleTimeoutLabel(minutes: UInt?): String =
    if (minutes == null) {
        stringResource(R.string.settings_idle_screen_off)
    } else {
        stringResource(R.string.settings_idle_screen_minutes, minutes.toInt())
    }
