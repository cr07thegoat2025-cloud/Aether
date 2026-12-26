package com.aether.chat.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.time.OffsetDateTime
import java.util.concurrent.Executors

/**
 * Tiny Supabase client. Talks to the Postgres functions created by
 * `supabase/schema.sql` over plain HTTPS — no SDK, no Gradle plugin.
 *
 * Every call takes the session token, so the server never trusts the client
 * beyond "here is my token". All methods except [async] block: call them from
 * a worker thread.
 */
object Cloud {

    private const val PREFS = "aether_cloud"
    private const val KEY_URL = "url"
    private const val KEY_ANON = "anon"
    private const val KEY_TOKEN = "token"
    private const val KEY_USER = "username"
    private const val KEY_DISPLAY = "display"
    private const val KEY_MSG_CURSOR = "msg_cursor"
    private const val KEY_CALL_CURSOR = "call_cursor"

    /**
     * Aether ships pre-connected to its own Supabase project, so a fresh
     * install works with no setup screen. Users can still point the app at
     * their own project from the sign-in screen.
     */
    private const val DEFAULT_URL = "https://sgzbbbrhoskipnvclskl.supabase.co"
    private const val DEFAULT_ANON =
        "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9." +
            "eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6InNnemJiYnJob3NraXBudmNsc2tsIiwicm9sZSI6ImFub24i" +
            "LCJpYXQiOjE3OTQ1NTU5OTQsImV4cCI6MjExMDEzMTk5NH0." +
            "FWcOFkC8HSEegr4DoY_5fxmpQDuAnPhil3pUnxLywJs"

