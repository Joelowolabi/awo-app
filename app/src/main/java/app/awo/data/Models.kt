package app.awo.data

import android.content.Context
import kotlinx.coroutines.asCoroutineDispatcher
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.Executors

/**
 * What the models inside the app share (data/DepthModel.kt, data/Subjects.kt, data/Outlines.kt; tools/models.py): one thread of their
 * own, so they never run at once and fight for the processor, and their files read straight from the APK, where they are
 * kept uncompressed.
 */
internal object Models {
    /** The models' own thread. */
    val thread = Executors.newSingleThreadExecutor { Thread(it, "awo-models").apply { isDaemon = true } }.asCoroutineDispatcher()

    /** Processor threads for a model that runs there: the phone's big cores. */
    const val THREADS = 4

    /** Whether the phone has little memory to spare just now: then one model at a time. */
    fun tight(context: Context): Boolean {
        val m = android.app.ActivityManager.MemoryInfo(); context.getSystemService(android.app.ActivityManager::class.java).getMemoryInfo(m)
        return m.lowMemory || m.availMem - m.threshold < 1_200_000_000L
    }

    /**
     * The model at [asset], ready to run on the processor. Each file says it may run in half precision (tools/models.py),
     * so on a chip that can, the phone's, it takes about half the time; on the emulator it runs in full, with the same answer.
     */
    fun open(context: Context, asset: String) = Interpreter(load(context, asset), Interpreter.Options().setNumThreads(THREADS))

    /** The model at [asset], mapped from the APK rather than copied. */
    private fun load(context: Context, asset: String): MappedByteBuffer = context.assets.openFd(asset).use { fd ->
        FileInputStream(fd.fileDescriptor).channel.use { it.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength) }
    }
}
