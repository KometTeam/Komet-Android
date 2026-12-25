package pw.komet.app.data.media.note

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.Matrix
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * The EGL side of the note pipeline, the original's `EglCore`. Two configs, because the two
 * outputs disagree: the preview must NOT be recordable — its buffers would get video-encoder
 * usage and stop sampling as a picture, drawing black — while MediaRecorder's input surface
 * must be. The screen config also allows a 1×1 pbuffer, which keeps the context current
 * while no preview is on screen: the camera runs from the moment note mode opens, and the
 * preview only appears once recording does.
 */
internal class EglCore {
    val display: EGLDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    val screenConfig: EGLConfig
    val recordConfig: EGLConfig
    val context: EGLContext

    init {
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) { "eglInitialize failed" }
        screenConfig = chooseConfig(recordable = false)
        recordConfig = chooseConfig(recordable = true)
        context = EGL14.eglCreateContext(
            display,
            screenConfig,
            EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE),
            0,
        )
        check(context != EGL14.EGL_NO_CONTEXT) { "eglCreateContext failed: ${EGL14.eglGetError()}" }
    }

    private fun chooseConfig(recordable: Boolean): EGLConfig {
        val surfaces = if (recordable) EGL14.EGL_WINDOW_BIT else EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT
        val attributes = mutableListOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, surfaces,
        )
        if (recordable) attributes += listOf(EGL_RECORDABLE_ANDROID, 1)
        attributes += EGL14.EGL_NONE
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        EGL14.eglChooseConfig(display, attributes.toIntArray(), 0, configs, 0, 1, count, 0)
        return checkNotNull(configs[0]) { "no EGL config (recordable=$recordable)" }
    }

    fun window(surface: Surface, recordable: Boolean): NoteEglSurface {
        val created = EGL14.eglCreateWindowSurface(
            display,
            if (recordable) recordConfig else screenConfig,
            surface,
            intArrayOf(EGL14.EGL_NONE),
            0,
        )
        check(created != EGL14.EGL_NO_SURFACE) { "eglCreateWindowSurface failed: ${EGL14.eglGetError()}" }
        return NoteEglSurface(this, created)
    }

    fun pbuffer(): NoteEglSurface {
        val created = EGL14.eglCreatePbufferSurface(
            display,
            screenConfig,
            intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE),
            0,
        )
        check(created != EGL14.EGL_NO_SURFACE) { "eglCreatePbufferSurface failed: ${EGL14.eglGetError()}" }
        return NoteEglSurface(this, created)
    }

    fun release() {
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroyContext(display, context)
        EGL14.eglReleaseThread()
        EGL14.eglTerminate(display)
    }

    private companion object {
        const val EGL_RECORDABLE_ANDROID = 0x3142
    }
}

internal class NoteEglSurface(private val core: EglCore, private val surface: EGLSurface) {
    private val size = IntArray(1)

    /** Read on every frame: a view may resize the buffers it hands out at any time. */
    val width: Int get() = query(EGL14.EGL_WIDTH)
    val height: Int get() = query(EGL14.EGL_HEIGHT)

    private fun query(what: Int): Int {
        EGL14.eglQuerySurface(core.display, surface, what, size, 0)
        return size[0]
    }

    fun makeCurrent() {
        EGL14.eglMakeCurrent(core.display, surface, surface, core.context)
    }

    fun swap() {
        EGL14.eglSwapBuffers(core.display, surface)
    }

    fun presentAt(nanos: Long) {
        EGLExt.eglPresentationTimeANDROID(core.display, surface, nanos)
    }

    fun release() {
        EGL14.eglDestroySurface(core.display, surface)
    }
}

/**
 * Draws the camera's external texture into a square target: the central square of the frame,
 * turned upright by the SurfaceTexture's own transform and mirrored for the front camera —
 * the original's `OesProgram`, shader and matrices unchanged.
 */
