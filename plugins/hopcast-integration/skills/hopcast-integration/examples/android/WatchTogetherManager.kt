// Reference integration of Watch Together on Android (fr.hopcast:sdk-hopcast-android 0.7.2,
// interoperable with iOS HopcastKit 0.7.x). Compile-checked against the 0.7.2 SDK.
// Read watch-together.md first. Copy into the host app and adapt the ADAPT spots.
//
// Dependencies (distribution.md):
//   implementation("fr.hopcast:sdk-hopcast-android:0.7.2")
//   implementation("fr.hopcast:sdk-hopcast-android-media3:0.7.2")   // Media3PlayerClock (optional artifact)
//   implementation("androidx.media3:media3-exoplayer:1.2.1")         // or your Media3 version
//
// Prerequisites (platforms/android.md): the SDK is built with `.setWatchTogetherEnabled(true)` on
// EVERY launch, provisioned, and the D2D engine runs (`HopcastSDK.enableOfflineMode()` or
// `startSharing()`), in the automatic Bluetooth LE + Wi-Fi mode (never NEARBY). Call everything
// here on the main thread; every SDK callback comes back on the main thread.
package com.example.app.hopcast

import android.content.Context
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import fr.hopcast.sdk.watchtogether.WatchTogether
import fr.hopcast.sdk.watchtogether.WatchTogetherByteCounters
import fr.hopcast.sdk.watchtogether.WatchTogetherEndReason
import fr.hopcast.sdk.watchtogether.WatchTogetherError
import fr.hopcast.sdk.watchtogether.WatchTogetherEvent
import fr.hopcast.sdk.watchtogether.WatchTogetherInvitation
import fr.hopcast.sdk.watchtogether.WatchTogetherInvitationListener
import fr.hopcast.sdk.watchtogether.WatchTogetherListener
import fr.hopcast.sdk.watchtogether.WatchTogetherMedia
import fr.hopcast.sdk.watchtogether.WatchTogetherOptions
import fr.hopcast.sdk.watchtogether.WatchTogetherParticipant
import fr.hopcast.sdk.watchtogether.WatchTogetherSession
import fr.hopcast.sdk.watchtogether.WatchTogetherSessionInfo
import fr.hopcast.sdk.watchtogether.WatchTogetherSource
import fr.hopcast.sdk.watchtogether.WatchTogetherState
import fr.hopcast.sdk.watchtogether.WatchTogetherStats
import fr.hopcast.sdk.watchtogether.media3.Media3PlayerClock
import java.io.File

