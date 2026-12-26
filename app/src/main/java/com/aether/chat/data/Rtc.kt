package com.aether.chat.data

import android.content.Context
import android.media.AudioManager
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription

/**
 * Peer-to-peer **voice** calls (WebRTC), signalled through the Aether server.
 *
 * Flow: caller creates an offer → pushes it as a `call` event → the callee's
 * app rings, accepts, sets the offer and pushes an answer → both sides trickle
 * ICE candidates. Audio is peer-to-peer; the server only carries the handful of
 * signalling messages.
 *
 * Everything is wrapped defensively: if WebRTC cannot start (no library, bad
 * network, no permission) the UI degrades to the plain call screen instead of
 * crashing.
 */
object Rtc {

    private var factory: PeerConnectionFactory? = null
    private var peer: PeerConnection? = null
    private var audioSource: AudioSource? = null
    private var audioTrack: AudioTrack? = null
    private var muted = false

    var onLocalSdp: ((String) -> Unit)? = null       // offer or answer to send
    var onIce: ((IceCandidate) -> Unit)? = null      // candidate to send
    var onConnected: (() -> Unit)? = null
    var onFailed: ((String) -> Unit)? = null

    val isRunning: Boolean get() = peer != null

    /** One-time WebRTC initialisation. */
    fun init(ctx: Context): Boolean = runCatching {
        if (factory != null) return true
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(ctx.applicationContext)
                .createInitializationOptions()
        )
        factory = PeerConnectionFactory.builder().createPeerConnectionFactory()
        factory != null
    }.getOrElse { false }

    /**
     * Builds the peer connection and, when [isCaller], creates the offer.
     * Returns false if the audio engine could not start.
     */
    fun start(ctx: Context, isCaller: Boolean): Boolean = runCatching {
        if (!init(ctx)) return false
        close()

        val f = factory ?: return false
        audioSource = f.createAudioSource(MediaConstraints())
        audioTrack = f.createAudioTrack("aether_audio", audioSource)

        val ice = listOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer()
        )
        val config = PeerConnection.RTCConfiguration(ice).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
        }

        peer = f.createPeerConnection(config, observer) ?: return false
        audioTrack?.let { track -> peer?.addTrack(track, listOf("aether_stream")) }

        mute(muted)

        if (isCaller) {
            peer?.createOffer(object : SdpObserverAdapter() {
                override fun onCreateSuccess(sdp: SessionDescription) {
                    peer?.setLocalDescription(SdpObserverAdapter(), sdp)
                    onLocalSdp?.invoke(sdp.description)
                }
            }, MediaConstraints())
        }
        true
    }.getOrElse { false }

    /** Callee side: apply the caller's offer and produce an answer. */
    fun acceptRemoteOffer(offerSdp: String) {
        runCatching {
            val sdp = SessionDescription(SessionDescription.Type.OFFER, offerSdp)
            peer?.setRemoteDescription(object : SdpObserverAdapter() {
                override fun onSetSuccess() {
                    peer?.createAnswer(object : SdpObserverAdapter() {
                        override fun onCreateSuccess(answer: SessionDescription) {
                            peer?.setLocalDescription(SdpObserverAdapter(), answer)
                            onLocalSdp?.invoke(answer.description)
                        }
                    }, MediaConstraints())
                }
            }, sdp)
        }
    }

    /** Caller side: apply the callee's answer. */
    fun applyAnswer(answerSdp: String) {
        runCatching {
            peer?.setRemoteDescription(
                SdpObserverAdapter(),
                SessionDescription(SessionDescription.Type.ANSWER, answerSdp)
            )
        }
    }

    fun addRemoteIce(mid: String, index: Int, candidate: String) {
        runCatching {
            peer?.addIceCandidate(IceCandidate(mid, index, candidate))
        }
    }

    fun mute(value: Boolean) {
        muted = value
        runCatching { audioTrack?.setEnabled(!value) }
    }

    /** Routes call audio to the loudspeaker or the earpiece. */
    fun speaker(ctx: Context, on: Boolean) {
        runCatching {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = on
            am.mode = AudioManager.MODE_IN_COMMUNICATION
        }
    }

    fun close() {
        runCatching { peer?.close() }
        runCatching { peer?.dispose() }
        runCatching { audioTrack?.dispose() }
        runCatching { audioSource?.dispose() }
        peer = null
        audioTrack = null
        audioSource = null
        muted = false
    }

    // ------------------------------------------------------------- internals

    private val observer = object : PeerConnection.Observer {
        override fun onSignalingChange(state: PeerConnection.SignalingState) = Unit

        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {
            when (state) {
                PeerConnection.IceConnectionState.CONNECTED,
                PeerConnection.IceConnectionState.COMPLETED -> onConnected?.invoke()
                PeerConnection.IceConnectionState.FAILED -> onFailed?.invoke("Connection failed")
                else -> Unit
            }
        }

        override fun onConnectionChange(state: PeerConnection.PeerConnectionState) {
            if (state == PeerConnection.PeerConnectionState.CONNECTED) onConnected?.invoke()
            if (state == PeerConnection.PeerConnectionState.FAILED) onFailed?.invoke("Connection failed")
        }

        override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) = Unit

        override fun onIceCandidate(candidate: IceCandidate) {
            onIce?.invoke(candidate)
        }

        override fun onIceCandidatesRemoved(candidates: Array<IceCandidate>) = Unit
        override fun onAddStream(stream: MediaStream) = Unit
        override fun onRemoveStream(stream: MediaStream) = Unit
        override fun onDataChannel(channel: DataChannel) = Unit
        override fun onRenegotiationNeeded() = Unit
        override fun onAddTrack(receiver: RtpReceiver, mediaStreams: Array<MediaStream>) = Unit
    }

    private open class SdpObserverAdapter : SdpObserver {
        override fun onCreateSuccess(sdp: SessionDescription) {}
        override fun onSetSuccess() {}
        override fun onCreateFailure(error: String) {}
        override fun onSetFailure(error: String) {}
    }

    /** Unused but kept for clarity when logging track types. */
    private fun ignoreTrack(track: MediaStreamTrack?) = track
}