internal class OesProgram {
    private val program = link(VERTEX_SHADER, FRAGMENT_SHADER)
    private val position = GLES20.glGetAttribLocation(program, "aPosition")
    private val texCoord = GLES20.glGetAttribLocation(program, "aTexCoord")
    private val texMatrix = GLES20.glGetUniformLocation(program, "uTexMatrix")
    private val sampler = GLES20.glGetUniformLocation(program, "sTexture")
    private val quad = floats(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
    private val coords = floats(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)
    private val mirrorMatrix = FloatArray(16)
    private val cropMatrix = FloatArray(16)
    private val mirrored = FloatArray(16)
    private val full = FloatArray(16)

    fun createTexture(): Int {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        val id = ids[0]
        val target = GLES11Ext.GL_TEXTURE_EXTERNAL_OES
        GLES20.glBindTexture(target, id)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        return id
    }

    fun draw(texture: Int, transform: FloatArray, frameWidth: Int, frameHeight: Int, mirror: Boolean) {
        Matrix.setIdentityM(mirrorMatrix, 0)
        if (mirror) {
            Matrix.translateM(mirrorMatrix, 0, 0.5f, 0.5f, 0f)
            Matrix.scaleM(mirrorMatrix, 0, -1f, 1f, 1f)
            Matrix.translateM(mirrorMatrix, 0, -0.5f, -0.5f, 0f)
        }
        val width = frameWidth.toFloat()
        val height = frameHeight.toFloat()
        Matrix.setIdentityM(cropMatrix, 0)
        Matrix.translateM(cropMatrix, 0, 0.5f, 0.5f, 0f)
        if (width >= height) {
            Matrix.scaleM(cropMatrix, 0, height / width, 1f, 1f)
        } else {
            Matrix.scaleM(cropMatrix, 0, 1f, width / height, 1f)
        }
        Matrix.translateM(cropMatrix, 0, -0.5f, -0.5f, 0f)
        Matrix.multiplyMM(mirrored, 0, transform, 0, mirrorMatrix, 0)
        Matrix.multiplyMM(full, 0, cropMatrix, 0, mirrored, 0)

        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
        GLES20.glUniform1i(sampler, 0)
        GLES20.glUniformMatrix4fv(texMatrix, 1, false, full, 0)
        GLES20.glEnableVertexAttribArray(position)
        GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glEnableVertexAttribArray(texCoord)
        GLES20.glVertexAttribPointer(texCoord, 2, GLES20.GL_FLOAT, false, 0, coords)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(position)
        GLES20.glDisableVertexAttribArray(texCoord)
    }

    fun release() {
        GLES20.glDeleteProgram(program)
    }

    private fun floats(vararg values: Float): FloatBuffer =
        ByteBuffer.allocateDirect(values.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(values)
            position(0)
        }

    private fun link(vertex: String, fragment: String): Int {
        val linked = GLES20.glCreateProgram()
        GLES20.glAttachShader(linked, compile(GLES20.GL_VERTEX_SHADER, vertex))
        GLES20.glAttachShader(linked, compile(GLES20.GL_FRAGMENT_SHADER, fragment))
        GLES20.glLinkProgram(linked)
        val status = IntArray(1)
        GLES20.glGetProgramiv(linked, GLES20.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES20.glGetProgramInfoLog(linked)
            GLES20.glDeleteProgram(linked)
            error("link failed: $log")
        }
        return linked
    }

    private fun compile(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            error("compile failed: $log")
        }
        return shader
    }

    private companion object {
        const val VERTEX_SHADER = """
            attribute vec4 aPosition;
            attribute vec4 aTexCoord;
            uniform mat4 uTexMatrix;
            varying vec2 vTex;
            void main() {
                gl_Position = aPosition;
                vTex = (uTexMatrix * aTexCoord).xy;
            }
        """
        const val FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vTex;
            uniform samplerExternalOES sTexture;
            void main() {
                gl_FragColor = vec4(texture2D(sTexture, vTex).rgb, 1.0);
            }
        """
    }
}
