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
        val outgoing = Auth.sentInvites(ctx, me)
        val friends = Auth.friendsOf(ctx, me)

        val rows = mutableListOf<FriendsAdapter.Row>()
        rows.addAll(incoming.map { FriendsAdapter.Row.RequestRow(it) })
        rows.addAll(outgoing.map { FriendsAdapter.Row.SentRow(it) })
        rows.addAll(friends.map { FriendsAdapter.Row.FriendRow(it) })
        adapter.items = rows

        emptyView.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        emptyView.text = emptyHint(ctx, me)
    }

    /** Says exactly who can be added, so nobody is left guessing. */
    private fun emptyHint(ctx: android.content.Context, me: String): String {
        val others = Auth.otherAccounts(ctx, me)
        return if (others.isEmpty()) {
            getString(R.string.no_friends_single_account)
        } else {
            getString(R.string.no_friends_here, others.joinToString(", ") { "@${it.username}" })
        }
    }

    // ------------------------------------------------------------ add friend

    private fun showAddFriendDialog() {
        val ctx = requireContext()
        val me = Auth.currentUsername(ctx) ?: return
        val others = Auth.otherAccounts(ctx, me)

        if (others.isEmpty()) {
            // Nothing to pick from: explain the two-account flow instead of
            // letting people type into a void.
            AlertDialog.Builder(ctx)
                .setTitle(R.string.add_friend)
                .setMessage(R.string.no_friends_single_account_long)
                .setPositiveButton(R.string.ok, null)
                .show()
            return
        }

        val labels = others.map { "${it.displayName}   @${it.username}" }.toMutableList()
        labels.add(getString(R.string.type_username_instead))

        AlertDialog.Builder(ctx)
            .setTitle(R.string.add_friend)
            .setItems(labels.toTypedArray()) { _, which ->
                if (which == others.size) {
                    showTypedDialog(ctx, me)
                } else {
                    send(ctx, me, others[which].username)
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showTypedDialog(ctx: android.content.Context, me: String) {
        val input = EditText(ctx).apply {
            hint = getString(R.string.hint_username)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine(true)
            val pad = (20 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 2, pad, pad / 2)
        }

        AlertDialog.Builder(ctx)
            .setTitle(R.string.add_friend)
            .setView(input)
            .setPositiveButton(R.string.send_request) { _, _ ->
                handleTyped(ctx, me, input.text.toString())
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** Sends straight away if the account exists, otherwise offers an invite. */
    private fun handleTyped(ctx: android.content.Context, me: String, typed: String) {
        val target = Auth.targetAccount(ctx, typed)
        if (target != null) {
            send(ctx, me, typed)
            return
        }
        val username = Auth.normalize(typed)
        if (username.isEmpty()) {
            toast("Enter a username")
            return
        }
        if (!Auth.isValidUsername(username)) {
            toast("Usernames are 3-20 characters: a-z, 0-9, _ — got '$username'")
            return
        }
        AlertDialog.Builder(ctx)
            .setTitle(R.string.invite_title)
            .setMessage(getString(R.string.invite_body, username))
            .setPositiveButton(R.string.save_invite) { _, _ ->
                val error = Auth.sendRequest(ctx, me, username, allowUnknown = true)
                if (error == null) {
                    toast(getString(R.string.invite_saved, username))
                    refresh()
                } else {
                    toast(error)
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun send(ctx: android.content.Context, me: String, username: String) {
        val error = Auth.sendRequest(ctx, me, username)
        if (error == null) {
            val target = Auth.find(ctx, username)
            toast("Request sent to ${target?.displayName ?: "@$username"}")
            refresh()
        } else {
            toast(error)
        }
    }

    private fun toast(message: String) {
        Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
    }
}
