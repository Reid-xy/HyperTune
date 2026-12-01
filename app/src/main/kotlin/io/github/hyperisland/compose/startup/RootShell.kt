package io.github.hyperisland.compose.startup

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

internal data class ShellResult(
    val stdout: String = "",
    val stderr: String = "",
    val exitCode: Int = -1,
    val timedOut: Boolean = false,
    val launchFailed: Boolean = false,
) {
    val isSuccess: Boolean
        get() = !timedOut && !launchFailed && exitCode == 0
}

internal interface ShellRunner {
    fun run(command: String, timeoutMillis: Long): ShellResult
}

/**
 * 一次性 Root shell。检查阶段只执行固定的只读命令，不保持长期后台 Root 进程。
 * stdout / stderr 同时消费，避免管道写满后等待超时；超时和中断都会销毁进程。
 */
internal object RootShell : ShellRunner {
    override fun run(command: String, timeoutMillis: Long): ShellResult {
        val process = try {
            ProcessBuilder("su", "-c", command).start()
        } catch (_: IOException) {
            return ShellResult(launchFailed = true)
        } catch (error: SecurityException) {
            return ShellResult(stderr = error.message.orEmpty(), launchFailed = true)
        }

        val stdout = StringBuilder()
        val stderr = StringBuilder()
        val stdoutThread = thread(start = true, isDaemon = true, name = "hypertune-su-out") {
            runCatching {
                process.inputStream.bufferedReader().use { reader -> stdout.append(reader.readText()) }
            }
        }
        val stderrThread = thread(start = true, isDaemon = true, name = "hypertune-su-err") {
            runCatching {
                process.errorStream.bufferedReader().use { reader -> stderr.append(reader.readText()) }
            }
        }

        var interrupted = false
        return try {
            if (!process.waitFor(timeoutMillis, TimeUnit.MILLISECONDS)) {
                process.destroy()
                if (process.isAlive) process.destroyForcibly()
                ShellResult(
                    stdout = stdout.toString(),
                    stderr = stderr.toString(),
                    timedOut = true,
                )
            } else {
                stdoutThread.join(1_000)
                stderrThread.join(1_000)
                ShellResult(
                    stdout = stdout.toString(),
                    stderr = stderr.toString(),
                    exitCode = process.exitValue(),
                )
            }
        } catch (_: InterruptedException) {
            interrupted = true
            process.destroy()
            if (process.isAlive) process.destroyForcibly()
            ShellResult(stdout = stdout.toString(), stderr = stderr.toString())
        } finally {
            if (interrupted) Thread.currentThread().interrupt()
            if (process.isAlive) process.destroyForcibly()
            runCatching { process.outputStream.close() }
        }
    }
}
