package com.aether.chat.ui

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.viewpager2.adapter.FragmentStateAdapter
import com.aether.chat.R
import com.aether.chat.data.Cloud
import com.aether.chat.data.Social
import com.aether.chat.data.Sync
import com.aether.chat.data.Store
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.tabs.TabLayout
import com.google.android.material.tabs.TabLayoutMediator
import androidx.viewpager2.widget.ViewPager2

class MainActivity : AppCompatActivity() {

    private lateinit var pagerAdapter: MainPagerAdapter
    private var tabsRef: TabLayout? = null
    private var announcedRequests = -1
    private var ringing = false
    private var lastRungCallId: String? = null
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())

    /** Pulls new messages + friendship changes while the app is in front. */
    private val ticker = object : Runnable {
        override fun run() {
            Sync.pullAsync(this@MainActivity) { count ->
                if (count > 0 && !isFinishing) pagerAdapter.chatsFragment.refresh()
            }
            Social.refreshAsync(this@MainActivity) {
                if (isFinishing) return@refreshAsync
                updateFriendBadge()
                pagerAdapter.friendsFragment.render()
            }
            if (Social.isCloud(this@MainActivity)) ringIfCalled()
            handler.postDelayed(this, 4_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Social.me(this) == null) {
            startActivity(Intent(this, AuthActivity::class.java))
            finish()
            return
        }
        Store.init(this)

        setContentView(R.layout.activity_main)

        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.inflateMenu(R.menu.menu_main)
        toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_search -> {
                    pagerAdapter.chatsFragment.toggleSearch()
                    true
                }
                R.id.action_about -> {
                    showAbout()
                    true
                }
                R.id.action_logout -> {
                    confirmLogout()
                    true
                }
                else -> false
            }
        }

        pagerAdapter = MainPagerAdapter(this)
        val pager = findViewById<ViewPager2>(R.id.pager)
        pager.adapter = pagerAdapter

        val tabs = findViewById<TabLayout>(R.id.tabs)
        tabsRef = tabs
        TabLayoutMediator(tabs, pager) { tab, position ->
            when (position) {
                0 -> {
                    tab.setText(R.string.tab_chats)
                    tab.setIcon(R.drawable.ic_chat)
                }
                1 -> {
                    tab.setText(R.string.tab_friends)
                    tab.setIcon(R.drawable.ic_person)
                }
                else -> {
                    tab.setText(R.string.tab_calls)
                    tab.setIcon(R.drawable.ic_call)
                }
            }
        }.attach()

        // Lists are cached per tab, so refresh whichever one becomes visible:
        // a new friendship shows up in Chats/Calls straight after accepting.
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                when (position) {
                    0 -> pagerAdapter.chatsFragment.refresh()
                    1 -> pagerAdapter.friendsFragment.reload()
                    else -> pagerAdapter.callsFragment.refresh()
                }
                updateFriendBadge()
            }
        })
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(ticker)
    }

    override fun onResume() {
        super.onResume()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
        updateFriendBadge()
        // Tell the recipient that requests are waiting, otherwise they only
        // find them if they happen to open the Friends tab.
        val me = Social.me(this) ?: return
        val waiting = Social.incoming(this).size
        if (waiting > 0 && waiting != announcedRequests) {
            announcedRequests = waiting
            Toast.makeText(
                this,
                resources.getQuantityString(R.plurals.friend_requests_waiting, waiting, waiting),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    /** Rings for an incoming cloud call (offer pushed by a friend). */
    private fun ringIfCalled() {
        if (ringing) return
        Cloud.async({ Cloud.pollCalls(this) }) { result ->
            val events = result.getOrElse { emptyList() }
            val offer = events.lastOrNull { it.kind == "offer" } ?: return@async
            if (offer.id == lastRungCallId) return@async
            if (!Store.hasChat(offer.from)) return@async
            lastRungCallId = offer.id
            ringing = true
            CallActivity.start(
                this,
                offer.from,
                outgoing = false,
                offerSdp = offer.payload.optString("sdp")
            )
            handler.postDelayed({ ringing = false }, 5_000)
        }
    }

    /** Shows "(n)" on the Friends tab while requests are waiting. */
    private fun updateFriendBadge() {
        val tabs = tabsRef ?: return
        val me = Social.me(this) ?: return
        val waiting = Social.incoming(this).size
        val tab = tabs.getTabAt(1) ?: return
        tab.text = if (waiting > 0) {
            getString(R.string.tab_friends_count, waiting)
        } else {
            getString(R.string.tab_friends)
        }
    }

    /** Version + account/friend state, so any problem is reportable in one screenshot. */
    private fun showAbout() {
        val me = Social.me(this) ?: return
        val mode = if (Social.isCloud(this)) {
            "Online — ${Cloud.baseUrl(this)}"
        } else {
            "Offline — local accounts only"
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.about)
            .setMessage("Aether v${versionName()}\n$mode\n\n" + Social.summary(this, me))
            .setPositiveButton(R.string.ok, null)
            .show()
    }

    private fun versionName(): String = try {
        @Suppress("DEPRECATION")
        packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
    } catch (e: Exception) {
        "?"
    }

    private fun confirmLogout() {
        AlertDialog.Builder(this)
            .setTitle(R.string.action_logout)
            .setMessage(R.string.logout_confirm)
            .setPositiveButton(R.string.action_logout) { _, _ ->
                Social.logout(this)
                Store.reset()
                startActivity(Intent(this, AuthActivity::class.java))
                finishAffinity()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
}

class MainPagerAdapter(activity: FragmentActivity) : FragmentStateAdapter(activity) {

    val chatsFragment: ChatsFragment = ChatsFragment()
    val friendsFragment: FriendsFragment = FriendsFragment()
    val callsFragment: CallsFragment = CallsFragment()

    override fun getItemCount(): Int = 3

    override fun createFragment(position: Int): Fragment = when (position) {
        0 -> chatsFragment
        1 -> friendsFragment
        else -> callsFragment
    }
}
