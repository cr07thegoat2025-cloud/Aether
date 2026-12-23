package com.aether.chat.ui

import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.aether.chat.R
import com.aether.chat.data.Store

class CallsFragment : Fragment(R.layout.fragment_calls) {

    private lateinit var adapter: CallsAdapter
    private lateinit var emptyView: TextView

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        emptyView = view.findViewById(R.id.emptyView)
        adapter = CallsAdapter(
            onOpen = { item ->
                CallActivity.start(requireContext(), item.contact.id, item.entry.outgoing)
            },
            onCall = { item ->
                CallActivity.start(requireContext(), item.contact.id, outgoing = true)
            }
        )

        val list = view.findViewById<RecyclerView>(R.id.callList)
        list.layoutManager = LinearLayoutManager(requireContext())
        list.adapter = adapter
        list.addItemDecoration(SimpleDivider())

        view.findViewById<com.google.android.material.floatingactionbutton.FloatingActionButton>(
            R.id.fabNewCall
        ).setOnClickListener { showNewCallDialog() }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    fun refresh() {
        if (!isAdded) return
        adapter.items = Store.calls().mapNotNull { entry ->
            Store.contact(entry.contactId)?.let { CallItem(entry, it) }
        }
        emptyView.visibility = if (adapter.items.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun showNewCallDialog() {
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
            .setItems(names) { _, which ->
                CallActivity.start(requireContext(), contacts[which].id, outgoing = true)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
}
