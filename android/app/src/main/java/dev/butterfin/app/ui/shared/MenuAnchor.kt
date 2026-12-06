package dev.butterfin.app.ui.shared

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import dev.butterfin.app.state.AnchorBounds
import kotlin.math.roundToInt

internal class AnchorBoundsRef {
    var coordinates: LayoutCoordinates? = null

    fun snapshot(): AnchorBounds? =
        coordinates
            ?.takeIf { it.isAttached }
            ?.boundsInRoot()
            ?.takeIf { it.width > 0f && it.height > 0f }
            ?.let { AnchorBounds(it.left, it.top, it.right, it.bottom) }
}

internal fun Modifier.captureAnchorBounds(ref: AnchorBoundsRef): Modifier = onPlaced { ref.coordinates = it }

internal fun computeAnchoredMenuOffset(
    anchor: AnchorBounds?,
    menuSize: IntSize,
    viewportSize: IntSize,
    gapPx: Int,
    safeMarginPx: Int,
    preferVerticalPlacement: Boolean,
): IntOffset {
    val maxX = (viewportSize.width - menuSize.width - safeMarginPx).coerceAtLeast(safeMarginPx)
    val maxY = (viewportSize.height - menuSize.height - safeMarginPx).coerceAtLeast(safeMarginPx)

    if (anchor == null) {
        return IntOffset(
            x = maxX,
            y = ((viewportSize.height - menuSize.height) / 2).coerceIn(safeMarginPx, maxY),
        )
    }

    if (preferVerticalPlacement) {
        val rawX = anchor.right.roundToInt() - menuSize.width
        val rawY = anchor.top.roundToInt() - menuSize.height - gapPx
        return IntOffset(
            x = rawX.coerceIn(safeMarginPx, maxX),
            y = rawY.coerceIn(safeMarginPx, maxY),
        )
    }

    val rightX = anchor.right.roundToInt() + gapPx
    val leftX = anchor.left.roundToInt() - menuSize.width - gapPx
    val rawX =
        when {
            rightX + menuSize.width <= viewportSize.width - safeMarginPx -> rightX
            leftX >= safeMarginPx -> leftX
            else -> viewportSize.width - menuSize.width - safeMarginPx
        }
    val rawY = anchor.top.roundToInt()
    return IntOffset(
        x = rawX.coerceIn(safeMarginPx, maxX),
        y = rawY.coerceIn(safeMarginPx, maxY),
    )
}

@Composable
internal fun AnchoredOverlayLayout(
    anchorBounds: AnchorBounds?,
    gap: Dp,
    safeMargin: Dp,
    preferVerticalPlacement: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val gapPx = with(density) { gap.roundToPx() }
    val safeMarginPx = with(density) { safeMargin.roundToPx() }
    Layout(
        content = content,
        modifier = modifier,
    ) { measurables, constraints ->
        val viewportWidth = constraints.maxWidth
        val viewportHeight = constraints.maxHeight
        val measurable =
            measurables.firstOrNull()
                ?: return@Layout layout(viewportWidth, viewportHeight) {}
        val maxChildWidth = (viewportWidth - safeMarginPx * 2).coerceAtLeast(0)
        val maxChildHeight = (viewportHeight - safeMarginPx * 2).coerceAtLeast(0)
        val placeable =
            measurable.measure(
                Constraints(
                    minWidth = 0,
                    maxWidth = maxChildWidth,
                    minHeight = 0,
                    maxHeight = maxChildHeight,
                ),
            )
        val viewportSize = IntSize(viewportWidth, viewportHeight)
        val menuSize = IntSize(placeable.width, placeable.height)
        layout(viewportWidth, viewportHeight) {
            val localAnchor =
                anchorBounds?.let { bounds ->
                    val origin = coordinates?.takeIf { it.isAttached }?.positionInRoot() ?: Offset.Zero
                    AnchorBounds(
                        left = bounds.left - origin.x,
                        top = bounds.top - origin.y,
                        right = bounds.right - origin.x,
                        bottom = bounds.bottom - origin.y,
                    )
                }
            val offset =
                computeAnchoredMenuOffset(
                    anchor = localAnchor,
                    menuSize = menuSize,
                    viewportSize = viewportSize,
                    gapPx = gapPx,
                    safeMarginPx = safeMarginPx,
                    preferVerticalPlacement = preferVerticalPlacement,
                )
            placeable.place(offset)
        }
    }
}