/** One object owns the Watch Together session of the app. Main thread only. */
class WatchTogetherManager(private val context: Context) :
    WatchTogetherListener, WatchTogetherInvitationListener {

    // ---------------------------------------------------------------- UI hooks (main thread)

    var onInvitationsChanged: ((List<WatchTogetherInvitation>) -> Unit)? = null
    var onStateChanged: ((WatchTogetherState) -> Unit)? = null
    var onParticipantsChanged: ((List<WatchTogetherParticipant>) -> Unit)? = null
    /** e.g. "Reconnecting…"; null clears it. */
    var onStatusMessage: ((String?) -> Unit)? = null
    var onError: ((String) -> Unit)? = null
    /** The player is ready: bind [uiPlayer] to your PlayerView. */
    var onPlayerReady: ((Player) -> Unit)? = null
    /** The session is over: leave the player screen. */
    var onSessionEnded: (() -> Unit)? = null

    var invitations: List<WatchTogetherInvitation> = emptyList(); private set
    var session: WatchTogetherSession? = null; private set

    private var player: ExoPlayer? = null
    /**
     * What the UI shows. Its controls (play, pause, seek, speed) go through the session so that
     * everyone follows; the session drives the real player through Media3PlayerClock.
     */
    var uiPlayer: Player? = null; private set

    /** Enable the "Watch together" button with this. */
    val isAvailable: Boolean get() = WatchTogether.isAvailable

    // ------------------------------------------------------------ invitations (guest side)

    /** Call when a screen that can show the banner / list appears. */
    fun startListeningForInvitations() {
        try {
            // While listening, nearby Watch Together devices connect WITHOUT
            // ConnectionListener.onIncomingConnectionRequest.
            WatchTogether.setInvitationListener(this)
            refreshInvitations()
        } catch (e: WatchTogetherError) {
            report(e)
        }
    }

    /** Call when that screen goes away. */
    fun stopListeningForInvitations() {
        try { WatchTogether.setInvitationListener(null) } catch (_: WatchTogetherError) {}
        invitations = emptyList()
        onInvitationsChanged?.invoke(invitations)
    }

    /**
     * Re-read the whole list: several sessions can run nearby. Show them ALL (one banner, or a
     * list when there are several), in this order (discovery order). Never auto-join the first.
     * Also called again when an invitation changes (title, participant count…).
     */
    override fun onInvitation(invitation: WatchTogetherInvitation) = refreshInvitations()

    override fun onInvitationWithdrawn(invitation: WatchTogetherInvitation) = refreshInvitations()

    private fun refreshInvitations() {
        invitations = WatchTogether.invitations
        onInvitationsChanged?.invoke(invitations)
    }

    /** Row label, e.g. "Alice is watching Movie · 3 devices". */
    fun label(invitation: WatchTogetherInvitation): String {
        val count = invitation.participantCount?.let { " · $it device${if (it == 1) "" else "s"}" } ?: ""
        return "${invitation.hostName} is watching ${invitation.title}$count"
    }

    // ------------------------------------------------------------------------------- host

    /**
     * Host a local file (copy a content:// document to app storage first). [itemId] travels in
     * the invitation metadata: opaque, ≤ WatchTogether.MAX_METADATA_BYTES, NO secrets.
     */
    fun host(file: File, title: String, durationSeconds: Double?, itemId: String) {
        val media = WatchTogetherMedia(title, durationSeconds, null /* from the extension */, itemId.toByteArray())
        start { WatchTogether.host(WatchTogetherSource.LocalFile(file), media, listener = this) }
    }

    /**
     * Host a stream from your media server. The origin must answer byte ranges with 206.
     * Headers stay on this device. [serverId] (the sourceGroupId) is yours to define.
     */
    fun host(streamUrl: String, token: String, serverId: String, title: String,
             durationSeconds: Double?, itemId: String) {
        val origin = WatchTogetherSource.Http(
            streamUrl,
            mapOf("Authorization" to "Bearer $token"),                  // ADAPT
            serverId,
        )
        val media = WatchTogetherMedia(title, durationSeconds, null, itemId.toByteArray())
        start { WatchTogether.host(origin, media, listener = this) }
    }

    // ------------------------------------------------------------------------------- join

    fun join(invitation: WatchTogetherInvitation) {
        val options = WatchTogetherOptions().apply {
            // Server streams: give THIS device its own URL and credentials for the same media.
            // Return null to rely on nearby devices only.
            serverSource = { info -> if (info.isServerStream) myServerSource(info) else null }
        }
        start { WatchTogether.join(invitation, options, this) }
    }

    /** ADAPT: build this device's own access to the origin, or return null. */
    private fun myServerSource(info: WatchTogetherSessionInfo): WatchTogetherSource.Http? {
        if (info.sourceGroupId != "media-server-7") return null           // ADAPT: your server id
        val itemId = info.metadata?.toString(Charsets.UTF_8) ?: return null
        return WatchTogetherSource.Http(
            "https://media.example.com/items/$itemId/stream",               // ADAPT
            mapOf("Authorization" to "Bearer ${currentUserToken()}"),
            info.sourceGroupId,
        )
    }

    /** ADAPT: this user's own credential for your server. */
    private fun currentUserToken(): String = "user-token"

    private fun start(make: () -> WatchTogetherSession) {
        try {
            session = make()
        } catch (e: WatchTogetherError.SdkDisabled) {
            onError?.invoke("Sharing is disabled.")                     // key revoked: hide the feature
        } catch (e: WatchTogetherError.NotProvisioned) {
            onError?.invoke("Not provisioned yet.")                     // HopcastSDK.provision(...) first
        } catch (e: WatchTogetherError.InvitationExpired) {
            onError?.invoke("This session is over.")
            refreshInvitations()
        } catch (e: WatchTogetherError) {
            report(e)                                                   // NotEnabled, AlreadyInSession, FileNotFound…
        }
    }

    // ------------------------------- playback controls: through the session so everyone follows

    fun play() { session?.play() }
    fun pause() { session?.pause() }
    fun seek(seconds: Double) { session?.seek(seconds) }
    fun setRate(rate: Float) { session?.setRate(rate) }                // 0 < rate <= 4

    /** The original host that came back takes the lead again. */
    fun resumeControl() { session?.claimMaster() }

    // Offer BOTH actions on the player screen, on every device (host and guests):

    /**
     * "Leave the session": only this device stops; the others keep watching. If this device was
     * leading, the lead passes to another participant at once (MasterChanged, no HostLost).
     */
    fun leave() { session?.leave() }

    /**
     * "Stop playback for everyone": any participant can. The others end with
     * Ended(EndedBy(participantId, name)); this device with Ended(Left).
     */
    fun endForEveryone() { session?.end() }

    /** Call from Activity.onStart(): restarts what the system may have stopped in the background. */
    fun onActivityStart() { session?.resumeAfterForeground() }

    // ------------------------------------------------------------------- WatchTogetherListener

    override fun onPlaybackUrlReady(session: WatchTogetherSession, url: String) {
        // Open the local URL FIRST (http://127.0.0.1:<port>/…, never persist it), then attach.
        val exo = ExoPlayer.Builder(context).build()
        exo.setMediaItem(MediaItem.fromUri(url))
        exo.prepare()
        player = exo
        // The clock talks to the real player; the UI talks to the session (no loop).
        session.attach(Media3PlayerClock(exo))
        val routed = SessionRoutedPlayer(exo, session)
        uiPlayer = routed
        onPlayerReady?.invoke(routed)
    }

    override fun onStateChanged(session: WatchTogetherSession, state: WatchTogetherState) {
        onStateChanged?.invoke(state)
        when (state) {
            WatchTogetherState.Preparing, WatchTogetherState.Active -> onStatusMessage?.invoke(null)
            WatchTogetherState.HostLost -> onStatusMessage?.invoke("Reconnecting…")   // playback continues
            WatchTogetherState.NeedsServerOrSamePlatformPeer ->
                onStatusMessage?.invoke("Move closer to a device that has the video.")
            is WatchTogetherState.Ended -> {
                tearDownPlayer(session)
                when (val r = state.reason) {
                    // Someone chose "Stop for everyone".
                    is WatchTogetherEndReason.EndedBy -> onStatusMessage?.invoke("${r.name} stopped playback.")
                    is WatchTogetherEndReason.Failed -> onError?.invoke("Session failed: ${r.error}")
                    else -> onStatusMessage?.invoke(null)              // Left; SdkDisabled: hide the feature
                }
                onSessionEnded?.invoke()
            }
            else -> Unit                                              // sealed classes may grow
        }
    }

    override fun onParticipantsChanged(session: WatchTogetherSession, participants: List<WatchTogetherParticipant>) {
        onParticipantsChanged?.invoke(participants)
    }

    override fun onEvent(session: WatchTogetherSession, event: WatchTogetherEvent) {
        when (event) {
            // Leader vanished; NOT sent when it left with leave().
            WatchTogetherEvent.HostLost -> onStatusMessage?.invoke("Reconnecting…")
            WatchTogetherEvent.HostRecovered -> onStatusMessage?.invoke(null)
            is WatchTogetherEvent.MasterChanged -> onStatusMessage?.invoke(
                if (event.isLocal) "You now lead playback." else "Another device now leads playback.")
            // The device is still fed by nearby devices.
            is WatchTogetherEvent.ServerSourceFailed -> onError?.invoke("Server access failed: ${event.error}")
            else -> Unit                     // ParticipantJoined/Left, Stalled, Resynced, ServerSourceEnabled, Complete
        }
    }

    private fun tearDownPlayer(session: WatchTogetherSession) {
        session.detach()
        player?.release()
        player = null
        uiPlayer = null
        this.session = null
    }

    // --------------------------------------------------- counters (energy / data) and dashboard

    /** Bytes moved by THIS device since the session started. */
    val counters: WatchTogetherByteCounters? get() = session?.counters

    /** Whole-session view, refreshed about every 2 s: poll it while your dashboard is visible. */
    val stats: WatchTogetherStats? get() = session?.stats

    private fun report(e: Throwable) {
        onError?.invoke(e.message ?: e.toString())
    }

    /** Routes the on-screen controls of a PlayerView through the session. */
    private class SessionRoutedPlayer(private val real: Player, private val session: WatchTogetherSession) :
        ForwardingPlayer(real) {
        override fun play() = session.play()
        override fun pause() = session.pause()
        override fun setPlayWhenReady(playWhenReady: Boolean) = if (playWhenReady) session.play() else session.pause()
        override fun seekTo(positionMs: Long) = session.seek(positionMs / 1000.0)
        override fun seekTo(mediaItemIndex: Int, positionMs: Long) = session.seek(positionMs / 1000.0)
        override fun seekForward() = session.seek((real.currentPosition + real.seekForwardIncrement) / 1000.0)
        override fun seekBack() = session.seek((real.currentPosition - real.seekBackIncrement).coerceAtLeast(0) / 1000.0)
        override fun setPlaybackSpeed(speed: Float) = session.setRate(speed)
    }
}
