package pw.komet.app.backend.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.io.encoding.Base64

@Serializable
data class BinaryField(
    @SerialName("\$bin") val base64: String,
) {
    companion object {
        /** Pure Kotlin, so a model built from bytes needs neither the platform nor a device. */
        fun of(bytes: ByteArray): BinaryField = BinaryField(Base64.Default.encode(bytes))
    }
}

