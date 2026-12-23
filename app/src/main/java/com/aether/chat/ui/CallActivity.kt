package com.aether.chat.ui

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.ImageButton
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.aether.chat.R
import com.aether.chat.data.Auth
import com.aether.chat.data.CallEntry
import com.aether.chat.data.Contact
import com.aether.chat.data.Store
import com.aether.chat.util.TimeUtil

/**
 * Simulated voice-call screen: "Calling… → Ringing… → connected timer",
 * mute / speaker / video toggles and an end-call button that writes the
 * call into the recent-call log.
 */
class CallActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_CONTACT_ID = "contact_id"
        private const val EXTRA_OUTGOING = "outgoing"

        fun start(context: Context, contactId: String, outgoing: Boolean = true) {
            context.startActivity(
                Intent(context, CallActivity::class.java)
                    .putExtra(EXTRA_CONTACT_ID, contactId)
                    .putExtra(EXTRA_OUTGOING, outgoing)
            )
        }
    }

    private lateinit var contact: Contact
    private var outgoing = true
    private var connected = false
    private var connectedAt = 0L
    private var ended = false

    private val handler = Handler(Looper.getMainLooper())
    private val pending = mutableListOf<Runnable>()
    private var timerTick: Runnable? = null

    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Auth.currentUsername(this) == null) {
            startActivity(android.content.Intent(this, AuthActivity::class.java))
            finish()
            return
        }
        Store.init(this)

        val contactId = intent.getStringExtra(EXTRA_CONTACT_ID)
        val loaded = contactId?.let { Store.contact(it) }
        if (loaded == null) {
            finish()
            return
        }
        contact = loaded
        outgoing = intent.getBooleanExtra(EXTRA_OUTGOING, true)

        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_call)

        findViewById<TextView>(R.id.callName).text = contact.name
        val avatar = findViewById<TextView>(R.id.callAvatar)
        avatar.text = ChatsAdapter.initials(contact.name)
        avatar.background = ChatsAdapter.circle(contact.color)

        status = findViewById(R.id.callStatus)

        findViewById<ImageButton>(R.id.endCallBtn).setOnClickListener { endCall() }
        findViewById<ImageButton>(R.id.muteBtn).setOnClickListener { toggleButton(it as ImageButton) }
        findViewById<ImageButton>(R.id.speakerBtn).setOnClickListener { toggleButton(it as ImageButton) }
        findViewById<ImageButton>(R.id.videoBtn).setOnClickListener { toggleButton(it as ImageButton) }

        if (outgoing) {
            status.text = getString(R.string.calling)
            schedule({ status.text = getString(R.string.ringing) }, 1_500)
            schedule({ connect() }, 3_600)
        } else {
            status.text = getString(R.string.ringing)
            schedule({ connect() }, 2_400)
        }
    }

    override fun onBackPressed() {
        endCall()
    }

    private fun connect() {
        if (ended) return
        connected = true
        connectedAt = SystemClock.elapsedRealtime()
        val tick = object : Runnable {
            override fun run() {
                if (ended) return
                status.text = TimeUtil.duration(SystemClock.elapsedRealtime() - connectedAt)
                handler.postDelayed(this, 500)
            }
        }
        timerTick = tick
        handler.postDelayed(tick, 0)
    }

    private fun schedule(action: Runnable, delayMs: Long) {
        pending.add(action)
        handler.postDelayed(action, delayMs)
    }

    private fun toggleButton(button: ImageButton) {
        val active = button.tag as? Boolean ?: false
        button.tag = !active
        if (!active) {
            button.setBackgroundResource(R.drawable.bg_round_call_active)
            button.imageTintList = ColorStateList.valueOf(0xFF111B21.toInt())
        } else {
            button.setBackgroundResource(R.drawable.bg_round_call)
            button.imageTintList = ColorStateList.valueOf(android.graphics.Color.WHITE)
        }
    }

    private fun endCall() {
        if (!::contact.isInitialized) {
            finish()
            return
        }
        if (ended) return
        ended = true
        for (r in pending) handler.removeCallbacks(r)
        pending.clear()
        timerTick?.let { handler.removeCallbacks(it) }
        timerTick = null

        val durationSec = if (connected) {
            (SystemClock.elapsedRealtime() - connectedAt) / 1000
        } else {
            0L
        }
        Store.addCall(
            CallEntry(
                contactId = contact.id,
                outgoing = outgoing,
                ts = System.currentTimeMillis(),
                durationSec = durationSec
            )
        )
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
        pending.clear()
    }
}
