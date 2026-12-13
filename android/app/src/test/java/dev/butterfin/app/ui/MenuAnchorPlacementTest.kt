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
    fun horizontalPlacementPrefersRightFlipsLeftClampsVerticallyAndHandlesFullWidthRow() {
        val leftAnchor = AnchorBounds(left = 120f, top = 200f, right = 356f, bottom = 554f)
        assertEquals(IntOffset(x = 384, y = 200), place(leftAnchor))

        val rightAnchor = AnchorBounds(left = 1520f, top = 200f, right = 1756f, bottom = 554f)
        val flippedOffset = place(rightAnchor)
        assertEquals(IntOffset(x = 772, y = 200), flippedOffset)
        assertTrue(flippedOffset.x + menuSize.width <= rightAnchor.left.toInt())

        val topAnchor = AnchorBounds(left = 120f, top = 12f, right = 356f, bottom = 366f)
        val bottomAnchor = AnchorBounds(left = 120f, top = 760f, right = 356f, bottom = 1040f)
        assertEquals(IntOffset(x = 384, y = 72), place(topAnchor))
        assertEquals(IntOffset(x = 384, y = 408), place(bottomAnchor))

        val fullWidthRow = AnchorBounds(left = 112f, top = 320f, right = 1808f, bottom = 560f)
        assertEquals(IntOffset(x = 1128, y = 320), place(fullWidthRow))
    }

    @Test
    fun verticalPlacementAnchorsAboveButtonWithEdgeClamping() {
        val pickerSize = IntSize(width = 720, height = 420)
        val audioButton = AnchorBounds(left = 1628f, top = 920f, right = 1716f, bottom = 1008f)
        val rightEdgeButton = AnchorBounds(left = 1820f, top = 920f, right = 1908f, bottom = 1008f)
        val leftEdgeButton = AnchorBounds(left = 96f, top = 920f, right = 184f, bottom = 1008f)
        val topEdgeButton = AnchorBounds(left = 1628f, top = 200f, right = 1716f, bottom = 288f)

        val audioOffset = place(audioButton, menuSize = pickerSize, gapPx = 24, safeMarginPx = 96, preferVerticalPlacement = true)
        assertEquals(IntOffset(x = 996, y = 476), audioOffset)
        assertTrue(audioOffset.y + pickerSize.height < audioButton.top.toInt())
        assertEquals(
            IntOffset(x = 1104, y = 476),
            place(rightEdgeButton, menuSize = pickerSize, gapPx = 24, safeMarginPx = 96, preferVerticalPlacement = true),
        )
        assertEquals(
            IntOffset(x = 96, y = 476),
            place(leftEdgeButton, menuSize = pickerSize, gapPx = 24, safeMarginPx = 96, preferVerticalPlacement = true),
        )
        assertEquals(
            IntOffset(x = 996, y = 96),
            place(topEdgeButton, menuSize = pickerSize, gapPx = 24, safeMarginPx = 96, preferVerticalPlacement = true),
        )
    }

    @Test
    fun fallbackPlacementHandlesNullAnchorAndOversizedViewportClamping() {
        val smallViewport = IntSize(width = 400, height = 300)
        val anchor = AnchorBounds(left = 100f, top = 120f, right = 200f, bottom = 220f)

        assertEquals(IntOffset(x = 1104, y = 240), place(anchor = null, safeMarginPx = 96))
        assertEquals(
            IntOffset(x = 48, y = 48),
            place(anchor = anchor, viewportSize = smallViewport, gapPx = 24, safeMarginPx = 48, preferVerticalPlacement = false),
        )
        assertEquals(
            IntOffset(x = 48, y = 48),
            place(anchor = null, viewportSize = smallViewport, gapPx = 24, safeMarginPx = 48, preferVerticalPlacement = true),
        )
    }

    private fun place(
        anchor: AnchorBounds?,
        menuSize: IntSize = this.menuSize,
        viewportSize: IntSize = viewport,
        gapPx: Int = 28,
        safeMarginPx: Int = 72,
        preferVerticalPlacement: Boolean = false,
    ): IntOffset =
        computeAnchoredMenuOffset(
            anchor = anchor,
            menuSize = menuSize,
            viewportSize = viewportSize,
            gapPx = gapPx,
            safeMarginPx = safeMarginPx,
            preferVerticalPlacement = preferVerticalPlacement,
        )
}
