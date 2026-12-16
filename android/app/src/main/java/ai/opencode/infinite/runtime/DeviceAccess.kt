package ai.opencode.infinite.runtime

import android.content.Context
import ai.opencode.infinite.Diagnostics
import java.io.File
import java.util.concurrent.TimeUnit

internal object DeviceAccess {
    private fun bin(ctx: Context) = File(ctx.filesDir, "device-bin")

    @Synchronized
    fun prepare(ctx: Context): File {
        val dir = bin(ctx)
        check(dir.isDirectory || dir.mkdirs())
        for (name in listOf("rish_shizuku.dex", "rish")) {
            val target = File(dir, name)
            val stage = File.createTempFile("rish-", ".tmp", dir)
            try {
                ctx.assets.open("device/$name").use { input ->
                    stage.outputStream().use { input.copyTo(it) }
                }
                check(stage.setReadOnly())
                if (name == "rish") check(stage.setExecutable(true, true))
                check(stage.renameTo(target))
            } finally {
                stage.delete()
            }
        }
        return dir
    }

    fun checkFiles(ctx: Context): String = runCatching {
        check(ServerManager.sharedStorageGranted(ctx)) { "ยังไม่ได้อนุญาตไฟล์" }
        val dir = ServerManager.workspace(ctx)
        val probe = File.createTempFile(".oc-test-", ".tmp", dir)
        try {
            probe.writeText("OpenCode")
            check(probe.readText() == "OpenCode")
        } finally {
            check(probe.delete()) { "ลบไฟล์ทดสอบไม่ได้" }
        }
        "สร้าง อ่าน และลบไฟล์สำเร็จใน $dir"
    }.getOrElse { "ทดสอบไฟล์ไม่ผ่าน ${it.message}" }
        .also { Diagnostics.log("access", it) }

    fun checkShell(ctx: Context): String = runCatching {
        val script = File(prepare(ctx), "rish")
        val pb = ProcessBuilder(script.path, "-c", "id -u").redirectErrorStream(true)
        pb.environment()["PATH"] = "/system/bin"
        val child = pb.start()
        child.outputStream.close()
        try {
            if (!child.waitFor(55, TimeUnit.SECONDS)) error("หมดเวลารออนุญาต")
            val output = child.inputStream.bufferedReader().use { it.readText().trim() }
            val uid = output.lineSequence().map { it.trim() }.lastOrNull { it == "2000" || it == "0" }
            when {
                child.exitValue() == 0 && uid != null -> "Shizuku พร้อมใช้งาน (UID $uid)"
                output.contains("Permission denied", true) -> "Shizuku ปฏิเสธสิทธิ์ ตรวจในแอป Shizuku"
                else -> "ตรวจว่า Shizuku เริ่มทำงานแล้ว (exit ${child.exitValue()}) " + output.take(150)
            }
        } finally {
            if (child.isAlive) child.destroyForcibly()
        }
    }.getOrElse { "ทดสอบ Shizuku ไม่ผ่าน ${it.message}" }
        .also { Diagnostics.log("access", it) }
}
