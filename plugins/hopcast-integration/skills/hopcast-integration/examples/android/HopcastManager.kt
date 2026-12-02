// Reference integration of the Hopcast Android SDK (native) — all three modes.
// Compile-checked against fr.hopcast:sdk-hopcast-android 0.7.2. Sends use
// trySendFiles straight to a discovered neighbour: since 0.7.2 the SDK opens the
// link itself (no inviteNeighbors first), and a recipient it cannot link within
// 25 s fails with TransferFailed(CONNECTION_TIMEOUT). The kill switch (key
// revocation) is wired before build(). Also apply platforms/android.md: minSdk 26,
// a declared connectedDevice foreground service, buildOrThrow() (or check
// HopcastSDK.integrationError), getMissingPermissions() before startSharing,
// optional onOutgoingPendingPayload, and peerInfo(id)?.alias ?: displayName.
// Never call setOfflineTransport. Watch Together: WatchTogetherManager.kt.
//
// Copy into the host app (adapt the package) and the marked spots. One class
// owns the SDK: build, provisioning, listeners, offline (manual) flow and
// online inventory.
//
// Order that matters on Android:
//   runtime permissions  →  build  →  provision (once, online)  →  listeners  →  enable…Mode()
package com.example.app.hopcast

import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import fr.hopcast.sdk.HopcastIdentityException
import fr.hopcast.sdk.HopcastSDK
import fr.hopcast.sdk.enums.ConnectionState
import fr.hopcast.sdk.enums.IncomingTransferPolicy
import fr.hopcast.sdk.enums.InfraType
import fr.hopcast.sdk.enums.Mode
import fr.hopcast.sdk.enums.SendRefusalReason
import fr.hopcast.sdk.enums.TransferErrorReason
import fr.hopcast.sdk.enums.TransferEvent
import fr.hopcast.sdk.listeners.ConnectionListener
import fr.hopcast.sdk.listeners.DeviceDiscoveryListener
import fr.hopcast.sdk.listeners.OnlineEventListener
import fr.hopcast.sdk.listeners.TransferHandoffListener
import fr.hopcast.sdk.listeners.TransferListener
import fr.hopcast.sdk.model.BulkPeerOutcome
import fr.hopcast.sdk.model.Neighbor
import fr.hopcast.sdk.model.OnlineConfig
import fr.hopcast.sdk.model.SendFilesResult
import fr.hopcast.sdk.model.TransferHandoff
import fr.hopcast.sdk.model.TransferInvitation
import java.io.File
import java.io.IOException

