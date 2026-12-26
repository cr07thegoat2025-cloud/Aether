package com.aether.chat.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Per-account message store. Messages/calls live in `store_<username>.json`,
 * contacts are the logged-in user's friends plus the official "Aether"
 * system account (which seeds a welcome conversation for every new user).
 * All access happens on the main thread.
 */
object Store {

    const val SYSTEM_ID = "aether"

    private const val FILE_PREFIX = "store_"

    private var dir: File? = null
    private var currentUser: String? = null

    private val contacts = mutableListOf<Contact>()
    private val chats = LinkedHashMap<String, Chat>()
    private val calls = mutableListOf<CallEntry>()
    private val replyCounters = HashMap<String, Int>()

    private val palette = intArrayOf(
        0xFFE91E63.toInt(),
        0xFF1E88E5.toInt(),
        0xFF43A047.toInt(),
        0xFFFB8C00.toInt(),
        0xFF00ACC1.toInt(),
        0xFF8E24AA.toInt()
    )

    private val systemContact = Contact(
        id = SYSTEM_ID,
        name = "Aether",
        phone = "",
        color = 0xFF008069.toInt(),
        replies = listOf(
            "Add friends from the Friends tab to start chatting 💚",
            "Voice notes: tap the mic, then hit send 🎤",
            "Attach files with the paperclip 📎",
            "Tap the phone icon inside a chat to start a call 📞",
            "Log out from the ⋮ menu to sign up a second account on this device."
        )
    )

    // ------------------------------------------------------------------ setup

    fun init(context: Context) {
        val d = context.applicationContext.filesDir
        if (dir == null) {
            dir = d
            File(d, "voice").mkdirs()
            File(d, "docs").mkdirs()
        }
        val user = Social.me(context) ?: return
        if (user == currentUser && chats.isNotEmpty()) return
        currentUser = user
        loadOrCreate(context, user)
        // Friendships made while this user was logged out (e.g. the other side
        // accepted a request) must show up as chats on login.
        rebuildSocial(context)
    }

    /** Clears all in-memory state — call on logout. */
    fun reset() {
        currentUser = null
        contacts.clear()
        chats.clear()
        calls.clear()
        replyCounters.clear()
    }

    /** Re-syncs contacts/chats with the current friendship list. */
    fun rebuildSocial(context: Context) {
        val user = currentUser ?: return
        val friends = Social.friendsOf(context, user)

        val keep = friends.map { it.username }.toMutableSet()
        keep.add(SYSTEM_ID)

        contacts.retainAll { it.id in keep }
        chats.keys.retainAll(keep)

        for (friend in friends) {
            if (contacts.none { it.id == friend.username }) {
                val contact = contactFor(friend)
                contacts.add(contact)
                chats[friend.username] = Chat(contact)
            }
        }
        save()
    }

    private fun contactFor(account: Account): Contact {
        var hash = 0
        for (ch in account.username) hash = 31 * hash + ch.code
        val color = palette[Math.abs(hash % palette.size)]
        return Contact(
            id = account.username,
            name = account.displayName,
            phone = "",
            color = color,
            replies = emptyList()
        )
    }

    // --------------------------------------------------------------- queries

    fun contacts(): List<Contact> = contacts.toList()

    fun contact(id: String): Contact? = contacts.firstOrNull { it.id == id }

    fun chat(id: String): Chat? = chats[id]

    /** Chats sorted by most recent activity. */
    fun chats(): List<Chat> = chats.values
        .sortedByDescending { it.messages.lastOrNull()?.ts ?: 0L }

    fun calls(): List<CallEntry> = calls.sortedByDescending { it.ts }

    // ------------------------------------------------------------- mutations

    fun addMessage(chatId: String, message: Message) {
        val chat = chats[chatId] ?: return
        chat.messages.add(message)
        save()
    }

    fun addIncoming(chatId: String, message: Message, markAsRead: Boolean) {
        val chat = chats[chatId] ?: return
        chat.messages.add(message)
        if (!markAsRead) chat.unread += 1
        save()
    }

    /** Used by the cloud sync to avoid showing a message twice. */
    fun findMessage(chatId: String, id: String): Message? =
        chats[chatId]?.messages?.firstOrNull { it.id == id }

    fun hasChat(chatId: String): Boolean = chats.containsKey(chatId)

    fun markRead(chatId: String) {
        val chat = chats[chatId] ?: return
        if (chat.unread != 0) {
            chat.unread = 0
            save()
        }
    }

    fun removeMessage(chatId: String, message: Message) {
        val chat = chats[chatId] ?: return
        chat.messages.remove(message)
        save()
    }

    fun addCall(entry: CallEntry) {
        calls.add(0, entry)
        save()
    }

