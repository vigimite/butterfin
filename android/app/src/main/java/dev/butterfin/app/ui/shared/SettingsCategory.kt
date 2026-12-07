package dev.butterfin.app.ui.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.butterfin.app.R
import dev.butterfin.app.state.AccountPinFlow
import dev.butterfin.app.state.AccountPinStep
import dev.butterfin.app.state.hasDualEndpoints
import uniffi.butterfin_core.ServerEndpointKind
import uniffi.butterfin_core.SessionSummary
import uniffi.butterfin_core.StartupBehavior

internal const val SERVER_ENDPOINT_BADGE_TEST_TAG = "server-endpoint-badge"
internal const val SERVER_LOCAL_URL_FIELD_TEST_TAG = "server-local-url-field"
internal const val SERVER_REMOTE_URL_FIELD_TEST_TAG = "server-remote-url-field"
private val ENDPOINT_BADGE_SHAPE = RoundedCornerShape(999.dp)

internal enum class SettingsCategory {
    Playback,
    AudioAndSubtitles,
    Appearance,
    AccountAndServer,
    About,
}

@Composable
internal fun serverEndpointKindLabel(kind: ServerEndpointKind): String =
    stringResource(
        when (kind) {
            ServerEndpointKind.LOCAL -> R.string.settings_endpoint_local
            ServerEndpointKind.REMOTE -> R.string.settings_endpoint_remote
        },
    )

@Composable
internal fun serverEndpointsConfigSummary(session: SessionSummary): String =
    stringResource(
        when {
            session.hasDualEndpoints() -> R.string.settings_server_urls_both_configured

            !session.localUrl.isNullOrBlank() -> R.string.settings_server_urls_local_only

            !session.remoteUrl.isNullOrBlank() -> R.string.settings_server_urls_remote_only

            else ->
                when (session.activeEndpointKind) {
                    ServerEndpointKind.LOCAL -> R.string.settings_server_urls_local_only
                    ServerEndpointKind.REMOTE -> R.string.settings_server_urls_remote_only
                }
        },
    )

@Composable
internal fun ServerEndpointBadge(
    kind: ServerEndpointKind,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val label = serverEndpointKindLabel(kind)
    val isLocal = kind == ServerEndpointKind.LOCAL
    val containerColor =
        if (isLocal) colors.accent.copy(alpha = 0.18f) else colors.cardPlaceholder
    val borderColor =
        if (isLocal) colors.accent.copy(alpha = 0.55f) else colors.subtleBorder
    val contentColor =
        if (isLocal) colors.accent else Color.White.copy(alpha = 0.90f)
    val textStyle =
        remember(contentColor) {
            TextStyle(
                color = contentColor,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 14.sp,
            )
        }

    Box(
        modifier =
            modifier
                .testTag(SERVER_ENDPOINT_BADGE_TEST_TAG)
                .semantics(mergeDescendants = true) {}
                .clip(ENDPOINT_BADGE_SHAPE)
                .background(containerColor)
                .border(1.dp, borderColor, ENDPOINT_BADGE_SHAPE)
                .padding(horizontal = 8.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = label,
            style = textStyle,
            maxLines = 1,
        )
    }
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
