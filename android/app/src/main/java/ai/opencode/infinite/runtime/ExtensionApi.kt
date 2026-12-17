package ai.opencode.infinite.runtime

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

internal object ExtensionApi {
    internal fun request(server:ServerState,path:String,body:JSONObject?=null,delete:Boolean=false):JSONObject {
        val current=ServerManager.state.value
        check(current.running && server.generation==current.generation && current.port==server.port)
        val c=URL("http://127.0.0.1:${server.port}/api/$path").openConnection() as HttpURLConnection
        try {
            c.instanceFollowRedirects=false
            c.connectTimeout=4000
            c.readTimeout=if(body==null) 12000 else 90000
            c.setRequestProperty("Authorization","Basic ${ServerManager.authToken()}")
            if(delete) c.requestMethod="DELETE"
            if(body!=null) {
                c.requestMethod="POST"
                c.doOutput=true
                c.setRequestProperty("Content-Type","application/json")
                c.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            if(c.responseCode !in 200..299) error("HTTP ${c.responseCode}")
            if(delete) return JSONObject()
            return c.inputStream.bufferedReader().use { r ->
                val buf=CharArray(8192)
                val text=StringBuilder()
                while(true) {
                    val n=r.read(buf)
                    if(n<0) break
                    check(text.length+n<=2_000_000)
                    text.append(buf,0,n)
                }
                JSONObject(text.toString())
            }
        } finally { c.disconnect() }
    }
}
