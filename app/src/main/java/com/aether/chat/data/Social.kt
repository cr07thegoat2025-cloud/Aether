package com.aether.chat.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * One place the UI asks "who am I, and who are my friends?".
 *
 * Two modes:
 *  • **cloud**  — a Supabase project is configured and signed in, so friends
 *                 and requests are shared between devices.
 *  • **local**  — the original on-device accounts (offline demo).
 *
 * Cloud reads are served from a small JSON cache that [refreshAsync] keeps
 * warm, so UI code stays synchronous and never blocks on the network.
 */
object Social {

    private const val CACHE_FILE = "cloud_social.json"

    private val main = Handler(Looper.getMainLooper())

    fun isCloud(ctx: Context): Boolean = Cloud.isConfigured(ctx) && Cloud.isLoggedIn(ctx)

    fun me(ctx: Context): String? =
        if (isCloud(ctx)) Cloud.session(ctx)?.username else Auth.currentUsername(ctx)

    fun myDisplayName(ctx: Context): String =
        if (isCloud(ctx)) {
            Cloud.session(ctx)?.displayName ?: me(ctx) ?: "Me"
        } else {
            Auth.currentAccount(ctx)?.displayName ?: me(ctx) ?: "Me"
        }

    fun logout(ctx: Context) {
        if (Cloud.isLoggedIn(ctx)) Cloud.logout(ctx) else Auth.logout(ctx)
    }

    /** True when the app has a server configured at all. */
    fun hasServer(ctx: Context): Boolean = Cloud.isConfigured(ctx)

    // ------------------------------------------------------------------ cache

    private fun cacheFile(ctx: Context) = File(ctx.applicationContext.filesDir, CACHE_FILE)

    private fun readCache(ctx: Context): Triple<List<Account>, List<Account>, List<Account>> {
        val file = cacheFile(ctx)
        if (!file.exists()) return Triple(emptyList(), emptyList(), emptyList())
        return try {
            val root = JSONObject(file.readText())
            Triple(
                parse(root.optJSONArray("friends")),
                parse(root.optJSONArray("incoming")),
                parse(root.optJSONArray("outgoing"))
            )
        } catch (e: Exception) {
            Triple(emptyList(), emptyList(), emptyList())
        }
    }

