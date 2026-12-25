package pw.opus

internal object NativeOpus {
    init {
        System.loadLibrary("komet_opus_android")
    }

    external fun encoderCreate(sampleRate: Int, channels: Int, application: Int): Long
    external fun lookahead(handle: Long): Int
    external fun encode(handle: Long, pcm: ShortArray, frameSize: Int, out: ByteArray): Int
    external fun encoderDestroy(handle: Long)
}
