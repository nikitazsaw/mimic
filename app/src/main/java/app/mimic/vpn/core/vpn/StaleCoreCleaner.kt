package app.mimic.vpn.core.vpn

import android.content.Context
import android.os.Process
import java.io.File

/**
 * Убирает зависшие дочерние ядра протоколов своего UID (например, после
 * аварийного завершения приложения): процессы, чей исполняемый файл лежит в
 * `nativeLibraryDir` и называется `librovs.so`, `libmimic-jorey.so`,
 * `libtots.so` или `libmrtt.so`.
 */
object StaleCoreCleaner {
    private val CORE_NAMES = setOf("librovs.so", "libmimic-jorey.so", "libtots.so", "libmrtt.so")

    fun killStaleCores(context: Context) {
        val nativeDir = File(context.applicationInfo.nativeLibraryDir).absolutePath + File.separator
        val myUid = Process.myUid()
        val myPid = Process.myPid()
        val procDirs = runCatching { File("/proc").listFiles() }.getOrNull() ?: return
        for (dir in procDirs) {
            val pid = dir.name.toIntOrNull() ?: continue
            if (pid == myPid) continue
            val cmdline = runCatching { File(dir, "cmdline").readBytes() }.getOrNull() ?: continue
            if (cmdline.isEmpty()) continue
            val executable = String(cmdline, Charsets.UTF_8).substringBefore('\u0000').trim()
            if (!executable.startsWith(nativeDir)) continue
            if (executable.substringAfterLast('/') !in CORE_NAMES) continue
            if (readUid(dir) != myUid) continue
            runCatching { Process.killProcess(pid) }
        }
    }

    private fun readUid(procDir: File): Int? {
        val lines = runCatching { File(procDir, "status").readLines() }.getOrNull() ?: return null
        val uidLine = lines.firstOrNull { it.startsWith("Uid:") } ?: return null
        return uidLine.substringAfter("Uid:").trim().split(Regex("\\s+")).firstOrNull()?.toIntOrNull()
    }
}