    /** Canned auto-reply for the official Aether account (friends reply for real). */
    fun nextReply(contactId: String): String? {
        val contact = contacts.firstOrNull { it.id == contactId } ?: return null
        if (contact.replies.isEmpty()) return null
        val i = (replyCounters[contactId] ?: 0)
        replyCounters[contactId] = i + 1
        return contact.replies[i % contact.replies.size]
    }

    fun newId(): String = UUID.randomUUID().toString()

    // ----------------------------------------------------------- persistence

    fun save() {
        val d = dir ?: return
        val user = currentUser ?: return
        try {
            val root = JSONObject()
            val messages = JSONObject()
            for ((id, chat) in chats) {
                val arr = JSONArray()
                for (m in chat.messages) {
                    arr.put(
                        JSONObject()
                            .put("id", m.id)
                            .put("type", m.type.name)
                            .put("body", m.body)
                            .put("mediaPath", m.mediaPath)
                            .put("durationMs", m.durationMs)
                            .put("sizeBytes", m.sizeBytes)
                            .put("ts", m.ts)
                            .put("outgoing", m.outgoing)
                            .put("delivered", m.delivered)
                    )
                }
                messages.put(id, arr)
            }
            root.put("messages", messages)

            val unread = JSONObject()
            for ((id, chat) in chats) unread.put(id, chat.unread)
            root.put("unread", unread)

            val callArr = JSONArray()
            for (c in calls) {
                callArr.put(
                    JSONObject()
                        .put("contactId", c.contactId)
                        .put("outgoing", c.outgoing)
                        .put("ts", c.ts)
                        .put("durationSec", c.durationSec)
                )
            }
            root.put("calls", callArr)

            File(d, FILE_PREFIX + user + ".json").writeText(root.toString())
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun loadOrCreate(context: Context, user: String) {
        contacts.clear()
        chats.clear()
        calls.clear()
        replyCounters.clear()

        contacts.add(systemContact)
        chats[SYSTEM_ID] = Chat(systemContact)

        for (friend in Auth.friendsOf(context, user)) {
            val contact = contactFor(friend)
            contacts.add(contact)
            chats[friend.username] = Chat(contact)
        }

        val file = File(dir, FILE_PREFIX + user + ".json")
        if (file.exists()) {
            try {
                load(file)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        } else {
            seedWelcome()
        }
        save()
    }

    private fun load(file: File) {
        val root = JSONObject(file.readText())

        val messages = root.optJSONObject("messages")
        if (messages != null) {
            val it = messages.keys()
            while (it.hasNext()) {
                val chatId = it.next()
                val chat = chats[chatId] ?: continue
                val arr = messages.getJSONArray(chatId)
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    chat.messages.add(
                        Message(
                            id = o.getString("id"),
                            chatId = chatId,
                            type = MsgType.valueOf(o.getString("type")),
                            body = o.optString("body"),
                            mediaPath = o.optString("mediaPath"),
                            durationMs = o.optLong("durationMs"),
                            sizeBytes = o.optLong("sizeBytes"),
                            ts = o.getLong("ts"),
                            outgoing = o.getBoolean("outgoing"),
                            delivered = o.optBoolean("delivered", true)
                        )
                    )
                }
                chat.messages.sortBy { it.ts }
            }
        }

        val unread = root.optJSONObject("unread")
        if (unread != null) {
            for ((id, chat) in chats) chat.unread = unread.optInt(id, 0)
        }

        val callArr = root.optJSONArray("calls")
        if (callArr != null) {
            for (i in 0 until callArr.length()) {
                val o = callArr.getJSONObject(i)
                calls.add(
                    CallEntry(
                        contactId = o.getString("contactId"),
                        outgoing = o.getBoolean("outgoing"),
                        ts = o.getLong("ts"),
                        durationSec = o.getLong("durationSec")
                    )
                )
            }
        }
    }

    private fun seedWelcome() {
        val chat = chats[SYSTEM_ID] ?: return
        val now = System.currentTimeMillis()

        fun add(body: String, agoMs: Long) {
            chat.messages.add(
                Message(
                    id = UUID.randomUUID().toString(),
                    chatId = SYSTEM_ID,
                    type = MsgType.TEXT,
                    body = body,
                    ts = now - agoMs,
                    outgoing = false
                )
            )
        }

        add("Welcome to Aether! 🌌", 240_000)
        add("Add friends from the Friends tab — search for their @username.", 180_000)
        add("Then text them, send voice notes 🎤, documents 📎 or just call 📞.", 120_000)
        add("Tip: log out from the ⋮ menu to sign up a second account on this device.", 60_000)
        chat.unread = chat.messages.size
    }
}
