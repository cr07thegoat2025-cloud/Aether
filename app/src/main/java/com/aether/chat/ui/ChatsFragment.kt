package com.aether.chat.ui

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.aether.chat.R
import com.aether.chat.data.Chat
import com.aether.chat.data.Store

class ChatsFragment : Fragment(R.layout.fragment_chats) {

    private lateinit var adapter: ChatsAdapter
    private lateinit var searchBar: LinearLayout
    private lateinit var searchInput: EditText
    private lateinit var emptyView: TextView
    private var query = ""

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        searchBar = view.findViewById(R.id.searchBar)
        searchInput = view.findViewById(R.id.searchInput)
        emptyView = view.findViewById(R.id.emptyView)

        adapter = ChatsAdapter { chat -> openChat(chat) }

        val list = view.findViewById<RecyclerView>(R.id.chatList)
        list.layoutManager = LinearLayoutManager(requireContext())
        list.adapter = adapter
        list.addItemDecoration(SimpleDivider())

        view.findViewById<ImageButton>(R.id.searchBack).setOnClickListener { hideSearch() }
        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString()?.trim() ?: ""
                refresh()
            }
        })

        view.findViewById<com.google.android.material.floatingactionbutton.FloatingActionButton>(
            R.id.fabNewChat
        ).setOnClickListener { showNewChatDialog() }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    fun refresh() {
        if (!isAdded) return
        val all = Store.chats()
        val shown = if (query.isEmpty()) all else all.filter {
            it.contact.name.contains(query, ignoreCase = true) ||
                it.contact.phone.contains(query, ignoreCase = true)
        }
        adapter.items = shown
        emptyView.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
    }

    /** Called from the toolbar search action. */
    fun toggleSearch() {
        if (!isAdded) return
        if (searchBar.visibility == View.VISIBLE) {
            hideSearch()
        } else {
            searchBar.visibility = View.VISIBLE
            searchInput.requestFocus()
        }
    }

    private fun hideSearch() {
        searchBar.visibility = View.GONE
        searchInput.setText("")
        query = ""
        refresh()
    }

    private fun openChat(chat: Chat) {
        ChatActivity.start(requireContext(), chat.contact.id)
    }

    private fun showNewChatDialog() {
        val contacts = Store.contacts().filter { it.id != Store.SYSTEM_ID }
        if (contacts.isEmpty()) {
            android.widget.Toast.makeText(
                requireContext(),
                R.string.no_friends,
                android.widget.Toast.LENGTH_SHORT
            ).show()
            return
        }
        val names = contacts.map { it.name }.toTypedArray()
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.new_chat)
            .setItems(names) { _, which -> openChat(Store.chats().first { it.contact.id == contacts[which].id }) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
}
