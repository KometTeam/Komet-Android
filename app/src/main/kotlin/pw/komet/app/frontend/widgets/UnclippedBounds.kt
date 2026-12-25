package pw.komet.app.frontend.widgets

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInRoot

/**
 * Where a composable really is, not where it is visible.
 *
 * `boundsInRoot()` is clipped by every scrolling parent, so a cell scrolled half out of a
 * list reports the list edge as its own — anything that animates from a captured rectangle
 * then starts from the wrong place. Use this whenever the rectangle outlives the layout
 * pass: overlays, hero flights, tap targets.
 */
fun LayoutCoordinates.unclippedBounds(): Rect =
    Rect(positionInRoot(), Size(size.width.toFloat(), size.height.toFloat()))

/**
 * A value written on every layout pass and read only by gesture handlers. Snapshot state there
 * would cost a state record and an apply notification per row on every frame the rows move —
 * while a keyboard or a panel slides, that is every frame — for a value composition never reads.
 */
class LayoutRef<T>(var value: T)
