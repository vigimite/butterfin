package dev.butterfin.app.ui.shared

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uniffi.butterfin_core.CriticRating
import uniffi.butterfin_core.ItemMetadata

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w412dp-h915dp-xhdpi")
class ItemMetadataLineTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun rendersFreshAndRottenCriticRatingsInlineNextToCommunityRating() {
        val freshMeta =
            ItemMetadata(
                year = 2024u,
                runtimeMinutes = 134u,
                communityRating = 8.4f,
                criticRating = CriticRating(score = 91u, isFresh = true),
                officialRating = "PG-13",
            )

        composeRule.setContent {
            ButterfinTheme {
                ItemMetadataLine(
                    metadata = freshMeta,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                )
            }
        }
        composeRule.waitForIdle()
        composeRule
            .onNodeWithText("2024 · 2h 14m · ★ 8.4 · Fresh critic rating\u00A091% · PG-13")
            .assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Fresh critic rating").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Rotten critic rating").assertDoesNotExist()
    }

    @Test
    fun rendersRottenIconAndOmitsInvalidOrMissingCriticRatingCleanly() {
        val rottenMeta =
            ItemMetadata(
                year = 2023u,
                runtimeMinutes = null,
                communityRating = 5.1f,
                criticRating = CriticRating(score = 42u, isFresh = false),
                officialRating = null,
            )

        composeRule.setContent {
            ButterfinTheme {
                ItemMetadataLine(
                    metadata = rottenMeta,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                )
            }
        }
        composeRule.waitForIdle()
        composeRule
            .onNodeWithText("2023 · ★ 5.1 · Rotten critic rating\u00A042%")
            .assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Rotten critic rating").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Fresh critic rating").assertDoesNotExist()
    }

    @Test
    fun omitsCriticRatingWhenAbsentAndFallsBackWhenMetadataEmpty() {
        val withoutCritic =
            ItemMetadata(
                year = 2021u,
                runtimeMinutes = 155u,
                communityRating = 8.0f,
                criticRating = null,
                officialRating = "PG-13",
            )
        val emptyMeta =
            ItemMetadata(
                year = null,
                runtimeMinutes = null,
                communityRating = null,
                criticRating = CriticRating(score = 0u, isFresh = false),
                officialRating = "   ",
            )

        assertTrue(
            hasItemMetadata(
                ItemMetadata(
                    year = null,
                    runtimeMinutes = null,
                    communityRating = null,
                    criticRating = CriticRating(score = 88u, isFresh = true),
                    officialRating = null,
                ),
            ),
        )
        assertFalse(hasItemMetadata(emptyMeta))

        composeRule.setContent {
            ButterfinTheme {
                ItemMetadataLine(
                    metadata = withoutCritic,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                )
                ItemMetadataLine(
                    metadata = emptyMeta,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                    fallbackText = "Season 1",
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("2021 · 2h 35m · ★ 8.0 · PG-13").assertIsDisplayed()
        composeRule.onNodeWithText("Season 1").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Fresh critic rating").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Rotten critic rating").assertDoesNotExist()
    }
}
