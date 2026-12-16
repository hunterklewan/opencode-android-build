package ai.opencode.infinite

import ai.opencode.infinite.runtime.ServerManager
import android.content.Context
import android.content.Intent
import android.os.Environment
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

class ChatFileProvider : FileProvider()

internal fun openChatFile(context: Context, path: String) {
    val opened = runCatching {
        val name = path.replace(Regex(":[0-9]+(?::[0-9]+)?$"), "")
        require(name.isNotBlank())
        val workspace = ServerManager.workspace(context).canonicalFile
        val shared = Environment.getExternalStorageDirectory().canonicalFile
        val requested = File(name)
        val file = if (requested.isAbsolute) requested.canonicalFile else File(workspace, name).canonicalFile
        val root = if (requested.isAbsolute && file.toPath().startsWith(shared.toPath())) shared else workspace
        require(file.toPath().startsWith(root.toPath()) && file.isFile && file.canRead())
        require(!file.toPath().startsWith(File(shared, "Android").toPath()) || file.toPath().startsWith(workspace.toPath()))
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.chat-files", file)
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "text/plain"
        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    if (opened.isFailure) Toast.makeText(context, "เปิดไฟล์ไม่ได้ ตรวจพาธ สิทธิ์อ่าน และแอปสำหรับเปิดไฟล์", Toast.LENGTH_SHORT).show()
}
