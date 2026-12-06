package dev.butterfin.app.ui.tv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.butterfin.app.R
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.AppUiState
import dev.butterfin.app.ui.shared.ButterfinMark
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.SignInFormFields
import dev.butterfin.app.ui.shared.butterfinAmbientBackground

@Composable
internal fun TvSignInScreen(
    state: AppUiState.SignIn,
    dispatch: (AppEvent) -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .butterfinAmbientBackground(ButterfinTheme.colors)
            .padding(horizontal = 58.dp, vertical = 40.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 480.dp)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ButterfinMark(size = 36.dp)
                Text(
                    text = stringResource(R.string.app_name_tv),
                    style = MaterialTheme.typography.headlineLarge,
                    color = Color.White,
                )
            }
            SignInFormFields(
                state = state,
                onSubmit = { serverUrl, username, password ->
                    dispatch(AppEvent.SignIn(serverUrl, username, password))
                },
                submitButton = { enabled, onClick ->
                    TvActionButton(
                        label = stringResource(
                            if (state.isSubmitting) R.string.sign_in_submitting else R.string.sign_in_submit,
                        ),
                        onClick = onClick,
                        primary = true,
                        enabled = enabled,
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
