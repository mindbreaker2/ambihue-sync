package io.github.doc_clemens.ambihue
import org.json.JSONArray
import org.json.JSONObject

object TvInfo {
    val diagonalInch: Int? = null
    fun widthCm(diagonal: Int): Int = diagonal
}

class Hue(private val names: Map<Int, String>, private val gradients: Map<String, String> = emptyMap(),
          private val failure: String? = null) {
    data class Area(val id: String, val name: String, val channels: JSONArray)
    data class Resp(val code: Int, val body: String)
    fun req(method: String, path: String): Resp {
        check(method == "GET")
        val owner = JSONObject().put("rid", "device-one").put("rtype", "device")
        val data = when(path.substringAfterLast('/')) {
            "entertainment" -> if (failure == "missing") JSONArray() else JSONArray().put(JSONObject().put("id","lamp-one").put("owner",owner))
            "device" -> JSONArray().put(JSONObject().put("id","device-one").put("metadata",JSONObject().put("name",names[1] ?: "Regular")))
            "light" -> JSONArray().put(JSONObject().put("id","light-one").put("owner",owner).apply {
                if (gradients.isNotEmpty()) put("gradient",JSONObject().put("points_capable",3))
            })
            else -> error("unknown resource")
        }
        val payload = JSONObject().put("data",data)
        if (failure != "errors_absent") payload.put("errors",if (failure == "rest_error") JSONArray().put(JSONObject()) else JSONArray())
        return Resp(if (failure == "http") 503 else 200,payload.toString())
    }
}
