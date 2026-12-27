package app.awo.engine

import android.opengl.GLES30.GL_CLAMP_TO_EDGE
import android.opengl.GLES30.GL_LINEAR
import android.opengl.GLES30.GL_RGBA
import android.opengl.GLES30.GL_RGBA8
import android.opengl.GLES30.GL_TEXTURE0
import android.opengl.GLES30.GL_TEXTURE_2D
import android.opengl.GLES30.GL_TEXTURE_MAG_FILTER
import android.opengl.GLES30.GL_TEXTURE_MIN_FILTER
import android.opengl.GLES30.GL_TEXTURE_WRAP_S
import android.opengl.GLES30.GL_TEXTURE_WRAP_T
import android.opengl.GLES30.GL_UNPACK_ALIGNMENT
import android.opengl.GLES30.GL_UNSIGNED_BYTE
import android.opengl.GLES30.glActiveTexture
import android.opengl.GLES30.glBindTexture
import android.opengl.GLES30.glDeleteTextures
import android.opengl.GLES30.glGenTextures
import android.opengl.GLES30.glPixelStorei
import android.opengl.GLES30.glTexImage2D
import android.opengl.GLES30.glTexParameteri
import app.awo.edit.Subject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.WeakHashMap

/**
 * The people in a picture on the GPU, for any pass that wants to know where they are: portrait blur's sharp subject,
 * Skin tone, editing one part of a photo (edit/Subject.kt, found by data/Subjects.kt).
 *
 * One RGBA texture, each channel 0–1: red is anything of a person, green their skin (face and body), blue their hair,
 * alpha the face's skin alone. It covers the whole upright photo before any crop or turn, as the depth map does, so it
 * is sampled with the same coordinates as the depth map in PortraitShaders (the photo's own 0–1). Linear filtering, so
 * its edges stay soft.
 *
 * Only on the engine's GL thread. A picture's texture is made the first time it is asked for, after
 * `Subjects.attach` has found the people, and freed by [Engine.forget].
 */
internal object SubjectTextures {
    private val made = WeakHashMap<Subject, Int>()

    /** [p]'s people as a texture id, or null when nobody was found (or no one has looked yet). */
    fun of(p: Picture): Int? {
        val s = p.subject ?: return null
        return made.getOrPut(s) { upload(s) }
    }

    /** Frees [p]'s texture, if it has one. */
    fun free(p: Picture) {
        val s = p.subject ?: return
        made.remove(s)?.let { glDeleteTextures(1, intArrayOf(it), 0) }
    }

    private fun upload(s: Subject): Int {
        val a = IntArray(1); glGenTextures(1, a, 0); glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, a[0])
        val b = ByteBuffer.allocateDirect(s.w * s.h * 4).order(ByteOrder.nativeOrder()); b.put(s.rgba()); b.position(0)
        glPixelStorei(GL_UNPACK_ALIGNMENT, 4)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, s.w, s.h, 0, GL_RGBA, GL_UNSIGNED_BYTE, b)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        return a[0]
    }
}
