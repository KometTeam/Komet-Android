package pw.kometcrypto

/** Mirrors `kc_status`; the codes are part of the C core's public API. */
enum class CryptoStatus(private val code: Int) {
    Ok(0),
    EmptyPassword(-1),
    BadKeyLength(-2),
    NotEncrypted(-3),
    Malformed(-4),
    WrongKey(-5),
    Internal(-6),
    BufferTooSmall(-7),
    InvalidArgument(-8),
    OutOfMemory(-9),
    ;

    companion object {
        fun of(code: Int): CryptoStatus = entries.firstOrNull { it.code == code } ?: Internal
    }
}

class KometCryptoException(val status: CryptoStatus) : RuntimeException(status.name) {
    constructor(code: Int) : this(CryptoStatus.of(code))
}
