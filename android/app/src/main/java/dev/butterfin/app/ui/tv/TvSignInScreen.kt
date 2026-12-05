package dev.butterfin.app.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.AppUiState
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.SignInFormFields

@Composable
internal fun TvSignInScreen(
    state: AppUiState.SignIn,
    dispatch: (AppEvent) -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ButterfinTheme.colors.background)
            .padding(horizontal = 58.dp, vertical = 40.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 480.dp)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "Butterfin TV",
                style = MaterialTheme.typography.headlineLarge,
                color = Color.White,
            )
            SignInFormFields(
                state = state,
                onSubmit = { serverUrl, username, password ->
                    dispatch(AppEvent.SignIn(serverUrl, username, password))
                },
                submitButton = { enabled, onClick ->
                    TvActionButton(
                        label = if (state.isSubmitting) "Signing in..." else "Sign in",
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
