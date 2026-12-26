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
import com.aether.chat.data.Cloud
import com.aether.chat.data.Rtc
import com.aether.chat.data.Social
import com.aether.chat.data.CallEntry
import com.aether.chat.data.Contact
import com.aether.chat.data.Store
import com.aether.chat.util.TimeUtil
import org.json.JSONObject

/**
 * Simulated voice-call screen: "Calling… → Ringing… → connected timer",
 * mute / speaker / video toggles and an end-call button that writes the
 * call into the recent-call log.
 */
class CallActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_CONTACT_ID = "contact_id"
        private const val EXTRA_OUTGOING = "outgoing"
        private const val EXTRA_SDP = "offer_sdp"

        fun start(
            context: Context,
            contactId: String,
            outgoing: Boolean = true,
            offerSdp: String? = null
        ) {
            context.startActivity(
                Intent(context, CallActivity::class.java)
                    .putExtra(EXTRA_CONTACT_ID, contactId)
                    .putExtra(EXTRA_OUTGOING, outgoing)
                    .putExtra(EXTRA_SDP, offerSdp)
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

    // --- real (WebRTC) call state -------------------------------------
    private var cloudCall = false
    private var rtcLive = false
    private var offerSdp: String? = null
    private var cursor: String = ""
    private val handledEvents = HashSet<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Social.me(this) == null) {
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

        offerSdp = intent.getStringExtra(EXTRA_SDP)
        cloudCall = Social.isCloud(this) && contact.id != Store.SYSTEM_ID

        if (cloudCall && startRealtime()) {
            beginSignalling()
        } else {
            startSimulated()
        }
    }

    /** The original on-device flow — also the fallback if WebRTC cannot start. */
    private fun startSimulated() {
        if (outgoing) {
            status.text = getString(R.string.calling)
            schedule({ status.text = getString(R.string.ringing) }, 1_500)
            schedule({ connect() }, 3_600)
        } else {
            status.text = getString(R.string.ringing)
            schedule({ connect() }, 2_400)
        }
    }

    // ------------------------------------------------------- real calls

    private fun startRealtime(): Boolean {
        Rtc.onLocalSdp = { sdp -> push(if (outgoing) "offer" else "answer", "sdp" to sdp) }
        Rtc.onIce = { c ->
            push("ice", "sdp" to c.sdp, "mid" to c.sdpMid, "index" to c.sdpMLineIndex)
        }
        Rtc.onConnected = {
            runOnUiThread { if (!ended && !connected) connect() }
        }
        Rtc.onFailed = { runOnUiThread { status.text = getString(R.string.call_failed) } }

        val started = Rtc.start(this, outgoing)
        if (started && !outgoing) offerSdp?.let { Rtc.acceptRemoteOffer(it) }
        rtcLive = started
        return started
    }

    private fun beginSignalling() {
        status.text = if (outgoing) getString(R.string.calling) else getString(R.string.ringing)
        cursor = Cloud.isoSecondsAgo(45)
        handler.post(pollTick)
    }

    /** Sends one signalling message to the friend. */
    private fun push(kind: String, vararg payload: Pair<String, Any?>) {
        if (!cloudCall) return
        val body = JSONObject()
        for ((k, v) in payload) body.put(k, v)
        Cloud.async({ Cloud.callPush(this, contact.id, kind, body) }) { }
    }

    private val pollTick = object : Runnable {
        override fun run() {
            if (ended || !rtcLive) return
            Cloud.async({ Cloud.pollCallEvents(this@CallActivity, cursor) }) { result ->
                val events = result.getOrElse { emptyList() }
                if (ended) return@async
                for (event in events) {
                    if (!handledEvents.add(event.id)) continue
                    if (event.createdAt > cursor) cursor = event.createdAt
                    if (event.from != contact.id) continue
                    when (event.kind) {
                        "offer" -> if (!outgoing) {
                            Rtc.acceptRemoteOffer(event.payload.optString("sdp"))
                        }
                        "answer" -> if (outgoing) {
                            Rtc.applyAnswer(event.payload.optString("sdp"))
                        }
                        "ice" -> Rtc.addRemoteIce(
                            event.payload.optString("mid"),
                            event.payload.optInt("index", 0),
                            event.payload.optString("candidate")
                        )
                        "decline" -> {
                            status.text = getString(R.string.call_declined)
                            endCall()
                            return@async
                        }
                        "end" -> {
                            if (!connected) status.text = getString(R.string.call_ended)
                            endCall()
                            return@async
                        }
                    }
                }
                if (!ended) handler.postDelayed(this, 1_500)
            }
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
        if (rtcLive) {
            when (button.id) {
                R.id.muteBtn -> Rtc.mute(!active)
                R.id.speakerBtn -> Rtc.speaker(this, !active)
            }
        }
    }

    private fun endCall() {
        if (!::contact.isInitialized) {
            finish()
            return
        }
        if (ended) return
        ended = true
        if (rtcLive) {
            if (!connected) push("decline") else push("end")
            Rtc.close()
            rtcLive = false
        }
        handler.removeCallbacks(pollTick)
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
        if (rtcLive) Rtc.close()
        rtcLive = false
        Rtc.onLocalSdp = null
        Rtc.onIce = null
        Rtc.onConnected = null
        Rtc.onFailed = null
    }
}
