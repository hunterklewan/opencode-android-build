package ai.opencode.infinite.runtime

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

internal object Designer {
    private fun prefs(ctx:Context)=ctx.getSharedPreferences("designer",0)
    fun saved(ctx:Context)=prefs(ctx).getString("theme","{}") ?: "{}"

    private fun clean(input:JSONObject):JSONObject {
        val out=JSONObject()
        if(input.optString("preset")=="winter") out.put("preset","winter")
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
        val body=JSONObject()
        input.optJSONObject("model")?.let {
            body.put("model",JSONObject().put("providerID",it.getString("providerID")).put("id",it.getString("id")))
        }
        val result=JSONObject()
        try {
            val prompt="""Design a dark OpenCode chat theme. Return ONLY JSON with changed fields and a short Thai reply. Allowed fields: accent (bright link color), bubble (dark user message), panel (dark composer) as #RRGGBB, size 13-24 px, radius 0-32 px, gap 0-24 px paragraph spacing, speed 0-600 ms fade and slide animation (0 off), reply (Thai). No code. Preserve unrequested fields. Current $theme. Reference colors $palette. User: $request"""
            body.put("prompt",prompt)
            val response=ExtensionApi.request(server,"experimental/generate/text",body)
            val text=response.getJSONObject("data").getString("text").substringAfterLast("</think>")
            val start=text.indexOf('{')
            val end=text.lastIndexOf('}')
            if(start<0 || end<=start) return result.put("error","โมเดลตอบกลับโดยไม่มี JSON ธีม")
            val obj=JSONObject(text.substring(start,end+1))
            val source=obj.optJSONObject("theme") ?: obj.optJSONObject("patch") ?: obj
            val patch=JSONObject()
            for(k in listOf("accent","bubble","panel","size","radius","gap","speed")) {
                if(!source.has(k)) continue
                val value=source.optString(k).trim()
                val normalized=when {
                    value.matches(Regex("[a-fA-F0-9]{6}")) && k in listOf("accent","bubble","panel") -> "#$value"
                    k in listOf("size","radius","gap","speed") -> value.removeSuffix("px").removeSuffix("ms").trim()
                    else -> value
                }
                runCatching { patch.put(k,clean(JSONObject().put(k,normalized)).get(k)) }
            }
            if(patch.length()==0) return result.put("error","ไม่มีค่าธีมที่รองรับในคำตอบ")
            result.put("patch",patch).put("reply",obj.optString("reply").take(400))
        } catch(e:Exception) {
            val reason=when {
                e is java.net.SocketTimeoutException -> "หมดเวลารอคำตอบ"
                e is org.json.JSONException -> "อ่าน JSON จากเซิร์ฟเวอร์หรือโมเดลไม่ได้"
                e.message?.matches(Regex("HTTP [0-9]{3}"))==true -> e.message+" · ตรวจโมเดลและผู้ให้บริการ"
                else -> "เชื่อมต่อบริการสร้างธีมไม่ได้"
            }
            result.put("error",reason)
        }
        return result
    }
}
