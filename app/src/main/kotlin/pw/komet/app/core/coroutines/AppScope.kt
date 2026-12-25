package pw.komet.app.core.coroutines

import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Never cancelled: for work that must outlive every screen and account session. */
object AppScope : CoroutineScope {
    override val coroutineContext = SupervisorJob() + Dispatchers.Default + CoroutineName("app") + LoggedFailures
}
