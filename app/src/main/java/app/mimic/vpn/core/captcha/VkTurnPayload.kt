package app.mimic.vpn.core.captcha

import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64

/**
 * Значение для `TURN_CREDS|<hash>|<base64>`: JSON с полями `u`, `p`, `urls`
 * в base64. Учётные данные не попадают в логи и профили.
 */
object VkTurnPayload {
    fun encode(hash: String, json: String): String? = runCatching {
        require(CaptchaProtocol.HASH_REGEX.matches(hash))
        require(json.length <= CaptchaProtocol.MAX_TURN_JSON_LENGTH)
        val input = JSONObject(json)
        val username = input.getString("username")
        val credential = input.getString("credential")
        val urls = input.getJSONArray("urls")
        require(username.isNotBlank() && credential.isNotBlank())
        require(urls.length() in 1..16)
        val values = (0 until urls.length()).map { urls.getString(it) }
        require(values.all { it.startsWith("turn:") || it.startsWith("turns:") })
        val payload = JSONObject()
            .put("u", username)
            .put("p", credential)
            .put("urls", JSONArray(values))
        hash + "|" + Base64.getEncoder().encodeToString(payload.toString().toByteArray(Charsets.UTF_8))
    }.getOrNull()
}