    private fun parse(arr: JSONArray?): List<Account> {
        if (arr == null) return emptyList()
        val out = ArrayList<Account>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(Account(o.getString("username"), o.optString("display_name", ""), "", "", 0))
        }
        return out
    }

    private fun writeCache(
        ctx: Context,
        friends: List<Account>,
        incoming: List<Account>,
        outgoing: List<Account>
    ) {
        val root = JSONObject()
            .put("friends", toJson(friends))
            .put("incoming", toJson(incoming))
            .put("outgoing", toJson(outgoing))
        runCatching { cacheFile(ctx).writeText(root.toString()) }
    }

    private fun toJson(list: List<Account>): JSONArray {
        val arr = JSONArray()
        for (a in list) {
            arr.put(JSONObject().put("username", a.username).put("display_name", a.displayName))
        }
        return arr
    }

    // --------------------------------------------------------------- reading

    fun friendsOf(ctx: Context, username: String): List<Account> {
        if (!isCloud(ctx)) return Auth.friendsOf(ctx, username)
        return readCache(ctx).first
    }

    fun incoming(ctx: Context): List<Account> {
        if (!isCloud(ctx)) {
            val me = Auth.currentUsername(ctx) ?: return emptyList()
            return Auth.pendingFor(ctx, me).mapNotNull { Auth.find(ctx, it.from) }
        }
        return readCache(ctx).second
    }

    fun outgoing(ctx: Context): List<Account> {
        if (!isCloud(ctx)) {
            val me = Auth.currentUsername(ctx) ?: return emptyList()
            return Auth.sentInvites(ctx, me).map {
                Account(it.username, it.displayName, "", "", 0)
            }
        }
        return readCache(ctx).third
    }

    /** Accounts that can be added straight from a picker (local mode only). */
    fun addable(ctx: Context, me: String): List<Account> =
        if (isCloud(ctx)) emptyList() else Auth.otherAccounts(ctx, me)

    // -------------------------------------------------------------- refreshing

    /** Blocking — pulls friends + requests and rewrites the cache. */
    fun refresh(ctx: Context) {
        if (!isCloud(ctx)) return
        val friends = Cloud.friends(ctx)
        val incoming = Cloud.requestsIn(ctx)
        val outgoing = Cloud.requestsOut(ctx)
        writeCache(ctx, friends, incoming, outgoing)
    }

    fun refreshAsync(ctx: Context, done: Runnable? = null) {
        val app = ctx.applicationContext
        if (!isCloud(app)) {
            done?.run()
            return
        }
        Cloud.async({ refresh(app) }) {
            // New friends must appear in the chat list without a restart.
            Store.rebuildSocial(app)
            done?.run()
        }
    }

    // ---------------------------------------------------------------- actions

    fun sendRequestAsync(ctx: Context, username: String, done: (String?) -> Unit) {
        val app = ctx.applicationContext
        if (!isCloud(app)) {
            Cloud.async({ Auth.sendRequest(app, me(app) ?: "", username) }) { result ->
                done(result.getOrElse { it.message ?: "Could not send the request" })
            }
            return
        }
        // Network work happens on the worker thread; the cache write too.
        Cloud.async({
            val error = Cloud.sendRequest(app, username)
            if (error == null) refresh(app)
            error
        }) { result ->
            done(result.getOrElse { it.message ?: "Could not send the request" })
        }
    }

    fun acceptAsync(ctx: Context, username: String, done: (String?) -> Unit) {
        val app = ctx.applicationContext
        if (!isCloud(app)) {
            Cloud.async({ Auth.acceptRequest(app, username, me(app) ?: "") }) { result ->
                val error = result.getOrElse { it.message ?: "Could not accept" }
                if (error == null) Store.rebuildSocial(app)
                done(error)
            }
            return
        }
        Cloud.async({
            val error = Cloud.accept(app, username)
            if (error == null) refresh(app)
            error
        }) { result ->
            val error = result.getOrElse { it.message ?: "Could not accept" }
            if (error == null) Store.rebuildSocial(app)
            done(error)
        }
    }

    fun declineAsync(ctx: Context, username: String, done: (String?) -> Unit) {
        val app = ctx.applicationContext
        if (!isCloud(app)) {
            Cloud.async({
                Auth.declineRequest(app, username, me(app) ?: ""); null
            }) { result -> done(result.getOrElse { it.message }) }
            return
        }
        Cloud.async({
            val error = Cloud.decline(app, username)
            if (error == null) refresh(app)
            error
        }) { result ->
            done(result.getOrElse { it.message ?: "Could not decline" })
        }
    }

    fun removeAsync(ctx: Context, username: String, done: (String?) -> Unit) {
        val app = ctx.applicationContext
        if (!isCloud(app)) {
            Cloud.async({
                Auth.removeFriend(app, me(app) ?: "", username); null
            }) { result -> done(result.getOrElse { it.message }) }
            return
        }
        Cloud.async({
            val error = Cloud.removeFriend(app, username)
            if (error == null) refresh(app)
            error
        }) { result ->
            val error = result.getOrElse { it.message ?: "Could not remove the friend" }
            if (error == null) Store.rebuildSocial(app)
            done(error)
        }
    }

    /** One-screen summary for the About dialog. */
    fun summary(ctx: Context, me: String): String {
        val friends = friendsOf(ctx, me).size
        val incomingCount = incoming(ctx).size
        val outgoingCount = outgoing(ctx).size
        return buildString {
            append("Signed in as @$me\n")
            append("Mode: ")
            append(if (isCloud(ctx)) "cloud (friends sync across devices)" else "local (this device only)")
            append("\nFriends: ").append(friends)
            append("\nRequests waiting for you: ").append(incomingCount)
            append("\nRequests you sent: ").append(outgoingCount)
        }
    }

    /** Server-side username search (cloud mode). */
    fun search(ctx: Context, query: String, done: (List<Account>) -> Unit) {
        val app = ctx.applicationContext
        if (!isCloud(app)) {
            val q = Auth.normalize(query)
            val hits = Auth.otherAccounts(app, me(app))
                .filter { q.isNotEmpty() && it.username.contains(q) }
            main.post { done(hits) }
            return
        }
        Cloud.async({ Cloud.search(app, query) }) { result ->
            done(result.getOrElse { emptyList() })
        }
    }
}
