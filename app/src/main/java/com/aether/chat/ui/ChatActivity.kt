package com.aether.chat.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.aether.chat.R
import com.aether.chat.data.Social
import com.aether.chat.data.Sync
import com.aether.chat.data.Message
import com.aether.chat.data.MsgType
import com.aether.chat.data.Store
import com.aether.chat.util.TimeUtil
import com.google.android.material.bottomsheet.BottomSheetDialog
import java.io.File
import java.util.Random

class ChatActivity : AppCompatActivity(), ChatAdapter.Listener {

    companion object {
        private const val EXTRA_CHAT_ID = "chat_id"

        fun start(context: Context, contactId: String) {
            context.startActivity(
                Intent(context, ChatActivity::class.java)
                    .putExtra(EXTRA_CHAT_ID, contactId)
            )
        }
    }

    private lateinit var chat: com.aether.chat.data.Chat
    private lateinit var adapter: ChatAdapter
    private lateinit var recycler: RecyclerView
    private lateinit var inputBar: LinearLayout
    private lateinit var recordingBar: LinearLayout
    private lateinit var recTimer: TextView
    private lateinit var messageInput: EditText
    private lateinit var micBtn: ImageButton
    private lateinit var sendBtn: ImageButton

    private val handler = Handler(Looper.getMainLooper())
    private val random = Random()

    private var recorder: VoiceRecorder? = null
    private var recTick: Runnable? = null

    private var player: android.media.MediaPlayer? = null
    private var playingId: String? = null
    private var playTick: Runnable? = null

