package com.aether.chat.ui

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.viewpager2.adapter.FragmentStateAdapter
import com.aether.chat.R
import com.aether.chat.data.Store
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.tabs.TabLayoutMediator
import androidx.viewpager2.widget.ViewPager2

class MainActivity : AppCompatActivity() {

    private lateinit var pagerAdapter: MainPagerAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        setContentView(R.layout.activity_main)

        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.inflateMenu(R.menu.menu_main)
        toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.action_search) {
                pagerAdapter.chatsFragment.toggleSearch()
                true
            } else {
                false
            }
        }

        pagerAdapter = MainPagerAdapter(this)
        val pager = findViewById<ViewPager2>(R.id.pager)
        pager.adapter = pagerAdapter

        val tabs = findViewById<com.google.android.material.tabs.TabLayout>(R.id.tabs)
        TabLayoutMediator(tabs, pager) { tab, position ->
            when (position) {
                0 -> {
                    tab.setText(R.string.tab_chats)
                    tab.setIcon(R.drawable.ic_chat)
                }
                else -> {
                    tab.setText(R.string.tab_calls)
                    tab.setIcon(R.drawable.ic_call)
                }
            }
        }.attach()
    }
}

class MainPagerAdapter(activity: FragmentActivity) : FragmentStateAdapter(activity) {

    val chatsFragment: ChatsFragment = ChatsFragment()
    val callsFragment: CallsFragment = CallsFragment()

    override fun getItemCount(): Int = 2

    override fun createFragment(position: Int): Fragment =
        if (position == 0) chatsFragment else callsFragment
}
