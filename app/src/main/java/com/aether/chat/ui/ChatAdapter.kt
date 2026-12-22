package com.aether.chat.ui

import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.aether.chat.R
import com.aether.chat.data.Message
import com.aether.chat.data.MsgType
import com.aether.chat.util.TimeUtil

class ChatAdapter(
    private val messages: List<Message>,
    private val listener: Listener
) : RecyclerView.Adapter<ChatAdapter.VH>() {

    interface Listener {
        fun onPlayPause(message: Message)
        fun onLongPress(message: Message)
        fun onOpenDocument(message: Message)
    }

    private var playingId: String? = null
    private var playProgress = 0f

    override fun getItemViewType(position: Int): Int = when (messages[position].type) {
        MsgType.TEXT -> TYPE_TEXT
        MsgType.VOICE -> TYPE_VOICE
        MsgType.DOC -> TYPE_DOC
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val layout = when (viewType) {
            TYPE_VOICE -> R.layout.item_message_voice
            TYPE_DOC -> R.layout.item_message_doc
            else -> R.layout.item_message_text
        }
        val view = LayoutInflater.from(parent.context).inflate(layout, parent, false)
        return VH(view, viewType)
    }

    override fun getItemCount(): Int = messages.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val msg = messages[position]

        // Alignment + bubble style
        val lp = holder.bubble.layoutParams as LinearLayout.LayoutParams
        lp.gravity = if (msg.outgoing) Gravity.END else Gravity.START
        holder.bubble.layoutParams = lp
        holder.bubble.setBackgroundResource(
            if (msg.outgoing) R.drawable.bubble_out else R.drawable.bubble_in
        )

        holder.time.text = TimeUtil.clock(msg.ts)

        if (msg.outgoing) {
            holder.tick.visibility = View.VISIBLE
            if (msg.delivered) {
                holder.tick.setImageResource(R.drawable.ic_ticks)
                holder.tick.imageTintList =
                    android.content.res.ColorStateList.valueOf(0xFF53BDEB.toInt())
            } else {
                holder.tick.setImageResource(R.drawable.ic_tick)
                holder.tick.imageTintList =
                    android.content.res.ColorStateList.valueOf(0xFF667781.toInt())
            }
        } else {
            holder.tick.visibility = View.GONE
        }

        when (holder.type) {
            TYPE_TEXT -> {
                holder.text?.text = msg.body
                holder.bubble.setOnLongClickListener {
                    listener.onLongPress(msg); true
                }
            }
            TYPE_VOICE -> {
                holder.duration?.text = TimeUtil.duration(msg.durationMs)
                holder.waveform?.setSeed(msg.id.hashCode())
                val isPlaying = playingId == msg.id
                holder.playBtn?.setImageResource(
                    if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play
                )
                holder.waveform?.setProgress(if (isPlaying) playProgress else 0f)
                holder.playBtn?.setOnClickListener { listener.onPlayPause(msg) }
                holder.bubble.setOnLongClickListener {
                    listener.onLongPress(msg); true
                }
            }
            TYPE_DOC -> {
                holder.docName?.text = msg.body
                holder.docSize?.text =
                    if (msg.sizeBytes > 0) TimeUtil.fileSize(msg.sizeBytes) else ""
                holder.bubble.setOnClickListener { listener.onOpenDocument(msg) }
                holder.bubble.setOnLongClickListener {
                    listener.onLongPress(msg); true
                }
            }
        }
    }

    /** Marks which voice note is currently playing (null = none). */
    fun setPlaying(id: String?) {
        val oldIndex = indexOfId(playingId)
        playingId = id
        if (id == null) playProgress = 0f
        val newIndex = indexOfId(id)
        if (oldIndex >= 0 && oldIndex != newIndex) notifyItemChanged(oldIndex)
        if (newIndex >= 0) notifyItemChanged(newIndex)
    }

    /** Updates playback progress for the currently playing voice note. */
    fun setProgress(progress: Float) {
        playProgress = progress
        val index = indexOfId(playingId)
        if (index >= 0) notifyItemChanged(index)
    }

    private fun indexOfId(id: String?): Int =
        if (id == null) -1 else messages.indexOfFirst { it.id == id }

    class VH(view: View, val type: Int) : RecyclerView.ViewHolder(view) {
        val bubble: LinearLayout = view.findViewById(R.id.bubble)
        val tick: ImageView = view.findViewById(R.id.tick)
        val time: TextView = view.findViewById(R.id.time)
        val text: TextView? = view.findViewById(R.id.text)
        val playBtn: ImageButton? = view.findViewById(R.id.playBtn)
        val waveform: WaveformView? = view.findViewById(R.id.waveform)
        val duration: TextView? = view.findViewById(R.id.duration)
        val docName: TextView? = view.findViewById(R.id.docName)
        val docSize: TextView? = view.findViewById(R.id.docSize)
    }

    companion object {
        const val TYPE_TEXT = 0
        const val TYPE_VOICE = 1
        const val TYPE_DOC = 2
    }
}
