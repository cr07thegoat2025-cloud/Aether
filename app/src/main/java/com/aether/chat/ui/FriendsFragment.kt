package com.aether.chat.ui

import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.aether.chat.R
import com.aether.chat.data.Auth
import com.aether.chat.data.Store

class FriendsFragment : Fragment(R.layout.fragment_friends) {

    private lateinit var adapter: FriendsAdapter
    private lateinit var emptyView: TextView

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        emptyView = view.findViewById(R.id.emptyView)
        adapter = FriendsAdapter(
            onAccept = { account ->
                val ctx = requireContext()
                val me = Auth.currentUsername(ctx) ?: return@FriendsAdapter
                val error = Auth.acceptRequest(ctx, account.username, me)
                if (error == null) {
                    Store.rebuildSocial(ctx)
                    toast("You and ${account.displayName} are now friends")
                    refresh()
                } else {
                    toast(error)
                }
            },
            onDecline = { account ->
                val ctx = requireContext()
                val me = Auth.currentUsername(ctx) ?: return@FriendsAdapter
                Auth.declineRequest(ctx, account.username, me)
                refresh()
            },
            onFriendClick = { account ->
                ChatActivity.start(requireContext(), account.username)
            },
            onCall = { account ->
                CallActivity.start(requireContext(), account.username, outgoing = true)
            }
        )

        val list = view.findViewById<RecyclerView>(R.id.friendList)
        list.layoutManager = LinearLayoutManager(requireContext())
        list.adapter = adapter
        list.addItemDecoration(SimpleDivider(86f))

        view.findViewById<com.google.android.material.floatingactionbutton.FloatingActionButton>(
            R.id.fabAddFriend
        ).setOnClickListener { showAddFriendDialog() }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    fun refresh() {
        if (!isAdded) return
        val ctx = requireContext()
        val me = Auth.currentUsername(ctx) ?: return

        Store.rebuildSocial(ctx)

        val incoming = Auth.pendingFor(ctx, me).mapNotNull { Auth.find(ctx, it.from) }
        val outgoing = Auth.sentRequests(ctx, me)
        val friends = Auth.friendsOf(ctx, me)

        val rows = mutableListOf<FriendsAdapter.Row>()
        rows.addAll(incoming.map { FriendsAdapter.Row.RequestRow(it) })
        rows.addAll(outgoing.map { FriendsAdapter.Row.SentRow(it) })
        rows.addAll(friends.map { FriendsAdapter.Row.FriendRow(it) })
        adapter.items = rows

        emptyView.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun showAddFriendDialog() {
        val ctx = requireContext()
        val me = Auth.currentUsername(ctx) ?: return

        val input = EditText(ctx).apply {
            hint = getString(R.string.hint_username)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine(true)
            val pad = (20 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 2, pad, pad / 2)
        }

        AlertDialog.Builder(ctx)
            .setTitle(R.string.add_friend)
            .setMessage(getString(R.string.add_friend_hint))
            .setView(input)
            .setPositiveButton(R.string.send_request) { _, _ ->
                val typed = input.text.toString()
                val error = Auth.sendRequest(ctx, me, typed)
                if (error == null) {
                    val target = Auth.find(ctx, typed)
                    val label = target?.let { "@${it.username}" } ?: typed
                    toast("Request sent to $label")
                    refresh()
                } else {
                    toast(error)
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun toast(message: String) {
        Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
    }
}
