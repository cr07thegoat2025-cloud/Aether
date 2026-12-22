package com.aether.chat.ui

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.aether.chat.R
import com.aether.chat.data.CallEntry
import com.aether.chat.data.Contact
import com.aether.chat.util.TimeUtil

data class CallItem(
    val entry: CallEntry,
    val contact: Contact
)

class CallsAdapter(
    private val onOpen: (CallItem) -> Unit,
    private val onCall: (CallItem) -> Unit
) : RecyclerView.Adapter<CallsAdapter.VH>() {

    var items: List<CallItem> = emptyList()
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val avatar: TextView = view.findViewById(R.id.avatar)
        val name: TextView = view.findViewById(R.id.name)
        val dirIcon: ImageView = view.findViewById(R.id.dirIcon)
        val type: TextView = view.findViewById(R.id.type)
        val duration: TextView = view.findViewById(R.id.duration)
        val time: TextView = view.findViewById(R.id.time)
        val callBtn: ImageButton = view.findViewById(R.id.callBtn)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_call, parent, false)
        return VH(view)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        val entry = item.entry
        val contact = item.contact
        val connected = entry.durationSec > 0

        holder.avatar.text = ChatsAdapter.initials(contact.name)
        holder.avatar.background = ChatsAdapter.circle(contact.color)
        holder.name.text = contact.name
        holder.time.text = TimeUtil.listStamp(entry.ts)

        val ctx = holder.itemView.context
        if (entry.outgoing) {
            holder.dirIcon.setImageResource(R.drawable.ic_arrow_outgoing)
            holder.dirIcon.imageTintList =
                android.content.res.ColorStateList.valueOf(
                    if (connected) 0xFF008069.toInt() else Color.parseColor("#E74C3C")
                )
            holder.type.text = ctx.getString(R.string.call_outgoing)
        } else {
            holder.dirIcon.setImageResource(R.drawable.ic_arrow_incoming)
            holder.dirIcon.imageTintList =
                android.content.res.ColorStateList.valueOf(
                    if (connected) Color.parseColor("#34B7F1") else Color.parseColor("#E74C3C")
                )
            holder.type.text =
                ctx.getString(if (connected) R.string.call_incoming else R.string.call_missed)
        }

        if (!connected) {
            holder.type.setTextColor(Color.parseColor("#E74C3C"))
            holder.duration.visibility = View.GONE
        } else {
            holder.type.setTextColor(0xFF667781.toInt())
            holder.duration.visibility = View.VISIBLE
            holder.duration.text = "· ${TimeUtil.duration(entry.durationSec * 1000)}"
        }

        holder.itemView.setOnClickListener { onOpen(item) }
        holder.callBtn.setOnClickListener { onCall(item) }
    }
}
