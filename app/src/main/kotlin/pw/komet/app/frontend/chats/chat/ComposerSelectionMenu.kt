package pw.komet.app.frontend.chats.chat

import android.graphics.Rect as AndroidRect
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import kotlin.math.roundToInt

/** One format the selection menu can put on the text, as it looks right now. */
internal class FormatMenuItem(
    val title: String,
    val active: Boolean,
    val onSelect: () -> Unit,
)

/** The platform's own wording, so the menu reads like every other one on the device. */
internal data class ClipboardLabels(
    val cut: String,
    val copy: String,
    val paste: String,
    val selectAll: String,
)

private class ClipboardActions(
    val copy: (() -> Unit)? = null,
    val cut: (() -> Unit)? = null,
    val paste: (() -> Unit)? = null,
    val selectAll: (() -> Unit)? = null,
)

/**
 * The system floating selection menu with the format items added to it. The platform draws it,
 * so cut/copy/paste look and behave exactly as everywhere else on the device — the original
 * adds its items to `AdaptiveTextSelectionToolbar` the same way.
 *
 * Provided as [androidx.compose.ui.platform.LocalTextToolbar] around the composer only, so
 * text elsewhere in the app keeps the untouched platform menu.
 */
internal class ComposerTextToolbar(
    private val view: View,
    private val labels: ClipboardLabels,
) : TextToolbar {
    /**
     * Asked for at the moment the menu is built rather than handed in, so a toggle refreshes
     * the marks through [ActionMode.invalidate] without waiting for a recomposition.
     */
    var formats: () -> List<FormatMenuItem> = ::emptyList

    private var mode: ActionMode? = null
    private var selection = Rect.Zero
    private var actions = ClipboardActions()

    override var status: TextToolbarStatus = TextToolbarStatus.Hidden
        private set

    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?,
    ) {
        selection = rect
        actions = ClipboardActions(
            copy = onCopyRequested,
            cut = onCutRequested,
            paste = onPasteRequested,
            selectAll = onSelectAllRequested,
        )
        status = TextToolbarStatus.Shown
        val current = mode
        if (current == null) {
            mode = view.startActionMode(Callback(), ActionMode.TYPE_FLOATING)
        } else {
            current.invalidate()
        }
    }

    override fun hide() {
        status = TextToolbarStatus.Hidden
        mode?.finish()
        mode = null
    }

    /**
     * Deliberate deviation: the original puts its format items in front of the platform's
     * own. Here cut/copy/paste stay on the bar, where the hand expects them, and the formats
     * sit under the overflow — they are the rarer intent, and there are five of them.
     */
    private fun fill(menu: Menu) {
        fun onBar(item: MenuItem) = item.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        actions.cut?.let { onBar(menu.add(Menu.NONE, CUT_ID, CUT_ID, labels.cut)) }
        actions.copy?.let { onBar(menu.add(Menu.NONE, COPY_ID, COPY_ID, labels.copy)) }
        actions.paste?.let { onBar(menu.add(Menu.NONE, PASTE_ID, PASTE_ID, labels.paste)) }
        actions.selectAll?.let {
            onBar(menu.add(Menu.NONE, SELECT_ALL_ID, SELECT_ALL_ID, labels.selectAll))
        }
        formats().forEachIndexed { index, format ->
            val title = if (format.active) "$ACTIVE_MARK${format.title}" else format.title
            menu.add(Menu.NONE, FORMAT_ID + index, CLIPBOARD_ITEMS + index, title)
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        }
    }

    private inner class Callback : ActionMode.Callback2() {
        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
            fill(menu)
            return true
        }

        override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
            menu.clear()
            fill(menu)
            return true
        }

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
            val format = formats().getOrNull(item.itemId - FORMAT_ID)
            if (format != null) {
                format.onSelect()
                mode.invalidate()
                return true
            }
            when (item.itemId) {
                CUT_ID -> actions.cut?.invoke()
                COPY_ID -> actions.copy?.invoke()
                PASTE_ID -> actions.paste?.invoke()
                SELECT_ALL_ID -> {
                    actions.selectAll?.invoke()
                    mode.invalidate()
                    return true
                }
                else -> return false
            }
            mode.finish()
            return true
        }

        override fun onDestroyActionMode(mode: ActionMode) {
            this@ComposerTextToolbar.mode = null
            status = TextToolbarStatus.Hidden
        }

        /** Compose hands the selection in the coordinates the platform toolbar expects. */
        override fun onGetContentRect(mode: ActionMode, view: View, outRect: AndroidRect) {
            outRect.set(
                selection.left.roundToInt(),
                selection.top.roundToInt(),
                selection.right.roundToInt(),
                selection.bottom.roundToInt(),
            )
        }
    }

    private companion object {
        const val CUT_ID = 0
        const val COPY_ID = 1
        const val PASTE_ID = 2
        const val SELECT_ALL_ID = 3
        const val CLIPBOARD_ITEMS = 4

        /** Format ids start past the clipboard ones and run in the order of the list. */
        const val FORMAT_ID = 100
        const val ACTIVE_MARK = "✓ "
    }
}