class HopcastManager(
    private val context: Context,
    /** OFFLINE_ONLY, ONLINE_ONLY or HYBRID. */
    private val mode: Mode,
    /**
     * Where received files land. In online/hybrid it is ALSO where the SDK looks for
     * content to serve: `cacheDirectory/<contentId>` (file name == content id).
     */
    val cacheDirectory: File = File(context.filesDir, "hopcast"),
) : DeviceDiscoveryListener, ConnectionListener, TransferListener, OnlineEventListener,
    TransferHandoffListener {

    companion object {
        private const val TAG = "HopcastManager"
        private const val LISTENER_TAG = "app"

        /** ADAPT: discovery namespace — same value on every device of your app. */
        const val SERVICE_ID = "acmeshare"

        /** Runtime permissions still to request (pass to ActivityResultContracts.RequestMultiplePermissions). */
        fun missingPermissions(context: Context): List<String> =
            HopcastSDK.getRequiredPermissions().filter {
                ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
            }
    }

    private val main = Handler(Looper.getMainLooper())

    /** Latest neighbour snapshot — the only valid source of endpointIds (volatile, never persist). */
    @Volatile var neighbors: List<Neighbor> = emptyList(); private set
    private val connected = mutableSetOf<String>()

    /** Content ids this device holds (online/hybrid). Re-declared on every cloud (re)connect. */
    private val inventory = mutableSetOf<String>()
    @Volatile var cloudReady = false; private set

    /** UI hooks — invoked on the main thread. */
    var onNeighbors: ((List<Neighbor>) -> Unit)? = null
    var onFileReceived: ((File, Neighbor) -> Unit)? = null
    var onProgress: ((transferId: String, fraction: Float) -> Unit)? = null
    var onError: ((String) -> Unit)? = null
    /** The SDK key was revoked (kill switch): hide every sharing feature. Main thread. */
    var onDisabled: (() -> Unit)? = null

    /** `true` once the SDK key was revoked: Hopcast is a no-op until a build ships a new key. */
    val isDisabled: Boolean get() = HopcastSDK.isDisabled

    // ---------------------------------------------------------------- startup

    /**
     * Call once runtime permissions are granted, after the app's login.
     * [sdkKey] must be injected (BuildConfig from local.properties / CI secret), never committed.
     * [lifecycleOwner]: discovery follows its lifecycle; null ⇒ runs until [stop].
     */
    fun start(sdkKey: String, userId: String, deviceName: String, lifecycleOwner: LifecycleOwner?) {
        cacheDirectory.mkdirs()
        // Kill switch: register BEFORE build(). Told once, on the main thread.
        HopcastSDK.setSdkDisabledListener { main.post { onDisabled?.invoke() } }
        val builder = HopcastSDK.Builder(deviceName, context.applicationContext, lifecycleOwner, cacheDirectory)
            .setMode(mode)
            .setServiceId(SERVICE_ID)
            // Offline-only: ask before connecting. Online/hybrid: cloud-driven connections
            // must not wait for a prompt.
            .setAutoAcceptConnections(mode != Mode.OFFLINE_ONLY)
            .setIncomingTransferPolicy(IncomingTransferPolicy.MANUAL)
            // 0.5.2 / NEARBY only: keeps the link across sends. No effect in the
            // 0.6.0 automatic mode (links are kept); safe to delete there.
            .setAutoDisconnectAfterTransfer(false)
        if (mode != Mode.OFFLINE_ONLY) {
            builder.setOnlineConfig(OnlineConfig())   // defaults only — the backend is SDK-owned
        }
        builder.build()                               // singleton; later builds are ignored until release()
        // A process that starts already disabled is not notified again: check it.
        if (HopcastSDK.isDisabled) main.post { onDisabled?.invoke() }

        HopcastSDK.setDeviceDiscoveryListener(this)
        HopcastSDK.setConnectionListener(this, LISTENER_TAG)
        HopcastSDK.setTransferListener(this, LISTENER_TAG)
        if (mode != Mode.OFFLINE_ONLY) {
            HopcastSDK.setOnlineEventListener(this, LISTENER_TAG)
            HopcastSDK.setTransferHandoffListener(this, LISTENER_TAG)   // orchestrated transfers only
        }

        if (HopcastSDK.isProvisioned) {
            activate()
        } else {
            provisionThen(sdkKey, userId) { activate() }
        }
    }

    /**
     * One-time enrollment. Until it succeeds the SDK is INERT (calls silently no-op).
     * Idempotent: while an identity is stored it succeeds at once and ignores its arguments.
     */
    private fun provisionThen(sdkKey: String, userId: String, onSuccess: () -> Unit) {
        HopcastSDK.provision(sdkKey, userId) { result ->   // callback on the main thread
            result
                .onSuccess { onSuccess() }
                .onFailure { e ->
                    // Keep the app usable; call start(...) again later.
                    val why = when (e) {
                        // Same (revoked) key: refused locally. Hide the feature, do not retry.
                        is HopcastIdentityException.SdkDisabled -> "SDK key revoked"
                        is HopcastIdentityException.Server -> "HTTP ${e.statusCode} (check the SDK key)"
                        is HopcastIdentityException -> "unexpected backend response"
                        is IOException -> "no connectivity"
                        else -> e.message ?: e.toString()
                    }
                    onError?.invoke("Hopcast enrollment failed: $why")
                }
        }
    }

    /** Switch the enrolled user (logout → login as someone else). Call after [start]. */
    fun switchUser(sdkKey: String, newUserId: String) {
        HopcastSDK.clearIdentity()
        provisionThen(sdkKey, newUserId) { activate() }
    }

    private fun activate() {
        // Nothing auto-starts, even in single modes.
        when (mode) {
            Mode.OFFLINE_ONLY -> HopcastSDK.enableOfflineMode()
            Mode.ONLINE_ONLY -> HopcastSDK.enableOnlineMode()
            Mode.HYBRID -> { HopcastSDK.enableOfflineMode(); HopcastSDK.enableOnlineMode() }
        }
    }

    // ---------------------------------------------------------- hybrid toggles

    fun setOfflineEnabled(on: Boolean) = if (on) HopcastSDK.enableOfflineMode() else HopcastSDK.disableOfflineMode()
    fun setOnlineEnabled(on: Boolean) = if (on) HopcastSDK.enableOnlineMode() else HopcastSDK.disableOnlineMode()

    /** Wi-Fi off ⇒ ~100× slower Bluetooth fallback. Nudge the user before large sends. */
    fun isWifiEnabled(): Boolean = HopcastSDK.isWifiEnabled()

    // ---------------------------------------------- offline flow: connect, send

    /**
     * Sends [files] to [peer], taken from the latest discovery snapshot. No invite first: since
     * 0.7.2 the SDK links a discovered peer itself and the transfer starts once linked (≤ 25 s,
     * else TransferFailed(CONNECTION_TIMEOUT), see onTransferEvent). Several files at once? Pass
     * them in one call: one transfer. Returns the transfer id, or null when refused.
     */
    fun send(files: List<File>, peer: Neighbor): String? =
        when (val r = HopcastSDK.trySendFiles(listOf(peer.endpointId), files)) {
            is SendFilesResult.Started -> r.transferId             // outcome via onTransferEvent
            is SendFilesResult.Refused -> {
                val why = when (r.reason) {
                    // ADAPT: the app decides (recompress under peerInfo(id)?.maxFileBytes, thumbnail…)
                    SendRefusalReason.TOO_LARGE_FOR_BLUETOOTH -> "too large for Bluetooth"
                    // Neither connected nor discovered any more: refresh the neighbour list.
                    SendRefusalReason.NO_CONNECTED_RECIPIENT -> "${peer.displayName} is no longer nearby"
                    SendRefusalReason.SOURCE_UNREADABLE -> "file unreadable"
                    SendRefusalReason.NOT_READY -> "sharing is not ready"
                    else -> r.reason.name
                }
                main.post { onError?.invoke("Not sent: $why") }
                null
            }
            else -> null
        }

    /**
     * Optional: open the link ahead of time so the next send starts at once. Not needed
     * before sending since 0.7.2.
     */
    fun preconnect(peer: Neighbor) = HopcastSDK.inviteNeighbors(listOf(peer.endpointId))

    /**
     * The sharing session with [peer] is over: free the link (a device holds one D2D link
     * at a time). disconnect() cuts running transfers, so check first.
     * @return false if a transfer is still running — retry after it finishes.
     */
    fun endSession(peer: Neighbor): Boolean {
        if (HopcastSDK.isTransferInProgress(peer.endpointId)) return false
        HopcastSDK.disconnect(peer.endpointId)
        return true
    }

    /** Whether anything (yours or orchestrated) is running or queued with [peer]. */
    fun isBusy(peer: Neighbor): Boolean = HopcastSDK.isTransferInProgress(peer.endpointId)

    /** ADAPT: incoming connection policy (offline-only mode; auto-accepted otherwise). */
    fun shouldAcceptConnection(neighbor: Neighbor): Boolean = true

    /** ADAPT: incoming transfer policy (allow/block list, user prompt…). */
    fun shouldAcceptTransfer(invitation: TransferInvitation): Boolean = true

    // ------------------------------------------- online flow: inventory, needs

    /** After the app downloaded [contentId] itself; the file must be at `cacheDirectory/<contentId>`. */
    fun didDownload(contentId: String, via: InfraType) {
        inventory += contentId
        if (cloudReady) HopcastSDK.reportDownloadedFile(via, listOf(contentId))
        // else: declared in onCloudReady
    }

    fun didDelete(contentId: String) {
        inventory -= contentId
        HopcastSDK.reportRemovedFile(listOf(contentId))
    }

    /**
     * Asks nearby devices for [contentId]. Returns the need id (or null if not possible).
     * Don't call it while your own send to the peer that would serve it is running
     * (wait for TRANSFER_FINISHED / BulkSendFinished, or check [isBusy]).
     */
    fun request(contentId: String, ttlSeconds: Int = 300): String? =
        HopcastSDK.declareNeed(contentId, ttlSeconds)

    fun cancelRequest(needId: String) = HopcastSDK.cancelNeed(needId)

    // ---------------------------------------------------------------- teardown

    fun stop() {
        HopcastSDK.removeConnectionListener(LISTENER_TAG)
        HopcastSDK.removeTransferListener(LISTENER_TAG)
        HopcastSDK.removeOnlineEventListener(LISTENER_TAG)
        HopcastSDK.removeTransferHandoffListener(LISTENER_TAG)
        HopcastSDK.setDeviceDiscoveryListener(null)
        HopcastSDK.setSdkDisabledListener(null)
        HopcastSDK.release()
        connected.clear()
    }

    // ----------------------------------------------------------- listeners

    override fun onNeighborsChanged(neighbors: List<Neighbor>) {
        this.neighbors = neighbors
        main.post { onNeighbors?.invoke(neighbors) }
    }

    override fun onIncomingConnectionRequest(neighbor: Neighbor) {
        if (shouldAcceptConnection(neighbor)) HopcastSDK.acceptInvitation(neighbor.endpointId)
        else HopcastSDK.rejectInvitation(neighbor.endpointId)
    }

    override fun onConnectionStateChanged(state: ConnectionState, neighbor: Neighbor) {
        when (state) {
            ConnectionState.CONNECTION_ESTABLISHED -> connected += neighbor.endpointId
            ConnectionState.CONNECTION_DISCONNECTED, ConnectionState.CONNECTION_REJECTED ->
                connected -= neighbor.endpointId
            else -> Unit
        }
    }

    override fun onTransferInvitation(invitation: TransferInvitation) {
        // Offline flow only — online transfers are always auto-accepted.
        if (shouldAcceptTransfer(invitation)) HopcastSDK.acceptTransfer(invitation.transferId)
        else HopcastSDK.rejectTransfer(invitation.transferId)
    }

    override fun onTransferEvent(event: TransferEvent) {
        when (event) {
            is TransferEvent.TransferProgress -> if (event.totalBytes > 0) {
                val f = event.bytesTransferred.toFloat() / event.totalBytes
                main.post { onProgress?.invoke(event.transferId, f) }
            }
            is TransferEvent.FileCompleted -> {
                val path = event.localPath
                if (event.isReceiver && path != null) {
                    // Lands in cacheDirectory/<transferId>/<fileName> — move it out.
                    main.post { onFileReceived?.invoke(File(path), event.peer) }
                }
            }
            is TransferEvent.TransferFailed -> {
                val why = when (event.reason) {
                    // 0.7.2: no link within 25 s (or refused by the peer). Offer a retry.
                    TransferErrorReason.CONNECTION_TIMEOUT -> "could not reach ${event.peer.displayName}"
                    TransferErrorReason.TOO_LARGE_FOR_BLUETOOTH -> "too large for Bluetooth"
                    TransferErrorReason.INVITATION_REJECTED -> "rejected by ${event.peer.displayName}"
                    else -> "${event.reason}"
                }
                main.post { onError?.invoke("Transfer with ${event.peer.displayName} failed: $why") }
            }
            is TransferEvent.BulkSendFinished -> event.outcomes
                .filter { it.status == BulkPeerOutcome.Status.FAILED }
                .forEach { Log.w(TAG, "Send to ${it.peer.displayName} failed: ${it.errorReason}") }
            else -> Unit   // FileProgress, FileFailed, BulkSendStarted…
        }
    }

    override fun onCloudReady(deviceUuid: String) {
        cloudReady = true
        // Declare (again) after every (re)connect.
        if (inventory.isNotEmpty()) HopcastSDK.reportDownloadedFile(InfraType.STORED, inventory.toList())
    }

    override fun onCloudDisconnected() { cloudReady = false }   // the SDK reconnects by itself

    override fun onFilesToBeDownloaded(fileIds: List<String>) {
        // Heads-up: an orchestrated delivery is starting. Progress follows via onTransferEvent.
    }

    override fun onCloudError(reason: String) {
        main.post { onError?.invoke("Hopcast cloud: $reason") }
    }

    override fun onTransferHandoff(handoff: TransferHandoff) {
        // End of an orchestrated (online) transfer — for UI / analytics only;
        // the SDK acknowledges the instruction itself.
        Log.i(TAG, "Handoff ${handoff.instructionId}: ${handoff.status} (${handoff.bytesTotal} bytes)")
    }
}
