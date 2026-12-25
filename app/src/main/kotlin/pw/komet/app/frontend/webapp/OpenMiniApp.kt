package pw.komet.app.frontend.webapp

import pw.komet.app.data.webapp.EntryApp
import pw.komet.app.frontend.widgets.ScreenNavigator

/**
 * Opens [botId]'s mini app over the current screen (the original's `openMiniApp`); [chatId] is
 * the chat it was opened from, which the signed launch data carries, [startParam] the
 * `startapp` payload.
 */
fun ScreenNavigator.openMiniApp(
    botId: Long,
    title: String,
    entryPoint: String = WebAppEntryPoint.WEB_APP,
    chatId: Long? = null,
    startParam: String? = null,
) {
    if (botId <= 0L) return
    push("WebApp") {
        WebAppScreen(title = title, entryPoint = entryPoint, onClose = { pop() }) { apps ->
            apps.launch(botId, startParam, chatId)
        }
    }
}

/** One of the apps settings opens by itself, its bot named by the server's config. */
fun ScreenNavigator.openEntryApp(app: EntryApp, title: String) {
    push("WebApp") {
        WebAppScreen(title = title, entryPoint = WebAppEntryPoint.SETTINGS, onClose = { pop() }) { apps ->
            apps.launch(apps.entryAppId(app))
        }
    }
}
