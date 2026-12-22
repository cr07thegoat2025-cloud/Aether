package com.aether.chat.ui

import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.aether.chat.R
import com.aether.chat.data.Chat
import com.aether.chat.data.MsgType
import com.aether.chat.util.TimeUtil

class ChatsAdapter(
    private val onClick: (Chat) -> Unit
) : RecyclerView.Adapter<ChatsAdapter.VH>() {

    var items: List<Chat> = emptyList()
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val avatar: TextView = view.findViewById(R.id.avatar)
        val name: TextView = view.findViewById(R.id.name)
        val time: TextView = view.findViewById(R.id.time)
        val preview: TextView = view.findViewById(R.id.preview)
        val badge: TextView = view.findViewById(R.id.badge)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_chat, parent, false)
        return VH(view)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val chat = items[position]
        val contact = chat.contact
        val ctx = holder.itemView.context

        holder.avatar.text = initials(contact.name)
        holder.avatar.background = circle(contact.color)
        holder.name.text = contact.name

        val last = chat.messages.lastOrNull()
        holder.time.text = last?.let { TimeUtil.listStamp(it.ts) } ?: ""
        holder.preview.text = last?.let { previewOf(it) } ?: ctx.getString(R.string.message_hint)

        if (chat.unread > 0) {
            holder.badge.visibility = View.VISIBLE
            holder.badge.text = if (chat.unread > 99) "99+" else chat.unread.toString()
            holder.badge.background = circle(0xFF25D366.toInt())
        } else {
            holder.badge.visibility = View.GONE
        }

        holder.itemView.setOnClickListener { onClick(chat) }
    }

    private fun previewOf(m: com.aether.chat.data.Message): String = when (m.type) {
        MsgType.TEXT -> m.body
        MsgType.VOICE -> "🎤 Voice message"
        MsgType.DOC -> "📎 ${m.body}"
    }

    companion object {
        fun initials(name: String): String {
            val trimmed = name.trim()
            val words = trimmed.split(Regex("\\s+")).filter { it.isNotEmpty() }
            return if (words.isEmpty()) {
                "?"
            } else if (words[0].first().isLetter()) {
                val a = words[0][0].uppercaseChar()
                val b = if (words.size > 1 && words[1].first().isLetter()) {
                    words[1][0].uppercaseChar()
                } else {
                    words[0].getOrNull(1)?.uppercaseChar() ?: ' '
                }
                "$a$b"
            } else {
                val digits = trimmed.filter { it.isDigit() }
                if (digits.length >= 4) digits.takeLast(4) else trimmed.takeLast(4)
            }
        }

        fun circle(color: Int): GradientDrawable =
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(color)
            }
    }
}
