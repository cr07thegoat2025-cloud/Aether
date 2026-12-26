package com.aether.chat.data

import android.content.Context
import android.util.Base64
import java.io.File

/**
 * Moves messages between the local store and the cloud.
 *
 * Outgoing: a message is shown immediately (as before) and uploaded in the
 * background. Incoming: [pullAsync] fetches anything new and folds it into the
 * same [Store], so every screen keeps working untouched.
 */
object Sync {

    /** Cloud payloads are stored in a Postgres row; keep attachments sane. */
    private const val MAX_ATTACHMENT_BYTES = 2_000_000

    private val pulling = java.util.concurrent.atomic.AtomicBoolean(false)

    fun needsCloud(ctx: Context): Boolean = Cloud.isConfigured(ctx) && Cloud.isLoggedIn(ctx)

    // -------------------------------------------------------------- outgoing

    fun upload(ctx: Context, to: String, message: Message) {
        val app = ctx.applicationContext
        if (!needsCloud(app) || to == Store.SYSTEM_ID) return

        Cloud.async({
            var fileName = ""
            var b64 = ""
            when (message.type) {
                MsgType.TEXT -> Unit
                MsgType.VOICE, MsgType.DOC -> {
                    val file = File(message.mediaPath)
                    if (file.exists() && file.length() in 1..MAX_ATTACHMENT_BYTES.toLong()) {
                        fileName = file.name
                        b64 = Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
                    }
                }
            }
            Cloud.sendMessage(
                app, to, message.id, message.type.name, message.body,
                message.durationMs, fileName, b64
            )
        }) { /* failures stay local; the bubble is already on screen */ }
    }

    // --------------------------------------------------------------- incoming

    /** Blocking. Returns how many new messages landed in the store. */
    fun pull(ctx: Context): Int {
        val app = ctx.applicationContext
        if (!needsCloud(app)) return 0

        val incoming = Cloud.fetchMessages(app)
        if (incoming.isEmpty()) return 0

        var added = 0
        for (remote in incoming) {
            val chatId = remote.from
            val chat = Store.chat(chatId) ?: continue          // not a friend (yet)
            if (Store.findMessage(chatId, remote.id) != null) continue

            val type = runCatching { MsgType.valueOf(remote.kind) }.getOrDefault(MsgType.TEXT)
            val mediaPath = saveAttachment(app, remote, type)

            val message = Message(
                id = remote.id,
                chatId = chatId,
                type = type,
                body = remote.body,
                mediaPath = mediaPath,
                durationMs = remote.durationMs,
                sizeBytes = if (mediaPath.isNotEmpty()) File(mediaPath).length() else 0,
                ts = Cloud.toMillis(remote.createdAt),
                outgoing = false,
                delivered = true
            )
            Store.addIncoming(chatId, message, markAsRead = false)
            added++
        }
        if (added > 0) Store.save()
        return added
    }

    fun pullAsync(ctx: Context, done: (Int) -> Unit) {
        val app = ctx.applicationContext
        if (!needsCloud(app)) {
            done(0)
            return
        }
        if (!pulling.compareAndSet(false, true)) {
            done(0)
            return
        }
        Cloud.async({
            try {
                pull(app)
            } finally {
                pulling.set(false)
            }
        }) { result ->
            val count = result.getOrElse { 0 }
            // Refresh the chat list on the main thread, never from the worker.
            if (count > 0) Store.rebuildSocial(app)
            done(count)
        }
    }

    private fun saveAttachment(ctx: Context, remote: Cloud.RemoteMessage, type: MsgType): String {
        if (remote.fileB64.isBlank() || type == MsgType.TEXT) return ""
        return try {
            val folder = when (type) {
                MsgType.VOICE -> File(ctx.filesDir, "voice")
                else -> File(ctx.filesDir, "docs")
            }
            folder.mkdirs()
            val name = remote.fileName.ifBlank {
                if (type == MsgType.VOICE) "${remote.id}.m4a" else remote.id
            }
            val file = File(folder, name)
            if (!file.exists()) {
                file.writeBytes(Base64.decode(remote.fileB64, Base64.NO_WRAP))
            }
            file.absolutePath
        } catch (e: Exception) {
            ""
        }
    }
}
