package pw.komet.app.frontend

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import pw.komet.app.backend.session.AccountSession
import pw.komet.app.data.contacts.ContactRepository

val LocalAccountSession = staticCompositionLocalOf<AccountSession> {
    error("No AccountSession in composition")
}

/** [ContactRepository.revision], collected once for the whole signed-in tree. */
val LocalContactsRevision = staticCompositionLocalOf<State<Int>> { mutableIntStateOf(0) }

/**
 * The contacts as composition should read them. The repository is a plain map, so a name
 * resolved after a bubble was drawn would never reach it; reading the revision here makes
 * every caller recompose when names arrive.
 */
@Composable
fun observedContacts(): ContactRepository {
    LocalContactsRevision.current.value
    return LocalAccountSession.current.contacts
}