    private val io = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())

    class CloudError(message: String) : Exception(message)

    data class Session(val token: String, val username: String, val displayName: String)

    data class RemoteMessage(
        val id: String,
        val from: String,
        val kind: String,
        val body: String,
        val durationMs: Long,
        val fileName: String,
        val fileB64: String,
        val createdAt: String
    )

    data class CallEvent(
        val id: String,
        val kind: String,
        val from: String,
        val payload: JSONObject,
        val createdAt: String
    )

    // ---------------------------------------------------------------- config

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun baseUrl(ctx: Context): String {
        val saved = prefs(ctx).getString(KEY_URL, "")?.trim()?.trimEnd('/') ?: ""
        return if (saved.startsWith("http")) saved else DEFAULT_URL
    }

    fun anonKey(ctx: Context): String {
        val saved = prefs(ctx).getString(KEY_ANON, "")?.trim() ?: ""
        return if (saved.length > 20) saved else DEFAULT_ANON
    }

    fun isConfigured(ctx: Context): Boolean =
        baseUrl(ctx).startsWith("http") && anonKey(ctx).length > 20

    /** True when the app is using the built-in project rather than a custom one. */
    fun isDefaultServer(ctx: Context): Boolean = baseUrl(ctx) == DEFAULT_URL

    fun configure(ctx: Context, url: String, anon: String) {
        prefs(ctx).edit()
            .putString(KEY_URL, url.trim().trimEnd('/'))
            .putString(KEY_ANON, anon.trim())
            .apply()
    }

    fun session(ctx: Context): Session? {
        val p = prefs(ctx)
        val token = p.getString(KEY_TOKEN, null) ?: return null
        val user = p.getString(KEY_USER, null) ?: return null
        return Session(token, user, p.getString(KEY_DISPLAY, user) ?: user)
    }

    private fun saveSession(ctx: Context, o: JSONObject) {
        val token = o.getString("token")
        val user = o.getString("username")
        prefs(ctx).edit()
            .putString(KEY_TOKEN, token)
            .putString(KEY_USER, user)
            .putString(KEY_DISPLAY, o.optString("display_name", user))
            .putString(KEY_MSG_CURSOR, null)
            .putString(KEY_CALL_CURSOR, null)
            .apply()
    }

    fun isLoggedIn(ctx: Context): Boolean = session(ctx) != null

    fun logout(ctx: Context) {
        val token = session(ctx)?.token
        prefs(ctx).edit()
            .remove(KEY_TOKEN).remove(KEY_USER).remove(KEY_DISPLAY)
            .remove(KEY_MSG_CURSOR).remove(KEY_CALL_CURSOR)
            .apply()
        if (token != null && isConfigured(ctx)) {
            io.execute {
                runCatching { post(ctx, "aether_logout", JSONObject().put("p_token", token)) }
            }
        }
    }

    // ------------------------------------------------------------- transport

    private fun post(ctx: Context, fn: String, body: JSONObject): String {
        if (!isConfigured(ctx)) throw CloudError("No server configured")
        val conn = (URL("${baseUrl(ctx)}/rest/v1/rpc/$fn").openConnection() as HttpURLConnection)
        try {
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept", "application/json")
            val key = anonKey(ctx)
            conn.setRequestProperty("apikey", key)
            // Legacy JWT anon keys also authenticate; the new sb_publishable_
            // keys must not be sent as a bearer token.
            if (key.startsWith("eyJ")) {
                conn.setRequestProperty("Authorization", "Bearer $key")
            }
            conn.outputStream.use { it.write(body.toString().toByteArray()) }

            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.use { s -> BufferedReader(InputStreamReader(s)).readText() }
                ?: ""
            if (code !in 200..299) throw CloudError(extractError(text, code))
            return text
        } catch (e: java.net.SocketException) {
            throw CloudError(
                "Network blocked (${e.message ?: "permission denied"}) — " +
                    "this build must be allowed to use the internet"
            )
        } catch (e: java.net.UnknownHostException) {
            throw CloudError("No internet connection")
        } catch (e: java.net.SocketTimeoutException) {
            throw CloudError("The server took too long to answer — try again")
        } catch (e: CloudError) {
            throw e
        } catch (e: Exception) {
            throw CloudError(e.message ?: "Could not reach the server")
        } finally {
            conn.disconnect()
        }
    }

    /** PostgREST returns {"message": "...", "code": "P0001"} — surface the message. */
    private fun extractError(text: String, code: Int): String {
        return try {
            val o = JSONObject(text)
            val msg = o.optString("message", "")
            when {
                msg.isNotBlank() -> msg
                code == 401 || code == 403 -> "Server rejected the API key — check server settings"
                code == 404 -> "Server function missing — run supabase/schema.sql"
                else -> "Server error $code"
            }
        } catch (e: Exception) {
            when (code) {
                401, 403 -> "Server rejected the API key — check server settings"
                404 -> "Server not found — check the project URL"
                else -> "Server error $code"
            }
        }
    }

    private fun call(ctx: Context, fn: String, extra: JSONObject? = null): String {
        val s = session(ctx) ?: throw CloudError("Session expired — sign in again")
        val body = JSONObject().put("p_token", s.token)
        extra?.keys()?.forEach { k -> body.put(k, extra.get(k)) }
        return post(ctx, fn, body)
    }

    private fun accountsFrom(text: String): List<Account> {
        val arr = JSONArray(text)
        val out = ArrayList<Account>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(Account(o.getString("username"), o.optString("display_name", ""), "", "", 0))
        }
        return out
    }

    // ------------------------------------------------------------------ auth

    fun signup(ctx: Context, displayName: String, username: String, password: String): String? =
        try {
            val body = JSONObject()
                .put("p_username", username)
                .put("p_display", displayName)
                .put("p_password", password)
            saveSession(ctx, JSONObject(post(ctx, "aether_signup", body)))
            null
        } catch (e: Exception) {
            e.message ?: "Could not create the account"
        }

    fun login(ctx: Context, username: String, password: String): String? =
        try {
            val body = JSONObject().put("p_username", username).put("p_password", password)
            saveSession(ctx, JSONObject(post(ctx, "aether_login", body)))
            null
        } catch (e: Exception) {
            e.message ?: "Could not sign in"
        }

    // --------------------------------------------------------------- friends

    fun friends(ctx: Context): List<Account> =
        runCatching { accountsFrom(call(ctx, "aether_friends")) }.getOrElse { emptyList() }

    fun requestsIn(ctx: Context): List<Account> =
        runCatching { accountsFrom(call(ctx, "aether_requests_in")) }.getOrElse { emptyList() }

    fun requestsOut(ctx: Context): List<Account> =
        runCatching { accountsFrom(call(ctx, "aether_requests_out")) }.getOrElse { emptyList() }

    fun sendRequest(ctx: Context, username: String): String? = runCatching {
        call(ctx, "aether_send_request", JSONObject().put("p_username", username)); null
    }.getOrElse { it.message ?: "Could not send the request" }

    fun accept(ctx: Context, username: String): String? = runCatching {
        call(ctx, "aether_accept", JSONObject().put("p_username", username)); null
    }.getOrElse { it.message ?: "Could not accept the request" }

    fun decline(ctx: Context, username: String): String? = runCatching {
        call(ctx, "aether_decline", JSONObject().put("p_username", username)); null
    }.getOrElse { it.message ?: "Could not decline the request" }

    fun removeFriend(ctx: Context, username: String): String? = runCatching {
        call(ctx, "aether_remove", JSONObject().put("p_username", username)); null
    }.getOrElse { it.message ?: "Could not remove the friend" }

    /** Server-side username search, so adding a friend on another device works. */
    fun search(ctx: Context, query: String): List<Account> = runCatching {
        accountsFrom(call(ctx, "aether_search", JSONObject().put("p_query", query)))
    }.getOrElse { emptyList() }

    // -------------------------------------------------------------- messages

    fun sendMessage(
        ctx: Context,
        to: String,
        id: String,
        kind: String,
        body: String,
        durationMs: Long,
        fileName: String,
        fileB64: String
    ): String? = runCatching {
        val extra = JSONObject()
            .put("p_to", to)
            .put("p_id", id)
            .put("p_kind", kind)
            .put("p_body", body)
            .put("p_duration_ms", durationMs)
            .put("p_file_name", fileName)
            .put("p_file_b64", fileB64)
        call(ctx, "aether_send_message", extra)
        null
    }.getOrElse { it.message ?: "Message not sent" }

    fun fetchMessages(ctx: Context): List<RemoteMessage> {
        val p = prefs(ctx)
        val since = p.getString(KEY_MSG_CURSOR, null)
        val text = runCatching {
            call(ctx, "aether_fetch", JSONObject().put("p_since", since ?: "1970-01-01T00:00:00Z"))
        }.getOrElse { return emptyList() }

        val arr = runCatching { JSONArray(text) }.getOrElse { return emptyList() }
        val out = ArrayList<RemoteMessage>(arr.length())
        var newest = since
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val created = o.optString("created_at", "")
            out.add(
                RemoteMessage(
                    id = o.getString("id"),
                    from = o.getString("from"),
                    kind = o.optString("kind", "TEXT"),
                    body = o.optString("body", ""),
                    durationMs = o.optLong("duration_ms", 0L),
                    fileName = o.optString("file_name", ""),
                    fileB64 = o.optString("file_b64", ""),
                    createdAt = created
                )
            )
            if (created.isNotBlank() && (newest == null || created > newest!!)) newest = created
        }
        if (newest != null && newest != since) {
            p.edit().putString(KEY_MSG_CURSOR, newest).apply()
        }
        return out
    }

    // --------------------------------------------------------------- calls

    fun callPush(ctx: Context, to: String, kind: String, payload: JSONObject): String? = runCatching {
        call(
            ctx, "aether_call_push",
            JSONObject().put("p_to", to).put("p_kind", kind).put("p_payload", payload)
        )
        null
    }.getOrElse { it.message ?: "Call failed" }

    fun pollCalls(ctx: Context): List<CallEvent> {
        val p = prefs(ctx)
        val since = p.getString(KEY_CALL_CURSOR, null)
        val text = runCatching {
            call(ctx, "aether_call_poll", JSONObject().put("p_since", since ?: "1970-01-01T00:00:00Z"))
        }.getOrElse { return emptyList() }
        val arr = runCatching { JSONArray(text) }.getOrElse { return emptyList() }
        val out = ArrayList<CallEvent>()
        var newest = since
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val created = o.optString("created_at", "")
            out.add(
                CallEvent(
                    id = o.getString("id"),
                    kind = o.getString("kind"),
                    from = o.getString("from"),
                    payload = o.optJSONObject("payload") ?: JSONObject(),
                    createdAt = created
                )
            )
            if (created.isNotBlank() && (newest == null || created > newest!!)) newest = created
        }
        if (newest != null && newest != since) p.edit().putString(KEY_CALL_CURSOR, newest).apply()
        return out
    }

    /** Poll call events after [since] without touching the shared cursor. */
    fun pollCallEvents(ctx: Context, since: String): List<CallEvent> {
        val text = runCatching {
            call(ctx, "aether_call_poll", JSONObject().put("p_since", since))
        }.getOrElse { return emptyList() }
        val arr = runCatching { JSONArray(text) }.getOrElse { return emptyList() }
        val out = ArrayList<CallEvent>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(
                CallEvent(
                    id = o.getString("id"),
                    kind = o.getString("kind"),
                    from = o.getString("from"),
                    payload = o.optJSONObject("payload") ?: JSONObject(),
                    createdAt = o.optString("created_at", "")
                )
            )
        }
        return out
    }

    /** ISO timestamp [seconds] in the past, used as a poll cursor. */
    fun isoSecondsAgo(seconds: Long): String =
        java.time.OffsetDateTime.now().minusSeconds(seconds).toString()

    /**
     * Round-trip check used by the sign-in screen: proves the device can reach
     * the project, that the schema is installed, and reports the real reason
     * when it cannot (permission, DNS, wrong key…).
     */
    fun probe(ctx: Context): String = try {
        val body = JSONObject().put("p_token", "00000000-0000-0000-0000-000000000000")
        post(ctx, "aether_uid", body)
        "Connected to ${baseUrl(ctx).removePrefix("https://")} — server and schema OK"
    } catch (e: Exception) {
        "Connection problem: ${e.message ?: "unknown"}"
    }

    // --------------------------------------------------------------- helpers

    /** Runs [work] on a worker thread and [done] on the main thread. */
    fun <T> async(work: () -> T, done: (Result<T>) -> Unit) {
        io.execute {
            val result = runCatching(work)
            main.post { done(result) }
        }
    }

    fun toMillis(iso: String): Long = runCatching {
        OffsetDateTime.parse(iso).toInstant().toEpochMilli()
    }.getOrElse { System.currentTimeMillis() }
}
