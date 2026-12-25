package pw.komet.app.core.push

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import pw.komet.app.backend.Api

/**
 * Whether any screen of the app is visible. A process started for the background connection,
 * a notification action or a reboot begins invisible — and therefore in background mode.
 */
object AppVisibility {
    private val _visible = MutableStateFlow(false)
    val visible: StateFlow<Boolean> = _visible.asStateFlow()

    fun install(onChange: (Boolean) -> Unit) {
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) = change(true)
            override fun onStop(owner: LifecycleOwner) = change(false)

            private fun change(value: Boolean) {
                _visible.value = value
                Api.setBackground(!value)
                onChange(value)
            }
        })
    }
}
