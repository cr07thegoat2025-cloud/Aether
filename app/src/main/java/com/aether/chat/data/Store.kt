package com.aether.chat.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * In-memory + JSON-persisted message store with seeded demo conversations.
 * All access happens on the main thread (the app is small and fully local).
 */
object Store {

    private const val FILE_NAME = "aether_store.json"

    private val contacts = mutableListOf<Contact>()
    private val chats = LinkedHashMap<String, Chat>()
    private val calls = mutableListOf<CallEntry>()
    private val replyCounters = HashMap<String, Int>()

    private var dir: File? = null

    @Volatile
    var openChatId: String? = null

    fun init(context: Context) {
        if (dir != null) return
        val d = context.applicationContext.filesDir
        dir = d
        File(d, "voice").mkdirs()
        File(d, "docs").mkdirs()

        seedContacts()
        seedMedia(d)

        val file = File(d, FILE_NAME)
        if (file.exists()) {
            try {
                load(file)
            } catch (e: Exception) {
                e.printStackTrace()
                chats.clear()
                calls.clear()
                seedChats()
                seedCalls()
                save()
            }
        } else {
            seedChats()
            seedCalls()
            save()
        }
    }

    // ---------------------------------------------------------------- queries

    fun contacts(): List<Contact> = contacts

    fun contact(id: String): Contact? = contacts.firstOrNull { it.id == id }

    fun chat(id: String): Chat? = chats[id]

    /** Chats sorted by most recent activity. */
    fun chats(): List<Chat> = chats.values
        .sortedByDescending { it.messages.lastOrNull()?.ts ?: 0L }

    fun calls(): List<CallEntry> = calls.sortedByDescending { it.ts }

    // -------------------------------------------------------------- mutations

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

    /** Canned auto-reply for a contact, cycling through its reply list. */
    fun nextReply(contactId: String): String? {
        val c = contacts.firstOrNull { it.id == contactId } ?: return null
        if (c.replies.isEmpty()) return null
        val i = (replyCounters[contactId] ?: 0)
        replyCounters[contactId] = i + 1
        return c.replies[i % c.replies.size]
    }

    fun newId(): String = UUID.randomUUID().toString()

    // ------------------------------------------------------------ persistence

