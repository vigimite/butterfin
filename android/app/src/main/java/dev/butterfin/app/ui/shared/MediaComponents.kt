package dev.butterfin.app.ui.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme as M3MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme as m3DarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme as TvMaterialTheme
import androidx.tv.material3.darkColorScheme as tvDarkColorScheme
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import dev.butterfin.app.state.AppUiState
import kotlinx.coroutines.flow.distinctUntilChanged
import uniffi.butterfin_core.LibrarySort

private const val PAGINATION_PREFETCH_THRESHOLD = 10

@Immutable
data class ButterfinColors(
    val background: Color = Color(0xFF0B0F17),
    val railSurface: Color = Color(0xFF111827),
    val cardPlaceholder: Color = Color(0xFF1F2937),
    val accent: Color = Color(0xFF38BDF8),
    val onAccent: Color = Color(0xFF07131A),
    val mutedText: Color = Color(0xFF9CA3AF),
    val subtleBorder: Color = Color(0xFF374151),
)

val LocalButterfinColors = staticCompositionLocalOf { ButterfinColors() }

object ButterfinTheme {
    val colors: ButterfinColors
        @Composable
        @ReadOnlyComposable
        get() = LocalButterfinColors.current
}

@Composable
fun ButterfinTheme(
    colors: ButterfinColors = ButterfinColors(),
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalButterfinColors provides colors) {
        M3MaterialTheme(
            colorScheme = m3DarkColorScheme(
                primary = colors.accent,
                onPrimary = colors.onAccent,
                background = colors.background,
                surface = colors.railSurface,
            ),
        ) {
            TvMaterialTheme(
                colorScheme = tvDarkColorScheme(
                    primary = colors.accent,
                    onPrimary = colors.onAccent,
                    background = colors.background,
                    surface = colors.railSurface,
                ),
                content = content,
            )
        }
    }
}

val LibraryAlphabet: List<String> = listOf("#") + ('A'..'Z').map { it.toString() }

fun sortLabel(sort: LibrarySort): String = when (sort) {
    LibrarySort.TITLE_ASC -> "A–Z"
    LibrarySort.RECENTLY_ADDED -> "Recently Added"
    LibrarySort.UNWATCHED -> "Unwatched"
}

fun FocusRequester.requestFocusSafely(): Boolean = try {
    requestFocus()
    true
} catch (_: IllegalStateException) {
    false
}

@Composable
fun MediaArtwork(
    url: String?,
    contentDescription: String,
    modifier: Modifier = Modifier,
    crossfadeMs: Int = 0,
    contentScale: ContentScale = ContentScale.Crop,
) {
    val context = LocalContext.current
    val request = remember(url, crossfadeMs) {
        url?.let {
            ImageRequest.Builder(context)
                .data(it)
                .crossfade(crossfadeMs)
                .build()
        }
    }

    Box(modifier = modifier.background(ButterfinTheme.colors.cardPlaceholder)) {
        if (request != null) {
            AsyncImage(
                model = request,
                contentDescription = contentDescription,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
fun WatchProgressBar(
    fraction: Float?,
    modifier: Modifier = Modifier,
    height: Dp = 4.dp,
) {
    if (fraction == null || fraction <= 0f) return
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .background(Color.Black.copy(alpha = 0.6f)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .height(height)
                .background(ButterfinTheme.colors.accent),
        )
    }
}

@Composable
fun CardCornerBadge(
    text: String?,
    modifier: Modifier = Modifier,
) {
    if (text.isNullOrBlank()) return
    Box(
        modifier = modifier
            .padding(8.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(Color.Black.copy(alpha = 0.72f))
            .padding(horizontal = 7.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 11.sp,
            maxLines = 1,
        )
    }
}

@Composable
fun MediaThumbnailBox(
    imageUrl: String?,
    contentDescription: String,
    badge: String?,
    progressFraction: Float?,
    modifier: Modifier = Modifier,
    crossfadeMs: Int = 0,
) {
    Box(modifier = modifier) {
        MediaArtwork(
            url = imageUrl,
            contentDescription = contentDescription,
            modifier = Modifier.fillMaxSize(),
            crossfadeMs = crossfadeMs,
        )
        WatchProgressBar(
            fraction = progressFraction,
            modifier = Modifier.align(Alignment.BottomStart),
        )
        CardCornerBadge(
            text = badge,
            modifier = Modifier.align(Alignment.TopEnd),
        )
    }
}

@Composable
fun SignInFormFields(
    state: AppUiState.SignIn,
    onSubmit: (serverUrl: String, username: String, password: String) -> Unit,
    submitButton: @Composable (enabled: Boolean, onClick: () -> Unit) -> Unit,
    modifier: Modifier = Modifier,
) {
    var serverUrl by rememberSaveable(state.serverUrl) { mutableStateOf(state.serverUrl) }
    var username by rememberSaveable(state.username) { mutableStateOf(state.username) }
    var password by rememberSaveable { mutableStateOf("") }
    val submit = {
        if (!state.isSubmitting) {
            onSubmit(serverUrl, username, password)
        }
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        OutlinedTextField(
            value = serverUrl,
            onValueChange = { serverUrl = it },
            label = { Text("Server URL") },
            singleLine = true,
            enabled = !state.isSubmitting,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Next,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = username,
            onValueChange = { username = it },
            label = { Text("Username") },
            singleLine = true,
            enabled = !state.isSubmitting,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Password") },
            singleLine = true,
            enabled = !state.isSubmitting,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            modifier = Modifier.fillMaxWidth(),
        )
        submitButton(!state.isSubmitting, submit)
        val error = state.error
        if (error != null) {
            Text(
                text = error,
                color = M3MaterialTheme.colorScheme.error,
                style = M3MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
fun LibraryPaginationEffect(
    gridState: LazyGridState,
    itemCount: Int,
    hasMore: Boolean,
    isLoading: Boolean,
    isLoadingMore: Boolean,
    onLoadMore: () -> Unit,
) {
    val currentItemCount by rememberUpdatedState(itemCount)
    val currentHasMore by rememberUpdatedState(hasMore)
    val currentIsLoading by rememberUpdatedState(isLoading)
    val currentIsLoadingMore by rememberUpdatedState(isLoadingMore)
    val currentOnLoadMore by rememberUpdatedState(onLoadMore)

    LaunchedEffect(gridState) {
        snapshotFlow {
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            Triple(
                lastVisible,
                currentItemCount,
                currentHasMore && !currentIsLoading && !currentIsLoadingMore,
            )
        }
            .distinctUntilChanged()
            .collect { (lastVisible, count, canLoadMore) ->
                if (canLoadMore && count > 0 && lastVisible >= (count - PAGINATION_PREFETCH_THRESHOLD).coerceAtLeast(0)) {
                    currentOnLoadMore()
                }
            }
    }
}
