package org.openbanners.app.together

import org.junit.Assume.assumeTrue
import java.io.File
import java.util.concurrent.TimeUnit

/** Runs tools/together-interop/interop.mjs (the website's own JS) with node; tests are skipped without node or the website source. */
object NodeInterop {
    val script: File = listOf(File("../tools/together-interop/interop.mjs"), File("tools/together-interop/interop.mjs")).firstOrNull { it.exists() }?.absoluteFile
        ?: File("../tools/together-interop/interop.mjs")

    val node: String? = listOf("/usr/bin/node", "/usr/local/bin/node").firstOrNull { File(it).canExecute() }
        ?: runCatching { ProcessBuilder("node", "--version").start().waitFor(); "node" }.getOrNull()

    private val websiteAvailable: Boolean = listOfNotNull(System.getenv("OB_WEBSITE_SRC"), "/mnt/ssd/michael/tmp/ob-app-ref", System.getProperty("user.home") + "/openbanners-src")
        .any { File(it, "src/bannerTogetherLiveCrypto.js").exists() }

    fun assumeAvailable() {
        assumeTrue("node not installed", node != null)
        assumeTrue("interop script missing", script.exists())
        assumeTrue("website source not found", websiteAvailable)
    }

    fun run(command: String, input: String = ""): String {
        val process = ProcessBuilder(node, script.path, command).redirectError(ProcessBuilder.Redirect.INHERIT).start()
        process.outputStream.use { it.write(input.toByteArray()) }
        val out = process.inputStream.bufferedReader().readText()
        check(process.waitFor(60, TimeUnit.SECONDS)) { "node timed out" }
        check(process.exitValue() == 0) { "node failed: " + process.exitValue() }
        return out
    }

    /** Starts the website's signalling server (server/banner-together-signal.mjs) on a free port. */
    class SignalServer : AutoCloseable {
        private val process: Process = ProcessBuilder(node, script.path, "serve").redirectError(ProcessBuilder.Redirect.INHERIT).start()
        val port: Int

        init {
            val line = process.inputStream.bufferedReader().readLine() ?: error("signal server did not start")
            port = Regex("\"port\":(\\d+)").find(line)!!.groupValues[1].toInt()
        }

        val base: String get() = "http://127.0.0.1:$port" + LiveSignalingApi.BASE_PATH

        override fun close() {
            runCatching { process.outputStream.close() }
            if (!process.waitFor(5, TimeUnit.SECONDS)) process.destroyForcibly()
        }
    }
}
