package dev.butterfin.app.ui

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import dev.butterfin.app.state.AnchorBounds
import dev.butterfin.app.ui.shared.computeAnchoredMenuOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MenuAnchorPlacementTest {
    private val viewport = IntSize(width = 1920, height = 1080)
    private val menuSize = IntSize(width = 720, height = 600)

    @Test
    fun horizontalPlacementPrefersRightOfAnchor() {
        val anchor = AnchorBounds(left = 120f, top = 200f, right = 356f, bottom = 554f)

        val offset =
            computeAnchoredMenuOffset(
                anchor = anchor,
                menuSize = menuSize,
                viewportSize = viewport,
                gapPx = 28,
                safeMarginPx = 72,
                preferVerticalPlacement = false,
            )

        assertEquals(IntOffset(x = 384, y = 200), offset)
    }

    @Test
    fun horizontalPlacementFlipsToLeftNearRightEdge() {
        val anchor = AnchorBounds(left = 1520f, top = 200f, right = 1756f, bottom = 554f)

        val offset =
            computeAnchoredMenuOffset(
                anchor = anchor,
                menuSize = menuSize,
                viewportSize = viewport,
                gapPx = 28,
                safeMarginPx = 72,
                preferVerticalPlacement = false,
            )

        assertEquals(IntOffset(x = 772, y = 200), offset)
        assertTrue(offset.x + menuSize.width <= anchor.left.toInt())
    }

    @Test
    fun horizontalPlacementClampsVerticallyWithinSafeMargins() {
        val topAnchor = AnchorBounds(left = 120f, top = 12f, right = 356f, bottom = 366f)
        val bottomAnchor = AnchorBounds(left = 120f, top = 760f, right = 356f, bottom = 1040f)

        val topOffset =
            computeAnchoredMenuOffset(
                anchor = topAnchor,
                menuSize = menuSize,
                viewportSize = viewport,
                gapPx = 28,
                safeMarginPx = 72,
                preferVerticalPlacement = false,
            )
        val bottomOffset =
            computeAnchoredMenuOffset(
                anchor = bottomAnchor,
                menuSize = menuSize,
                viewportSize = viewport,
                gapPx = 28,
                safeMarginPx = 72,
                preferVerticalPlacement = false,
            )

        assertEquals(IntOffset(x = 384, y = 72), topOffset)
        assertEquals(IntOffset(x = 384, y = 408), bottomOffset)
    }

    @Test
    fun horizontalPlacementFallsBackToRightEdgeForFullWidthRow() {
        val episodeRow = AnchorBounds(left = 112f, top = 320f, right = 1808f, bottom = 560f)

        val offset =
            computeAnchoredMenuOffset(
                anchor = episodeRow,
                menuSize = menuSize,
                viewportSize = viewport,
                gapPx = 28,
                safeMarginPx = 72,
                preferVerticalPlacement = false,
            )

        assertEquals(IntOffset(x = 1128, y = 320), offset)
    }

    @Test
    fun verticalPlacementAnchorsAboveButtonWithEdgeClamping() {
        val pickerSize = IntSize(width = 720, height = 420)
        val audioButton = AnchorBounds(left = 1628f, top = 920f, right = 1716f, bottom = 1008f)
        val rightEdgeButton = AnchorBounds(left = 1820f, top = 920f, right = 1908f, bottom = 1008f)
        val leftEdgeButton = AnchorBounds(left = 96f, top = 920f, right = 184f, bottom = 1008f)
        val topEdgeButton = AnchorBounds(left = 1628f, top = 200f, right = 1716f, bottom = 288f)

        val audioOffset =
            computeAnchoredMenuOffset(
                anchor = audioButton,
                menuSize = pickerSize,
                viewportSize = viewport,
                gapPx = 24,
                safeMarginPx = 96,
                preferVerticalPlacement = true,
            )
        val rightEdgeOffset =
            computeAnchoredMenuOffset(
                anchor = rightEdgeButton,
                menuSize = pickerSize,
                viewportSize = viewport,
                gapPx = 24,
                safeMarginPx = 96,
                preferVerticalPlacement = true,
            )
        val leftEdgeOffset =
            computeAnchoredMenuOffset(
                anchor = leftEdgeButton,
                menuSize = pickerSize,
                viewportSize = viewport,
                gapPx = 24,
                safeMarginPx = 96,
                preferVerticalPlacement = true,
            )
        val topEdgeOffset =
            computeAnchoredMenuOffset(
                anchor = topEdgeButton,
                menuSize = pickerSize,
                viewportSize = viewport,
                gapPx = 24,
                safeMarginPx = 96,
                preferVerticalPlacement = true,
            )

        assertEquals(IntOffset(x = 996, y = 476), audioOffset)
        assertTrue(audioOffset.y + pickerSize.height < audioButton.top.toInt())
        assertEquals(IntOffset(x = 1104, y = 476), rightEdgeOffset)
        assertEquals(IntOffset(x = 96, y = 476), leftEdgeOffset)
        assertEquals(IntOffset(x = 996, y = 96), topEdgeOffset)
    }

    @Test
    fun clampingHandlesOversizedMenuWithinSmallViewport() {
        val smallViewport = IntSize(width = 400, height = 300)
        val anchor = AnchorBounds(left = 100f, top = 120f, right = 200f, bottom = 220f)

        val horizontalOffset =
            computeAnchoredMenuOffset(
                anchor = anchor,
                menuSize = menuSize,
                viewportSize = smallViewport,
                gapPx = 24,
                safeMarginPx = 48,
                preferVerticalPlacement = false,
            )
        val verticalOffset =
            computeAnchoredMenuOffset(
                anchor = anchor,
                menuSize = menuSize,
                viewportSize = smallViewport,
                gapPx = 24,
                safeMarginPx = 48,
                preferVerticalPlacement = true,
            )

        assertEquals(IntOffset(x = 48, y = 48), horizontalOffset)
        assertEquals(IntOffset(x = 48, y = 48), verticalOffset)
    }

    @Test
    fun nullAnchorFallsBackToCenterEndWithinSafeMargins() {
        val normalOffset =
            computeAnchoredMenuOffset(
                anchor = null,
                menuSize = menuSize,
                viewportSize = viewport,
                gapPx = 28,
                safeMarginPx = 96,
                preferVerticalPlacement = false,
            )
        val oversizedOffset =
            computeAnchoredMenuOffset(
                anchor = null,
                menuSize = menuSize,
                viewportSize = IntSize(width = 400, height = 300),
                gapPx = 24,
                safeMarginPx = 48,
                preferVerticalPlacement = true,
            )

        assertEquals(IntOffset(x = 1104, y = 240), normalOffset)
        assertEquals(IntOffset(x = 48, y = 48), oversizedOffset)
    }
}
