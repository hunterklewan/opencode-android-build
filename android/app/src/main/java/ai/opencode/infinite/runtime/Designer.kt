package ai.opencode.infinite.runtime

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

internal object Designer {
    private fun prefs(ctx:Context)=ctx.getSharedPreferences("designer",0)
    fun saved(ctx:Context)=prefs(ctx).getString("theme","{}") ?: "{}"

    private fun clean(input:JSONObject):JSONObject {
        val out=JSONObject()
        for (k in listOf("accent","bubble","panel")) if(input.has(k)) {
            val hex=input.getString(k)
            require(hex.matches(Regex("#[0-9a-fA-F]{6}")))
            out.put(k,hex)
        }
        for ((k,range) in mapOf("size" to 13..24,"radius" to 0..32,"speed" to 0..600,"gap" to 0..24))
            if(input.has(k)) out.put(k,input.getInt(k).coerceIn(range))
        return out
    }

    fun handle(ctx:Context,action:String,input:JSONObject):JSONObject {
        val server=ServerManager.state.value
        if(action=="models") {
            val rows=ExtensionApi.request(server,"model").getJSONArray("data")
            val list=JSONArray()
            for(i in 0 until rows.length()) {
                val m=rows.getJSONObject(i)
                list.put(JSONObject().put("providerID",m.getString("providerID")).put("id",m.getString("id"))
                    .put("name",m.optString("name",m.getString("id"))))
            }
            return JSONObject().put("models",list)
        }
        val theme=clean(input.getJSONObject("theme"))
        if(action=="save") {
            check(prefs(ctx).edit().putString("theme",theme.toString()).commit())
            return JSONObject().put("saved",theme)
        }
        require(action=="ask")
        val request=input.getString("request").trim()
        require(request.length in 1..1200)
        val palette=input.optString("palette").take(320)
        val deny=JSONObject().put("action","*").put("resource","*").put("effect","deny")
        val body=JSONObject().put("title","AI Designer").put("permissions",JSONArray().put(deny))
        input.optJSONObject("model")?.let {
            body.put("model",JSONObject().put("providerID",it.getString("providerID")).put("id",it.getString("id")))
        }
        val id=ExtensionApi.request(server,"session",body).getJSONObject("data").getString("id")
        require(id.matches(Regex("[a-zA-Z0-9_-]+")))
        val result=JSONObject()
        try {
            val prompt="""Design a dark OpenCode chat theme. Return ONLY JSON with changed fields and a short Thai reply. Allowed fields: accent (bright link color), bubble (dark user message), panel (dark composer) as #RRGGBB, size 13-24 px, radius 0-32 px, gap 0-24 px paragraph spacing, speed 0-600 ms fade and slide animation (0 off), reply (Thai). No code. Preserve unrequested fields. Current $theme. Reference colors $palette. User: $request"""
            val text=ExtensionApi.request(server,"session/$id/generate",JSONObject().put("prompt",prompt))
                .getJSONObject("data").getString("text")
            val obj=JSONObject(text.substring(text.indexOf('{'),text.lastIndexOf('}')+1))
            result.put("patch",clean(obj)).put("reply",obj.optString("reply").take(400))
        } catch(e:Exception) {
            result.put("error","AI ไม่ส่งธีมที่ใช้ได้ ลองเปลี่ยนโมเดลหรือคำสั่ง")
        } finally {
            if(runCatching { ExtensionApi.request(server,"session/$id",delete=true) }.isFailure)
                result.put("warning","ลบเซสชัน AI Designer ชั่วคราวไม่ได้")
        }
        return result
    }
}
