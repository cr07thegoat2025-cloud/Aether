package com.aether.chat.data

/** Kind of message bubble. */
enum class MsgType { TEXT, VOICE, DOC }

data class Contact(
    val id: String,
    val name: String,
    val phone: String,
    val color: Int,
    val replies: List<String> = emptyList()
)

data class Message(
    val id: String,
    val chatId: String,
    val type: MsgType,
    val body: String = "",
    val mediaPath: String = "",
    val durationMs: Long = 0,
    val sizeBytes: Long = 0,
    val ts: Long = System.currentTimeMillis(),
    val outgoing: Boolean,
    var delivered: Boolean = true
)

data class Chat(
    val contact: Contact,
    val messages: MutableList<Message> = mutableListOf(),
    var unread: Int = 0
)

data class CallEntry(
    val contactId: String,
    val outgoing: Boolean,
    val ts: Long,
    val durationSec: Long
)