    private val micPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                startRecording()
            } else {
                Toast.makeText(this, R.string.mic_permission_needed, Toast.LENGTH_LONG).show()
            }
        }

    private val docPicker =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) importDocument(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Social.me(this) == null) {
            startActivity(Intent(this, AuthActivity::class.java))
            finish()
            return
        }
        Store.init(this)

        val chatId = intent.getStringExtra(EXTRA_CHAT_ID)
        val loaded = chatId?.let { Store.chat(it) }
        if (loaded == null) {
            finish()
            return
        }
        chat = loaded
        Store.markRead(chat.contact.id)

        setContentView(R.layout.activity_chat)
        setupHeader()
        setupInput()

        adapter = ChatAdapter(chat.messages, this)
        recycler = findViewById(R.id.messageList)
        recycler.layoutManager = LinearLayoutManager(this).apply { stackFromEnd = true }
        recycler.adapter = adapter

        handler.post { scrollToEnd() }
    }

    override fun onResume() {
        super.onResume()
        if (!::chat.isInitialized) return
        Store.markRead(chat.contact.id)
        adapter.notifyDataSetChanged()
        startPolling()
    }

    override fun onPause() {
        super.onPause()
        stopPolling()
    }

    private val pollTick = object : Runnable {
        override fun run() {
            if (!::chat.isInitialized) return
            Sync.pullAsync(this@ChatActivity) { count ->
                if (count > 0 && !isFinishing) {
                    Store.markRead(chat.contact.id)
                    adapter.notifyDataSetChanged()
                    handler.post { scrollToEnd() }
                }
            }
            handler.postDelayed(this, 2_500)
        }
    }

    private fun startPolling() {
        handler.removeCallbacks(pollTick)
        if (Sync.needsCloud(this)) handler.postDelayed(pollTick, 1_200)
    }

    private fun stopPolling() {
        handler.removeCallbacks(pollTick)
    }

    override fun onStop() {
        super.onStop()
        stopPlayback()
        if (recorder?.isRecording == true) cancelRecording()
    }

    override fun onDestroy() {
        super.onDestroy()
        recTick?.let { handler.removeCallbacks(it) }
        recTick = null
        stopPlayback()
        handler.removeCallbacksAndMessages(null)
    }

    // ------------------------------------------------------------------ setup

    private fun setupHeader() {
        val contact = chat.contact

        findViewById<ImageButton>(R.id.backBtn).setOnClickListener { finish() }
        findViewById<ImageButton>(R.id.callBtn).setOnClickListener {
            CallActivity.start(this, contact.id, outgoing = true)
        }

        val avatar = findViewById<TextView>(R.id.toolbarAvatar)
        avatar.text = ChatsAdapter.initials(contact.name)
        avatar.background = ChatsAdapter.circle(contact.color)

        findViewById<TextView>(R.id.toolbarTitle).text = contact.name

        val status = findViewById<TextView>(R.id.toolbarStatus)
        status.text = if (contact.id == Store.SYSTEM_ID) {
            getString(R.string.official_account)
        } else {
            "@${contact.id}"
        }
    }

    private fun setupInput() {
        inputBar = findViewById(R.id.inputBar)
        recordingBar = findViewById(R.id.recordingBar)
        recTimer = findViewById(R.id.recTimer)
        messageInput = findViewById(R.id.messageInput)
        micBtn = findViewById(R.id.micBtn)
        sendBtn = findViewById(R.id.sendBtn)

        messageInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val hasText = !s.isNullOrBlank()
                sendBtn.visibility = if (hasText) View.VISIBLE else View.GONE
                micBtn.visibility = if (hasText) View.GONE else View.VISIBLE
            }
        })

        sendBtn.setOnClickListener {
            if (recorder?.isRecording == true) stopAndSendRecording() else sendText()
        }
        micBtn.setOnClickListener {
            if (recorder?.isRecording == true) {
                stopAndSendRecording()
            } else {
                ensureMicAndRecord()
            }
        }
        findViewById<ImageButton>(R.id.attachBtn).setOnClickListener { showAttachSheet() }
        findViewById<ImageButton>(R.id.recCancel).setOnClickListener { cancelRecording() }
        findViewById<ImageButton>(R.id.recSend).setOnClickListener { stopAndSendRecording() }
    }

    // ------------------------------------------------------------------ text

    private fun sendText() {
        val text = messageInput.text.toString().trim()
        if (text.isEmpty()) {
            Toast.makeText(this, R.string.empty_message, Toast.LENGTH_SHORT).show()
            return
        }
        val message = Message(
            id = Store.newId(),
            chatId = chat.contact.id,
            type = MsgType.TEXT,
            body = text,
            outgoing = true,
            delivered = false
        )
        Store.addMessage(chat.contact.id, message)
        messageInput.setText("")
        onMessageAdded(message)
        scheduleDelivery(message)
        Sync.upload(this, chat.contact.id, message)
        scheduleReply()
    }

    private fun onMessageAdded(message: Message) {
        adapter.notifyItemInserted(adapter.itemCount - 1)
        handler.post { scrollToEnd() }
    }

    private fun scheduleDelivery(message: Message) {
        handler.postDelayed({
            message.delivered = true
            Store.save()
            if (!isFinishing && !isDestroyed) {
                val index = chat.messages.indexOfFirst { it.id == message.id }
                if (index >= 0) adapter.notifyItemChanged(index)
            }
        }, 700)
    }

    private fun scheduleReply() {
        val reply = Store.nextReply(chat.contact.id) ?: return
        val delay = 1_000L + (random.nextDouble() * 1_500).toLong()
        handler.postDelayed({
            val incoming = Message(
                id = Store.newId(),
                chatId = chat.contact.id,
                type = MsgType.TEXT,
                body = reply,
                outgoing = false
            )
            val active = !isFinishing && !isDestroyed
            Store.addIncoming(chat.contact.id, incoming, markAsRead = active)
            if (active) {
                adapter.notifyItemInserted(adapter.itemCount - 1)
                scrollToEnd()
            }
        }, delay)
    }

    // ---------------------------------------------------------------- voice

    private fun ensureMicAndRecord() {
        val granted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) startRecording() else micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun startRecording() {
        if (recorder?.isRecording == true) return
        val r = VoiceRecorder(this)
        if (!r.start()) {
            Toast.makeText(this, R.string.mic_permission_needed, Toast.LENGTH_LONG).show()
            return
        }
        recorder = r
        inputBar.visibility = View.GONE
        recordingBar.visibility = View.VISIBLE
        recTimer.text = TimeUtil.duration(0)

        val tick = object : Runnable {
            override fun run() {
                recTimer.text = TimeUtil.duration(r.elapsedMs())
                handler.postDelayed(this, 200)
            }
        }
        recTick = tick
        handler.postDelayed(tick, 0)
    }

    private fun stopAndSendRecording() {
        val r = recorder ?: return
        val result = r.stop()
        resetRecordingUi()
        if (result == null) return
        val (file, duration) = result
        if (duration < 600) {
            file.delete()
            Toast.makeText(this, R.string.recording_too_short, Toast.LENGTH_SHORT).show()
            return
        }
        val message = Message(
            id = Store.newId(),
            chatId = chat.contact.id,
            type = MsgType.VOICE,
            mediaPath = file.absolutePath,
            durationMs = duration,
            outgoing = true,
            delivered = false
        )
        Store.addMessage(chat.contact.id, message)
        onMessageAdded(message)
        scheduleDelivery(message)
        Sync.upload(this, chat.contact.id, message)
        scheduleReply()
    }

    private fun cancelRecording() {
        recorder?.cancel()
        resetRecordingUi()
    }

    private fun resetRecordingUi() {
        recTick?.let { handler.removeCallbacks(it) }
        recTick = null
        recorder = null
        recordingBar.visibility = View.GONE
        inputBar.visibility = View.VISIBLE
    }

    // ------------------------------------------------------------- documents

    private fun showAttachSheet() {
        val sheet = BottomSheetDialog(this)
        val content = layoutInflater.inflate(R.layout.sheet_document, null)
        content.findViewById<View>(R.id.docRow).setOnClickListener {
            sheet.dismiss()
            docPicker.launch(arrayOf("*/*"))
        }
        sheet.setContentView(content)
        sheet.show()
    }

    private fun importDocument(uri: Uri) {
        try {
            var name = "document"
            contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (index >= 0 && cursor.moveToFirst()) {
                    name = cursor.getString(index) ?: name
                }
            }
            name = name.replace('/', '_').replace('\\', '_')
            val dest = File(File(filesDir, "docs"), "${System.currentTimeMillis()}_$name")
            val input = contentResolver.openInputStream(uri)
            if (input == null) {
                Toast.makeText(this, R.string.no_app_to_open, Toast.LENGTH_SHORT).show()
                return
            }
            input.use { source ->
                dest.outputStream().use { source.copyTo(it) }
            }
            val message = Message(
                id = Store.newId(),
                chatId = chat.contact.id,
                type = MsgType.DOC,
                body = name,
                mediaPath = dest.absolutePath,
                sizeBytes = dest.length(),
                outgoing = true,
                delivered = false
            )
            Store.addMessage(chat.contact.id, message)
            onMessageAdded(message)
            scheduleDelivery(message)
            Sync.upload(this, chat.contact.id, message)
            scheduleReply()
        } catch (e: Exception) {
            e.printStackTrace()
            Toast.makeText(this, R.string.no_app_to_open, Toast.LENGTH_SHORT).show()
        }
    }

    private fun openDocument(message: Message) {
        val file = File(message.mediaPath)
        if (!file.exists()) {
            Toast.makeText(this, R.string.no_app_to_open, Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val view = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, contentResolver.getType(uri) ?: "*/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(view, message.body))
        } catch (e: Exception) {
            Toast.makeText(this, R.string.no_app_to_open, Toast.LENGTH_SHORT).show()
        }
    }

    // -------------------------------------------------------------- playback

    private fun startPlayback(message: Message) {
        val file = File(message.mediaPath)
        if (!file.exists()) {
            Toast.makeText(this, R.string.read_aloud_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val mp = android.media.MediaPlayer()
            mp.setDataSource(file.absolutePath)
            mp.setOnPreparedListener { prepared ->
                prepared.start()
                playingId = message.id
                adapter.setPlaying(message.id)
                val tick = object : Runnable {
                    override fun run() {
                        val current = prepared.currentPosition
                        val total = prepared.duration
                        if (total > 0) adapter.setProgress(current.toFloat() / total)
                        handler.postDelayed(this, 120)
                    }
                }
                playTick = tick
                handler.postDelayed(tick, 120)
            }
            mp.setOnCompletionListener { stopPlayback() }
            mp.setOnErrorListener { _, _, _ ->
                stopPlayback()
                true
            }
            player = mp
            mp.prepareAsync()
        } catch (e: Exception) {
            e.printStackTrace()
            Toast.makeText(this, R.string.read_aloud_unavailable, Toast.LENGTH_SHORT).show()
            stopPlayback()
        }
    }

    private fun stopPlayback() {
        playTick?.let { handler.removeCallbacks(it) }
        playTick = null
        try {
            player?.release()
        } catch (e: Exception) {
            // ignored
        }
        player = null
        if (playingId != null) {
            playingId = null
            adapter.setPlaying(null)
        }
    }

    // --------------------------------------------------------- listener impl

    override fun onPlayPause(message: Message) {
        if (playingId == message.id) {
            stopPlayback()
        } else {
            stopPlayback()
            startPlayback(message)
        }
    }

    override fun onLongPress(message: Message) {
        val options = arrayOf(
            getString(R.string.action_copy),
            getString(R.string.action_delete)
        )
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.msg_actions_title)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("message", message.body))
                        Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show()
                    }
                    1 -> {
                        if (playingId == message.id) stopPlayback()
                        val index = chat.messages.indexOfFirst { it.id == message.id }
                        if (index >= 0) {
                            chat.messages.removeAt(index)
                            Store.save()
                            adapter.notifyItemRemoved(index)
                            Toast.makeText(this, R.string.deleted, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    override fun onOpenDocument(message: Message) = openDocument(message)

    private fun scrollToEnd() {
        if (adapter.itemCount > 0) recycler.scrollToPosition(adapter.itemCount - 1)
    }
}
