package com.aether.chat.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.aether.chat.R
import com.aether.chat.data.Account

/**
 * Two row types in one list: pending friend requests (with accept/decline)
 * followed by the current friend list.
 */
class FriendsAdapter(
    private val onAccept: (Account) -> Unit,
    private val onDecline: (Account) -> Unit,
    private val onFriendClick: (Account) -> Unit,
    private val onCall: (Account) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    sealed class Row {
        data class RequestRow(val account: Account) : Row()
        data class FriendRow(val account: Account) : Row()
    }

    var items: List<Row> = emptyList()
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    override fun getItemViewType(position: Int): Int =
        when (items[position]) {
            is Row.RequestRow -> TYPE_REQUEST
            is Row.FriendRow -> TYPE_FRIEND
        }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_REQUEST) {
            RequestVH(inflater.inflate(R.layout.item_request, parent, false))
        } else {
            FriendVH(inflater.inflate(R.layout.item_friend, parent, false))
        }
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = items[position]) {
            is Row.RequestRow -> {
                val vh = holder as RequestVH
                val account = row.account
                vh.avatar.text = ChatsAdapter.initials(account.displayName)
                vh.avatar.background = ChatsAdapter.circle(colorFor(account.username))
                vh.name.text = account.displayName
                vh.username.text = "@${account.username}"
                vh.accept.setOnClickListener { onAccept(account) }
                vh.decline.setOnClickListener { onDecline(account) }
            }
            is Row.FriendRow -> {
                val vh = holder as FriendVH
                val account = row.account
                vh.avatar.text = ChatsAdapter.initials(account.displayName)
                vh.avatar.background = ChatsAdapter.circle(colorFor(account.username))
                vh.name.text = account.displayName
                vh.username.text = "@${account.username}"
                vh.itemView.setOnClickListener { onFriendClick(account) }
                vh.callBtn.setOnClickListener { onCall(account) }
            }
        }
    }

    class RequestVH(view: View) : RecyclerView.ViewHolder(view) {
        val avatar: TextView = view.findViewById(R.id.avatar)
        val name: TextView = view.findViewById(R.id.name)
        val username: TextView = view.findViewById(R.id.username)
        val accept: View = view.findViewById(R.id.acceptBtn)
        val decline: View = view.findViewById(R.id.declineBtn)
    }

    class FriendVH(view: View) : RecyclerView.ViewHolder(view) {
        val avatar: TextView = view.findViewById(R.id.avatar)
        val name: TextView = view.findViewById(R.id.name)
        val username: TextView = view.findViewById(R.id.username)
        val callBtn: ImageButton = view.findViewById(R.id.callBtn)
    }

    companion object {
        private const val TYPE_REQUEST = 0
        private const val TYPE_FRIEND = 1

        private val palette = intArrayOf(
            0xFFE91E63.toInt(),
            0xFF1E88E5.toInt(),
            0xFF43A047.toInt(),
            0xFFFB8C00.toInt(),
            0xFF00ACC1.toInt(),
            0xFF8E24AA.toInt()
        )

        fun colorFor(username: String): Int {
            var hash = 0
            for (ch in username) hash = 31 * hash + ch.code
            return palette[Math.abs(hash % palette.size)]
        }
    }
}
