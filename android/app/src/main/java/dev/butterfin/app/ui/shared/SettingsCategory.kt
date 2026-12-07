package dev.butterfin.app.ui.shared

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import dev.butterfin.app.R
import dev.butterfin.app.state.AccountPinFlow
import dev.butterfin.app.state.AccountPinStep
import uniffi.butterfin_core.StartupBehavior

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

@Composable
internal fun startupBehaviorLabel(behavior: StartupBehavior): String =
    stringResource(
        when (behavior) {
            StartupBehavior.AUTO_SIGN_IN_LAST_USER -> R.string.settings_startup_auto_sign_in
            StartupBehavior.SHOW_PROFILE_PICKER -> R.string.settings_startup_ask_profile
        },
    )

@Composable
internal fun startupBehaviorDescription(behavior: StartupBehavior): String =
    stringResource(
        when (behavior) {
            StartupBehavior.AUTO_SIGN_IN_LAST_USER -> R.string.settings_startup_auto_sign_in_desc
            StartupBehavior.SHOW_PROFILE_PICKER -> R.string.settings_startup_ask_profile_desc
        },
    )

@Composable
internal fun accountPinTitle(
    flow: AccountPinFlow,
    step: AccountPinStep,
): String =
    stringResource(
        when (flow) {
            AccountPinFlow.Set ->
                when (step) {
                    AccountPinStep.VerifyCurrent,
                    AccountPinStep.EnterNew,
                    -> R.string.pin_set_title

                    is AccountPinStep.ConfirmNew -> R.string.pin_confirm_title
                }

            AccountPinFlow.Change ->
                when (step) {
                    AccountPinStep.VerifyCurrent -> R.string.pin_change_current_title
                    AccountPinStep.EnterNew -> R.string.pin_change_new_title
                    is AccountPinStep.ConfirmNew -> R.string.pin_confirm_title
                }

            AccountPinFlow.Remove -> R.string.pin_remove_title
        },
    )

@Composable
internal fun accountPinSubtitle(
    flow: AccountPinFlow,
    step: AccountPinStep,
): String =
    stringResource(
        when (flow) {
            AccountPinFlow.Set ->
                when (step) {
                    AccountPinStep.VerifyCurrent,
                    AccountPinStep.EnterNew,
                    -> R.string.pin_set_subtitle

                    is AccountPinStep.ConfirmNew -> R.string.pin_confirm_subtitle
                }

            AccountPinFlow.Change ->
                when (step) {
                    AccountPinStep.VerifyCurrent -> R.string.pin_change_current_subtitle
                    AccountPinStep.EnterNew -> R.string.pin_change_new_subtitle
                    is AccountPinStep.ConfirmNew -> R.string.pin_confirm_subtitle
                }

            AccountPinFlow.Remove -> R.string.pin_remove_subtitle
        },
    )
