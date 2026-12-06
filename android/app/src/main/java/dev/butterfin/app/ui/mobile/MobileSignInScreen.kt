package dev.butterfin.app.ui.mobile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.butterfin.app.R
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.AppUiState
import dev.butterfin.app.ui.shared.ButterfinMark
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.SignInFormFields
import dev.butterfin.app.ui.shared.butterfinAmbientBackground

@Composable
internal fun MobileSignInScreen(
    state: AppUiState.SignIn,
    dispatch: (AppEvent) -> Unit,
) {
    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .butterfinAmbientBackground(ButterfinTheme.colors),
        containerColor = Color.Transparent,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ButterfinMark(size = 32.dp)
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineMedium,
                )
            }
            SignInFormFields(
                state = state,
                onSubmit = { serverUrl, username, password ->
                    dispatch(AppEvent.SignIn(serverUrl, username, password))
                },
                submitButton = { enabled, onClick ->
                    Button(
                        onClick = onClick,
                        enabled = enabled,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            stringResource(
                                if (state.isSubmitting) R.string.sign_in_submitting else R.string.sign_in_submit,
                            ),
                        )
                    }
                },
            )
        }
    }
}
