package tech.nishitrk.lights

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import tech.nishitrk.lights.logic.House
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class SignedOut : IOException("Sign in again: Frame wants a token or your Cloudflare sign-in has run out.")
class ServerError(msg: String) : IOException(msg)
class Conflict(val house: House) : IOException("The house was changed on another device.")

/**
 * Talks to bridge.py on Frame: http://<pi>:8090 at home, or https://lights.example through the Cloudflare tunnel
 * (then every request carries the CF_Authorization cookie from SignIn; a redirect means sign in again).
 */
object Api {
  val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }
  private lateinit var prefs: android.content.SharedPreferences
  var demoHost: String? = null

  fun init(ctx: Context) { prefs = ctx.getSharedPreferences("lights", Context.MODE_PRIVATE) }

  var host: String
    get() = demoHost ?: prefs.getString("host", null) ?: ""
    set(v) = prefs.edit().putString("host", v.trim().trimEnd('/')).apply()
  var token: String?
    get() = prefs.getString("token", null)
    set(v) = prefs.edit().apply { if (v.isNullOrBlank()) remove("token") else putString("token", v) }.apply()
  var cookie: String?
    get() = prefs.getString("cf_auth", null)
    set(v) = prefs.edit().apply { if (v == null) remove("cf_auth") else putString("cf_auth", v) }.apply()

  private fun open(path: String, method: String): HttpURLConnection {
    if (host.isBlank()) throw IOException("Can't reach Frame. Add its address in Settings.")
    val c = URL(host + path).openConnection() as HttpURLConnection
    c.requestMethod = method
    c.instanceFollowRedirects = false
    c.connectTimeout = 10_000; c.readTimeout = 20_000
    token?.let { c.setRequestProperty("Authorization", "Bearer $it") }
    cookie?.let { c.setRequestProperty("Cookie", "CF_Authorization=$it") }
    c.setRequestProperty("X-Lights-Client", "LightsApp-Android")
    return c
  }

  private fun read(c: HttpURLConnection): String {
    val code = try { c.responseCode } catch (e: IOException) { throw IOException("Can't reach Frame. Check your Wi-Fi or the Pi.") }
    val type = c.contentType ?: ""
    if (code in 300..399) throw SignedOut()
    val body = (if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.readText() ?: ""
    if (!type.contains("json")) {
      if (code < 400 || code == 401 || code == 403) throw SignedOut()
      throw ServerError(if (code >= 500 && code != 500) "Frame didn't answer. Is the Pi on?" else "HTTP $code")
    }
    if (code == 401) throw SignedOut()
    if (code == 409) {
      val h = runCatching { json.decodeFromJsonElement(House.serializer(), json.parseToJsonElement(body).jsonObject["house"]!!) }.getOrNull()
      if (h != null) throw Conflict(h)
    }
    if (code >= 400) {
      val msg = runCatching { json.parseToJsonElement(body).jsonObject["error"]?.jsonPrimitive?.content }.getOrNull()
      throw ServerError(msg ?: "HTTP $code")
    }
    return body
  }

  suspend fun text(method: String, path: String, body: Any? = null): String = withContext(Dispatchers.IO) {
    val c = open(path, method)
    if (body != null || method == "POST" || method == "PUT" || method == "PATCH") {
      val bytes = (if (body is JsonElement) body else toJson(body ?: emptyMap<String, Any?>())).toString().toByteArray()
      c.doOutput = true
      c.setRequestProperty("Content-Type", "application/json")
      c.setFixedLengthStreamingMode(bytes.size)
      c.outputStream.use { it.write(bytes) }
    }
    read(c)
  }

  suspend inline fun <reified T> get(path: String): T = json.decodeFromString(text("GET", path))
  suspend inline fun <reified T> call(method: String, path: String, body: Any?): T = json.decodeFromString(text(method, path, body))
  suspend fun fire(method: String, path: String, body: Any? = null) { text(method, path, body) }

  @Suppress("UNCHECKED_CAST")
  fun toJson(v: Any?): JsonElement = when (v) {
    null -> JsonNull
    is JsonElement -> v
    is String -> JsonPrimitive(v)
    is Number -> JsonPrimitive(v)
    is Boolean -> JsonPrimitive(v)
    is Map<*, *> -> JsonObject((v as Map<String, Any?>).filterValues { it != null }.mapValues { toJson(it.value) })
    is Iterable<*> -> JsonArray(v.map { toJson(it) })
    else -> JsonPrimitive(v.toString())
  }
}
