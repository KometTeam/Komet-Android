package pw.komet.app.ui.format

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import pw.komet.app.R

/** The original's `formatBytes`: whole bytes, then one decimal in KB, MB and GB. */
@Composable
fun formatBytes(value: Long): String = when {
    value < 1024L -> stringResource(R.string.size_bytes, value.coerceAtLeast(0L))
    value < 1024L * 1024L -> stringResource(R.string.size_kilobytes, value / 1024.0)
    value < 1024L * 1024L * 1024L -> stringResource(R.string.size_megabytes, value / 1024.0 / 1024.0)
    else -> stringResource(R.string.size_gigabytes, value / 1024.0 / 1024.0 / 1024.0)
}
