package com.aether.chat.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

data class Account(
    val username: String,
    val displayName: String,
    val passwordHash: String,
    val salt: String,
    val createdAt: Long = System.currentTimeMillis()
)

data class FriendRequest(val from: String, val to: String, val ts: Long)

data class Friendship(val a: String, val b: String, val ts: Long)

/**
 * Local username/password accounts plus the friend graph.
 *
 * Everything is stored on-device (accounts.json / social.json + a session
 * flag in SharedPreferences). Multiple people can share one device by
 * logging out and signing up a second account — friend requests and
 * friendships are global, so they line up across accounts.
 */
object Auth {

    private const val PREFS = "aether_auth"
    private const val ACCOUNTS_FILE = "accounts.json"
    private const val SOCIAL_FILE = "social.json"

    private const val SALT_BYTES = 16
    private const val ITERATIONS = 60_000

    private val RESERVED = setOf("aether")
    private val USERNAME_RE = Regex("^[a-z0-9_]{3,20}$")
    private val random = SecureRandom()

    /**
     * Cleans up whatever a keyboard or clipboard produced before it is compared
     * against a stored username: drops a leading "@", every kind of whitespace,
     * and invisible/zero-width characters (ZWSP, ZWJ, BOM, soft hyphen) that
     * autocorrect likes to smuggle in.
     */
    fun normalize(raw: String): String {
        val cleaned = StringBuilder()
        for (ch in raw.trim()) {
            if (ch == '@') continue
            if (ch.isWhitespace() || ch.code < 32) continue
            if (ch.code in 0x200B..0x200F) continue
            if (ch.code == 0xFEFF || ch.code == 0x00AD || ch.code == 0x2060) continue
            cleaned.append(ch)
        }
        return cleaned.toString().lowercase()
    }

    // ---------------------------------------------------------------- session

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun currentUsername(ctx: Context): String? =
        prefs(ctx).getString("session", null)
            ?.takeIf { u -> loadAccounts(ctx).any { it.username == u } }

    fun currentAccount(ctx: Context): Account? =
        currentUsername(ctx)?.let { u -> loadAccounts(ctx).first { it.username == u } }

    private fun setSession(ctx: Context, username: String) {
        prefs(ctx).edit().putString("session", username).apply()
    }

    fun logout(ctx: Context) {
        prefs(ctx).edit().remove("session").apply()
    }

    // ------------------------------------------------------------------ auth

