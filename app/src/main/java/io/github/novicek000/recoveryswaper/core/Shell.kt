package io.github.novicek000.recoveryswaper.core

import java.io.BufferedReader
import java.io.IOException
import java.io.OutputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class ShellResult(val code: Int, val lines: List<String>) {
    val ok get() = code == 0
    val text get() = lines.joinToString("\n").trim()
}

interface Shell {
    /** Runs [script] in a subshell. Throws [IOException] when the shell is gone. */
    suspend fun run(script: String): ShellResult
}

/**
 * One long-lived root shell, so that the root manager shows a single notice
 * and asks for permission only once.
 */
class ProcessShell(private val command: List<String> = listOf("su")) : Shell {
    private val mutex = Mutex()
    private var process: Process? = null
    private lateinit var input: OutputStream
    private lateinit var output: BufferedReader

    suspend fun hasRoot(): Boolean = try {
        run("id -u").text == "0"
    } catch (_: IOException) {
        false
    }

    override suspend fun run(script: String): ShellResult = mutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                ensureStarted()
                execute(script)
            } catch (e: IOException) {
                process?.destroy()
                process = null
                throw e
            }
        }
    }

    fun close() {
        process?.destroy()
    }

    private fun ensureStarted() {
        if (process?.isAlive == true) return
        val started = ProcessBuilder(command).redirectErrorStream(true).start()
        process = started
        input = started.outputStream
        output = started.inputStream.bufferedReader()
    }

    private fun execute(script: String): ShellResult {
        val mark = "end-${UUID.randomUUID()}"
        input.write("(\n$script\n) </dev/null 2>&1\nprintf '\\n%s %s\\n' $mark \$?\n".toByteArray())
        input.flush()
        val lines = mutableListOf<String>()
        while (true) {
            val line = output.readLine() ?: throw IOException("shell closed: ${lines.lastOrNull().orEmpty()}")
            if (line.startsWith(mark)) {
                return ShellResult(line.substringAfter(' ').trim().toInt(), lines)
            }
            lines += line
        }
    }
}

fun String.shellQuoted(): String = "'" + replace("'", "'\\''") + "'"
