package com.aether.chat.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.aether.chat.R
import com.aether.chat.data.Account
import com.aether.chat.data.Auth

/**
 * One list, three row types:
 *  1. incoming friend requests (accept / decline)
 *  2. requests you sent that are still unanswered (read-only, "Request sent")
 *  3. your friends (tap to chat, phone icon to call)
 */
class FriendsAdapter(
    private val onAccept: (Account) -> Unit,
    private val onDecline: (Account) -> Unit,
    private val onFriendClick: (Account) -> Unit,
    private val onCall: (Account) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    sealed class Row {
        data class RequestRow(val account: Account) : Row()
        data class SentRow(val invite: Auth.SentInvite) : Row()
        data class FriendRow(val account: Account) : Row()
    }

    var items: List<Row> = emptyList()
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    override fun getItemViewType(position: Int): Int = when (items[position]) {
        is Row.RequestRow -> TYPE_REQUEST
        is Row.SentRow -> TYPE_SENT
        is Row.FriendRow -> TYPE_FRIEND
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_REQUEST -> RequestVH(inflater.inflate(R.layout.item_request, parent, false))
            TYPE_SENT -> SentVH(inflater.inflate(R.layout.item_request_sent, parent, false))
            else -> FriendVH(inflater.inflate(R.layout.item_friend, parent, false))
        }
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = items[position]) {
            is Row.RequestRow -> {
                val vh = holder as RequestVH
                bindAvatar(vh.avatar, row.account)
                vh.name.text = row.account.displayName
                vh.username.text = "@${row.account.username}"
                vh.accept.setOnClickListener { onAccept(row.account) }
                vh.decline.setOnClickListener { onDecline(row.account) }
            }
            is Row.SentRow -> {
                val vh = holder as SentVH
                vh.avatar.text = ChatsAdapter.initials(row.invite.displayName)
                vh.avatar.background = ChatsAdapter.circle(colorFor(row.invite.username))
                vh.name.text = row.invite.displayName
                vh.username.text = if (row.invite.pendingAccount) {
                    vh.itemView.context.getString(R.string.invite_waiting_signup, row.invite.username)
                } else {
                    "@${row.invite.username}"
                }
            }
            is Row.FriendRow -> {
                val vh = holder as FriendVH
                bindAvatar(vh.avatar, row.account)
                vh.name.text = row.account.displayName
                vh.username.text = "@${row.account.username}"
                vh.itemView.setOnClickListener { onFriendClick(row.account) }
                vh.callBtn.setOnClickListener { onCall(row.account) }
            }
        }
    }

    private fun bindAvatar(avatar: TextView, account: Account) {
        avatar.text = ChatsAdapter.initials(account.displayName)
        avatar.background = ChatsAdapter.circle(colorFor(account.username))
    }

    class RequestVH(view: View) : RecyclerView.ViewHolder(view) {
        val avatar: TextView = view.findViewById(R.id.avatar)
        val name: TextView = view.findViewById(R.id.name)
        val username: TextView = view.findViewById(R.id.username)
        val accept: View = view.findViewById(R.id.acceptBtn)
        val decline: View = view.findViewById(R.id.declineBtn)
    }

    class SentVH(view: View) : RecyclerView.ViewHolder(view) {
        val avatar: TextView = view.findViewById(R.id.avatar)
        val name: TextView = view.findViewById(R.id.name)
        val username: TextView = view.findViewById(R.id.username)
    }

    class FriendVH(view: View) : RecyclerView.ViewHolder(view) {
        val avatar: TextView = view.findViewById(R.id.avatar)
        val name: TextView = view.findViewById(R.id.name)
        val username: TextView = view.findViewById(R.id.username)
        val callBtn: ImageButton = view.findViewById(R.id.callBtn)
    }

    companion object {
        private const val TYPE_REQUEST = 0
        private const val TYPE_SENT = 1
        private const val TYPE_FRIEND = 2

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