    /** Returns null on success or a human-readable error message. */
    fun signup(ctx: Context, displayName: String, usernameRaw: String, password: String): String? {
        val name = displayName.trim()
        val username = normalize(usernameRaw)
        if (name.length < 2) return "Display name is too short"
        if (!USERNAME_RE.matches(username)) {
            return "Username must be 3-20 characters: a-z, 0-9, _"
        }
        if (username in RESERVED) return "That username is reserved"
        if (password.length < 6) return "Password must be at least 6 characters"

        val accounts = loadAccounts(ctx)
        if (accounts.any { it.username == username }) return "Username already taken"

        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }.toHex()
        accounts.add(
            Account(
                username = username,
                displayName = name,
                passwordHash = hashPassword(password, salt),
                salt = salt
            )
        )
        saveAccounts(ctx, accounts)
        setSession(ctx, username)
        return null
    }

    fun login(ctx: Context, usernameRaw: String, password: String): String? {
        val username = normalize(usernameRaw)
        val account = loadAccounts(ctx).firstOrNull { it.username == username }
            ?: return "No account called '@$username' on this device"
        if (hashPassword(password, account.salt) != account.passwordHash) {
            return "Incorrect password"
        }
        setSession(ctx, account.username)
        return null
    }

    private fun hashPassword(password: String, saltHex: String): String {
        val spec = PBEKeySpec(password.toCharArray(), saltHex.hexToBytes(), ITERATIONS, 256)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return factory.generateSecret(spec).encoded.toHex()
    }

    // --------------------------------------------------------------- friends

    fun find(ctx: Context, usernameRaw: String): Account? {
        val username = normalize(usernameRaw)
        return loadAccounts(ctx).firstOrNull { it.username == username }
    }

    /** Resolves a typed string to an account by username, then by display name. */
    private fun resolve(ctx: Context, raw: String): Account? {
        val needle = normalize(raw)
        val accounts = loadAccounts(ctx)
        accounts.firstOrNull { it.username == needle }?.let { return it }
        val typed = raw.trim()
        return accounts.firstOrNull { it.displayName.equals(typed, ignoreCase = true) }
    }

    /** Every account on this device except [except] — the add-friend picker. */
    fun otherAccounts(ctx: Context, except: String?): List<Account> =
        loadAccounts(ctx).filter { it.username != except }

    /** A request you sent, which may point at a username that does not exist yet. */
    data class SentInvite(val username: String, val displayName: String, val pendingAccount: Boolean)

    /** Friend requests [username] has sent that nobody has answered yet. */
    fun sentInvites(ctx: Context, username: String): List<SentInvite> {
        val social = loadSocial(ctx)
        val accounts = loadAccounts(ctx)
        return social.requests
            .filter { it.from == username }
            .map { request ->
                val account = accounts.firstOrNull { it.username == request.to }
                SentInvite(
                    username = request.to,
                    displayName = account?.displayName ?: "@${request.to}",
                    pendingAccount = account == null
                )
            }
    }

    fun friendsOf(ctx: Context, username: String): List<Account> {
        val social = loadSocial(ctx)
        val ids = social.friendships.mapNotNull { f ->
            when (username) {
                f.a -> f.b
                f.b -> f.a
                else -> null
            }
        }
        if (ids.isEmpty()) return emptyList()
        val accounts = loadAccounts(ctx)
        return ids.mapNotNull { id -> accounts.firstOrNull { it.username == id } }
    }

    fun areFriends(ctx: Context, a: String, b: String): Boolean =
        loadSocial(ctx).friendships.any { f ->
            (f.a == a && f.b == b) || (f.a == b && f.b == a)
        }

    /** Friend requests where [username] is the recipient. */
    fun pendingFor(ctx: Context, username: String): List<FriendRequest> =
        loadSocial(ctx).requests.filter { it.to == username }

    /** What [sendRequest] would do, without doing it — used to confirm invites. */
    fun targetAccount(ctx: Context, raw: String): Account? = resolve(ctx, raw)

    fun isValidUsername(raw: String): Boolean = USERNAME_RE.matches(normalize(raw))

    /**
     * Returns null on success or a human-readable error message.
     * With [allowUnknown] the request is stored even if no account with that
     * username exists yet: the person sees it the moment they sign up.
     */
    fun sendRequest(
        ctx: Context,
        from: String,
        toRaw: String,
        allowUnknown: Boolean = false
    ): String? {
        val to = normalize(toRaw)
        if (to.isEmpty()) return "Enter a username"
        if (to == from) return "You can't add yourself"
        if (!USERNAME_RE.matches(to)) {
            return "Usernames are 3-20 characters: a-z, 0-9, _ — got '$to'"
        }

        val target = resolve(ctx, toRaw)
        val targetUsername = target?.username ?: to
        val targetName = target?.displayName ?: "@$to"

        if (targetUsername == from) return "You can't add yourself"
        if (target == null && !allowUnknown) {
            val close = loadAccounts(ctx)
                .minByOrNull { editDistance(it.username, to) }
                ?.takeIf { it.username != to && editDistance(it.username, to) <= 2 }
            return if (close != null) {
                "No account called '@$to' — did you mean '@${close.username}'?"
            } else {
                "No account called '@$to' yet"
            }
        }
        if (areFriends(ctx, from, targetUsername)) {
            return "You're already friends with $targetName"
        }

        val social = loadSocial(ctx)
        if (social.requests.any { it.from == from && it.to == targetUsername }) {
            return "Request already sent — waiting for $targetName"
        }
        if (social.requests.any { it.from == targetUsername && it.to == from }) {
            return "$targetName already sent you a request — accept it below"
        }
        social.requests.add(FriendRequest(from, targetUsername, System.currentTimeMillis()))
        saveSocial(ctx, social)
        // If the account already exists, accept it right away? No: the other
        // person must agree, exactly like a real invite.
        return null
    }

    /** Accounts that would see a request from [me] right now. */
    fun pendingSummary(ctx: Context, me: String): String {
        val accounts = loadAccounts(ctx).filter { it.username != me }
        val incoming = pendingFor(ctx, me).size
        val outgoing = sentInvites(ctx, me).size
        val friends = friendsOf(ctx, me).size
        return buildString {
            append("Signed in as @$me\n")
            append("Accounts on this device: ")
            append(if (accounts.isEmpty()) "none (only you)" else accounts.joinToString(", ") { "@${it.username}" })
            append("\nFriends: $friends")
            append("\nRequests waiting for you: $incoming")
            append("\nRequests you sent: $outgoing")
        }
    }

    fun acceptRequest(ctx: Context, from: String, to: String): String? {
        val social = loadSocial(ctx)
        val index = social.requests.indexOfFirst { it.from == from && it.to == to }
        if (index < 0) return "Request no longer exists"
        social.requests.removeAt(index)
        val alreadyFriends = social.friendships.any { f ->
            (f.a == from && f.b == to) || (f.a == to && f.b == from)
        }
        if (!alreadyFriends) {
            val (a, b) = if (from <= to) from to to else to to from
            social.friendships.add(Friendship(a, b, System.currentTimeMillis()))
        }
        saveSocial(ctx, social)
        return null
    }

    fun declineRequest(ctx: Context, from: String, to: String) {
        val social = loadSocial(ctx)
        social.requests.removeAll { it.from == from && it.to == to }
        saveSocial(ctx, social)
    }

    fun removeFriend(ctx: Context, a: String, b: String) {
        val social = loadSocial(ctx)
        social.friendships.removeAll { f ->
            (f.a == a && f.b == b) || (f.a == b && f.b == a)
        }
        social.requests.removeAll { r ->
            (r.from == a && r.to == b) || (r.from == b && r.to == a)
        }
        saveSocial(ctx, social)
    }

    // -------------------------------------------------------------- storage

    private data class Social(
        val requests: MutableList<FriendRequest>,
        val friendships: MutableList<Friendship>
    )

    private fun accountsFile(ctx: Context) =
        File(ctx.applicationContext.filesDir, ACCOUNTS_FILE)

    private fun socialFile(ctx: Context) =
        File(ctx.applicationContext.filesDir, SOCIAL_FILE)

    private fun loadAccounts(ctx: Context): MutableList<Account> {
        val file = accountsFile(ctx)
        if (!file.exists()) return mutableListOf()
        return try {
            val arr = JSONArray(file.readText())
            val list = mutableListOf<Account>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    Account(
                        username = o.getString("username"),
                        displayName = o.getString("displayName"),
                        passwordHash = o.getString("passwordHash"),
                        salt = o.getString("salt"),
                        createdAt = o.optLong("createdAt", System.currentTimeMillis())
                    )
                )
            }
            list
        } catch (e: Exception) {
            e.printStackTrace()
            mutableListOf()
        }
    }

    private fun saveAccounts(ctx: Context, accounts: List<Account>) {
        try {
            val arr = JSONArray()
            for (a in accounts) {
                arr.put(
                    JSONObject()
                        .put("username", a.username)
                        .put("displayName", a.displayName)
                        .put("passwordHash", a.passwordHash)
                        .put("salt", a.salt)
                        .put("createdAt", a.createdAt)
                )
            }
            accountsFile(ctx).writeText(arr.toString())
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun loadSocial(ctx: Context): Social {
        val file = socialFile(ctx)
        if (!file.exists()) return Social(mutableListOf(), mutableListOf())
        return try {
            val root = JSONObject(file.readText())
            val requests = mutableListOf<FriendRequest>()
            val reqArr = root.optJSONArray("requests")
            if (reqArr != null) {
                for (i in 0 until reqArr.length()) {
                    val o = reqArr.getJSONObject(i)
                    requests.add(FriendRequest(o.getString("from"), o.getString("to"), o.getLong("ts")))
                }
            }
            val friendships = mutableListOf<Friendship>()
            val friArr = root.optJSONArray("friendships")
            if (friArr != null) {
                for (i in 0 until friArr.length()) {
                    val o = friArr.getJSONObject(i)
                    friendships.add(Friendship(o.getString("a"), o.getString("b"), o.getLong("ts")))
                }
            }
            Social(requests, friendships)
        } catch (e: Exception) {
            e.printStackTrace()
            Social(mutableListOf(), mutableListOf())
        }
    }

    private fun saveSocial(ctx: Context, social: Social) {
        try {
            val root = JSONObject()
            val reqArr = JSONArray()
            for (r in social.requests) {
                reqArr.put(JSONObject().put("from", r.from).put("to", r.to).put("ts", r.ts))
            }
            val friArr = JSONArray()
            for (f in social.friendships) {
                friArr.put(JSONObject().put("a", f.a).put("b", f.b).put("ts", f.ts))
            }
            root.put("requests", reqArr)
            root.put("friendships", friArr)
            socialFile(ctx).writeText(root.toString())
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    // -------------------------------------------------------------- helpers

    /** Small edit distance so a typo gets "did you mean ...?" instead of a dead end. */
    private fun editDistance(a: String, b: String): Int {
        val prev = IntArray(b.length + 1) { it }
        val cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            System.arraycopy(cur, 0, prev, 0, cur.size)
        }
        return prev[b.length]
    }

    private fun ByteArray.toHex(): String =
        joinToString("") { "%02x".format(it.toInt() and 0xFF) }

    private fun String.hexToBytes(): ByteArray =
        chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
