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
import com.aether.chat.data.Account
import com.aether.chat.data.Cloud
import com.aether.chat.data.Social
import com.aether.chat.data.Store

class FriendsFragment : Fragment(R.layout.fragment_friends) {

    private lateinit var adapter: FriendsAdapter
    private lateinit var emptyView: TextView
    private var loading = false

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        emptyView = view.findViewById(R.id.emptyView)
        adapter = FriendsAdapter(
            onAccept = { account ->
                val ctx = requireContext()
                Social.acceptAsync(ctx, account.username) { error ->
                    if (error == null) {
                        toast("You and ${account.displayName} are now friends")
                        reload()
                    } else {
                        toast(error)
                    }
                }
            },
            onDecline = { account ->
                Social.declineAsync(requireContext(), account.username) { reload() }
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
        ).setOnClickListener { showAddFriend() }
    }

    override fun onResume() {
        super.onResume()
        reload()
    }

    /** Pulls fresh state from the server, then renders. */
    fun reload() {
        if (!isAdded || loading) return
        val ctx = requireContext()
        if (!Social.isCloud(ctx)) {
            render()
            return
        }
        loading = true
        Social.refreshAsync(ctx) {
            loading = false
            render()
        }
    }

    /** Renders cards from the local cache — never touches the network. */
    fun render() {
        if (!isAdded) return
        val ctx = requireContext()
        val me = Social.me(ctx) ?: return

        val incoming = Social.incoming(ctx)
        val outgoing = Social.outgoing(ctx)
        val friends = Social.friendsOf(ctx, me)

        val rows = mutableListOf<FriendsAdapter.Row>()
        rows.addAll(incoming.map { FriendsAdapter.Row.RequestRow(it) })
        rows.addAll(outgoing.map { FriendsAdapter.Row.SentRow(it.username, it.displayName, false) })
        rows.addAll(friends.map { FriendsAdapter.Row.FriendRow(it) })
        adapter.items = rows

        emptyView.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        emptyView.text = emptyHint(ctx, me, friends)
    }

    private fun emptyHint(ctx: android.content.Context, me: String, friends: List<Account>): String {
        if (Social.isCloud(ctx)) {
            return getString(R.string.no_friends_cloud)
        }
        val others = Social.addable(ctx, me)
        return if (others.isEmpty()) {
            getString(R.string.no_friends_single_account)
        } else if (friends.isEmpty()) {
            getString(R.string.no_friends_here, others.joinToString(", ") { "@${it.username}" })
        } else {
            getString(R.string.no_friends)
        }
    }

    // ------------------------------------------------------------ add friend

    private fun showAddFriend() {
        val ctx = requireContext()
        val me = Social.me(ctx) ?: return

        if (Social.isCloud(ctx)) {
            showSearchDialog(ctx)
            return
        }

        val others = Social.addable(ctx, me)
        if (others.isEmpty()) {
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
                if (which == others.size) showTypedDialog(ctx) else send(ctx, others[which].username)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** Cloud mode: search the server for a username, then tap to add. */
    private fun showSearchDialog(ctx: android.content.Context) {
        val pad = (20 * resources.displayMetrics.density).toInt()
        val input = EditText(ctx).apply {
            hint = getString(R.string.search_friend_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine(true)
            setPadding(pad, pad / 2, pad, pad / 2)
        }

        AlertDialog.Builder(ctx)
            .setTitle(R.string.add_friend)
            .setView(input)
            .setPositiveButton(R.string.search) { _, _ ->
                val query = input.text.toString()
                toast(getString(R.string.searching))
                Social.search(ctx, query) { hits -> showResults(ctx, query, hits) }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showResults(ctx: android.content.Context, query: String, hits: List<Account>) {
        if (!isAdded) return
        if (hits.isEmpty()) {
            val name = com.aether.chat.data.Auth.normalize(query)
            AlertDialog.Builder(ctx)
                .setTitle(R.string.add_friend)
                .setMessage(getString(R.string.no_account_yet, name))
                .setPositiveButton(R.string.save_invite) { _, _ -> send(ctx, name) }
                .setNegativeButton(R.string.cancel, null)
                .show()
            return
        }
        val labels = hits.map { "${it.displayName}   @${it.username}" }.toTypedArray()
        AlertDialog.Builder(ctx)
            .setTitle(R.string.add_friend)
            .setItems(labels) { _, which -> send(ctx, hits[which].username) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showTypedDialog(ctx: android.content.Context) {
        val pad = (20 * resources.displayMetrics.density).toInt()
        val input = EditText(ctx).apply {
            hint = getString(R.string.hint_username)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine(true)
            setPadding(pad, pad / 2, pad, pad / 2)
        }

        AlertDialog.Builder(ctx)
            .setTitle(R.string.add_friend)
            .setView(input)
            .setPositiveButton(R.string.send_request) { _, _ ->
                send(ctx, input.text.toString())
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun send(ctx: android.content.Context, username: String) {
        toast(getString(R.string.sending))
        Social.sendRequestAsync(ctx, username) { error ->
            if (error == null) {
                toast(getString(R.string.request_sent_to, username))
                reload()
            } else {
                toast(error)
            }
        }
    }

    private fun toast(message: String) {
        if (!isAdded) return
        Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
    }
}