    fun save() {
        val d = dir ?: return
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

            File(d, FILE_NAME).writeText(root.toString())
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun load(file: File) {
        val root = JSONObject(file.readText())

        chats.clear()
        for (c in contacts) chats[c.id] = Chat(c)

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

        calls.clear()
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

    // ------------------------------------------------------------------- seed

    private fun seedContacts() {
        contacts.clear()
        contacts.addAll(
            listOf(
                Contact(
                    "areeba", "Areeba Khan", "+92 300 1234567", 0xFFE91E63.toInt(),
                    listOf(
                        "Haha theek hai 😄",
                        "Location bhej do, main nikal rahi hoon",
                        "On my way!",
                        "Yaar kal free hoon, plan karte hain"
                    )
                ),
                Contact(
                    "hamza", "Hamza Ali", "+92 321 4455667", 0xFF1E88E5.toInt(),
                    listOf(
                        "Kickoff 6 baje hai, aa jana",
                        "Bro I scored a goal today 😤",
                        "Chal kal ground pe milte hain",
                        "Kitni goals hain aaj? 😅"
                    )
                ),
                Contact(
                    "amma", "Amma", "+92 333 7788990", 0xFF43A047.toInt(),
                    listOf(
                        "Khana kha liya beta?",
                        "Dhup mein bahar mat jaana",
                        "Raat ko call karna ❤️",
                        "Medicine time ho gaya hai"
                    )
                ),
                Contact(
                    "usman", "Usman Bhai", "+92 345 2233445", 0xFFFB8C00.toInt(),
                    listOf(
                        "Meeting 3 baje hai, confirm karna",
                        "Report bhej do please",
                        "Client call kal subah hai",
                        "OK, noted 👍"
                    )
                ),
                Contact(
                    "zoya", "Zoya", "+92 341 9988776", 0xFF00ACC1.toInt(),
                    listOf(
                        "Arey photos bhejo!",
                        "Cousin wedding next month 🎉",
                        "Netflix dekhna hai aaj?",
                        "LOL 🤣🤣"
                    )
                ),
                Contact(
                    "unknown", "+92 345 6789012", "+92 345 6789012", 0xFF607D8B.toInt(),
                    listOf(
                        "Ji bilkul, bataiye",
                        "Theek hai, shukriya",
                        "Main call kar leta hoon aapko"
                    )
                )
            )
        )
    }

    private fun seedChats() {
        chats.clear()
        for (c in contacts) chats[c.id] = Chat(c)

        val now = System.currentTimeMillis()
        val min = 60_000L
        val hour = 60 * min
        val day = 24 * hour

        fun add(
            chatId: String, type: MsgType, body: String, outgoing: Boolean,
            ago: Long, mediaPath: String = "", durationMs: Long = 0, sizeBytes: Long = 0
        ) {
            chats[chatId]?.messages?.add(
                Message(
                    id = UUID.randomUUID().toString(),
                    chatId = chatId,
                    type = type,
                    body = body,
                    mediaPath = mediaPath,
                    durationMs = durationMs,
                    sizeBytes = sizeBytes,
                    ts = now - ago,
                    outgoing = outgoing
                )
            )
        }

        // Areeba — with a sent voice note
        val voiceSeed = File(dir, "voice/seed_voice.wav")
        add("areeba", MsgType.TEXT, "Hey! Kal coffee ka plan hai?", true, 200 * min)
        add("areeba", MsgType.TEXT, "Haan of course ☕ 4 baje Galleria?", false, 195 * min)
        add("areeba", MsgType.TEXT, "Done, see you there", true, 190 * min)
        add(
            "areeba", MsgType.VOICE, "", true, 185 * min,
            mediaPath = voiceSeed.absolutePath, durationMs = 3000
        )
        add("areeba", MsgType.TEXT, "Suni hai, bilkul clear tha 👌", false, 180 * min)

        // Hamza
        add("hamza", MsgType.TEXT, "Bhai football kal hai, ready?", false, 300 * min)
        add("hamza", MsgType.TEXT, "Haan main aa raha hoon", true, 295 * min)
        add("hamza", MsgType.TEXT, "6 baje ground pe milte hain", false, 290 * min)

        // Amma — 2 unread
        add("amma", MsgType.TEXT, "Amma, office se aa raha hoon abhi", true, 60 * min)
        add(
            "amma", MsgType.TEXT,
            "Theek hai beta, khana thanda ho jayega jaldi aa jao", false, 10 * min
        )
        add("amma", MsgType.TEXT, "Aur haan, kal dawai lana mat bhoolna", false, 3 * min)
        chats["amma"]?.unread = 2

        // Usman — 1 unread + an incoming document
        val docSeed = File(dir, "docs/Project_Notes.txt")
        add("usman", MsgType.TEXT, "Sir, report kal tak bhej dunga", true, 180 * min)
        add(
            "usman", MsgType.DOC, "Project_Notes.txt", false, 45 * min,
            mediaPath = docSeed.absolutePath, sizeBytes = docSeed.length()
        )
        add("usman", MsgType.TEXT, "Ye le, notes share kar diye. Kal tak final karna hai", false, 40 * min)
        chats["usman"]?.unread = 1

        // Zoya — yesterday
        add("zoya", MsgType.TEXT, "Arey wedding ke photos dekhe?", false, 30 * hour)
        add("zoya", MsgType.TEXT, "Abhi dekhe, kamaal ke hain! 📸", true, 29 * hour)

        // Unknown number
        add("unknown", MsgType.TEXT, "Assalam-o-alaikum, yeh number Sheikh sahab ka hai?", false, 28 * hour)
        add("unknown", MsgType.TEXT, "Ghalat number hai ji", true, 27 * hour)

        save()
    }

    private fun seedCalls() {
        val now = System.currentTimeMillis()
        val min = 60_000L
        val hour = 60 * min
        calls.clear()
        calls.add(CallEntry("amma", outgoing = false, ts = now - 45 * min, durationSec = 0))
        calls.add(CallEntry("hamza", outgoing = true, ts = now - 6 * hour, durationSec = 342))
        calls.add(CallEntry("usman", outgoing = true, ts = now - 26 * hour, durationSec = 118))
        calls.add(CallEntry("zoya", outgoing = false, ts = now - 30 * hour, durationSec = 95))
        calls.add(CallEntry("unknown", outgoing = false, ts = now - 2 * 24 * hour, durationSec = 0))
    }

    /** Writes tiny real files so seeded voice/doc messages can actually play/open. */
    private fun seedMedia(d: File) {
        try {
            val voice = File(d, "voice/seed_voice.wav")
            if (!voice.exists()) voice.writeBytes(silentWav(seconds = 3))

            val doc = File(d, "docs/Project_Notes.txt")
            if (!doc.exists()) {
                doc.writeText(
                    """
                    Aether — Project Notes
                    ======================

                    1. Ship the messaging core (text, voice, documents).
                    2. Polish the call experience.
                    3. Collect feedback from the team.

                    — Usman
                    """.trimIndent()
                )
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    /** Minimal 8 kHz mono 16-bit PCM WAV containing silence. */
    private fun silentWav(seconds: Int): ByteArray {
        val sampleRate = 8000
        val samples = sampleRate * seconds
        val dataSize = samples * 2
        val bytes = ByteArray(44 + dataSize)
        fun str(off: Int, s: String) { for (i in s.indices) bytes[off + i] = s[i].code.toByte() }
        fun int(off: Int, v: Int) {
            bytes[off] = (v and 0xFF).toByte()
            bytes[off + 1] = ((v shr 8) and 0xFF).toByte()
            bytes[off + 2] = ((v shr 16) and 0xFF).toByte()
            bytes[off + 3] = ((v shr 24) and 0xFF).toByte()
        }
        str(0, "RIFF"); int(4, 36 + dataSize); str(8, "WAVE")
        str(12, "fmt "); int(16, 16)
        bytes[20] = 1; bytes[21] = 0          // PCM
        bytes[22] = 1; bytes[23] = 0          // mono
        int(24, sampleRate); int(28, sampleRate * 2)
        bytes[32] = 2; bytes[33] = 0          // block align
        bytes[34] = 16; bytes[35] = 0         // bits per sample
        str(36, "data"); int(40, dataSize)
        return bytes
    }
}
