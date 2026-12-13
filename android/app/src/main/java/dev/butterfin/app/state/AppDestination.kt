package dev.butterfin.app.state

import androidx.compose.runtime.Immutable
import uniffi.butterfin_core.PlaybackPlan

@Immutable
sealed interface NavDestination {
    data object Home : NavDestination

    data object Favorites : NavDestination

    data class Library(
        val libraryId: String,
        val name: String,
    ) : NavDestination

    data object Settings : NavDestination
}

@Immutable
sealed interface AppDestination {
    data object Home : AppDestination

    data object Favorites : AppDestination

    data class Library(
        val libraryId: String,
        val name: String,
    ) : AppDestination

    data object Search : AppDestination

    data object Downloads : AppDestination

    data object Settings : AppDestination

    data class Series(
        val seriesId: String,
        val titleHint: String? = null,
    ) : AppDestination

    data class Detail(
        val itemId: String,
        val titleHint: String? = null,
    ) : AppDestination

    data class Collection(
        val collectionId: String,
        val titleHint: String? = null,
    ) : AppDestination

    data class Genre(
        val genre: String,
    ) : AppDestination

    data class Player(
        val plan: PlaybackPlan,
        val isReloading: Boolean = false,
    ) : AppDestination
}
