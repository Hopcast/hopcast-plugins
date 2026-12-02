// Reference integration of Watch Together on iOS (HopcastKit 0.7.2; the API is
// unchanged since 0.7.0). Interoperable with Android 0.7.2, whose equivalent is
// examples/android/WatchTogetherManager.kt.
// Read watch-together.md first. Copy into the host app and adapt the ADAPT spots.
//
// Prerequisites (platforms/ios.md): the SDK is provisioned, built in
// application(_:didFinishLaunchingWithOptions:) with
// `.setWatchTogetherEnabled(true)` on EVERY launch, and the D2D engine runs
// (`HopcastSDK.startSharing()`). Everything here runs on the main thread, and
// so do the SDK callbacks.
import Foundation
import AVFoundation
import Combine
import UIKit
import HopcastKit

// MARK: - Player adapter (AVPlayer)

/// Lets a Watch Together session drive an AVPlayer.
final class AVPlayerClock: PlayerClock {
    let player: AVPlayer
    /// AVPlayer starts playing as soon as `rate` is non-zero: store the requested
    /// rate and apply it only while playing. `setRate` must not change play/pause.
    private var desiredRate: Float = 1

    init(player: AVPlayer) { self.player = player }

    var currentTime: TimeInterval {
        let seconds = player.currentTime().seconds
        return seconds.isFinite ? seconds : 0
    }

    /// "Playing" includes waiting for data: the player intends to play.
    var isPlaying: Bool { player.timeControlStatus != .paused }

    /// While buffering, the session applies no correction.
    var isBuffering: Bool { player.timeControlStatus == .waitingToPlayAtSpecifiedRate }

    func play() { player.rate = desiredRate }
    func pause() { player.pause() }

    func seek(to seconds: TimeInterval) {
        let target = CMTime(seconds: max(0, seconds), preferredTimescale: 600)
        player.seek(to: target, toleranceBefore: .zero, toleranceAfter: .zero)
    }

    func setRate(_ rate: Float) {
        desiredRate = rate
        if isPlaying { player.rate = rate }     // never start playback from a rate change
    }
}

// VLCKit template (VLCKit is NOT a Hopcast dependency: add it to your app first).
// VLC reports its time a few times per second: WatchTogetherCoarseClock smooths it.
//
// import MobileVLCKit
// final class VLCPlayerClock: NSObject, PlayerClock, VLCMediaPlayerDelegate {
//     let player: VLCMediaPlayer
//     private let clock = WatchTogetherCoarseClock()
//     private var wantsPlaying = false
//     private var desiredRate: Float = 1
//     init(player: VLCMediaPlayer) { self.player = player; super.init(); player.delegate = self }
//     var currentTime: TimeInterval { clock.currentTime }
//     var isPlaying: Bool { wantsPlaying }
//     var isBuffering: Bool { clock.isStalled || player.state == .buffering }
//     func play() { wantsPlaying = true; player.rate = desiredRate; player.play(); clock.setPlaying(true) }
//     func pause() { wantsPlaying = false; player.pause(); clock.setPlaying(false) }
//     func seek(to seconds: TimeInterval) {
//         player.time = VLCTime(int: Int32(max(0, seconds) * 1000))
//         clock.didSeek(to: seconds)                        // right after asking to seek
//     }
//     func setRate(_ rate: Float) { desiredRate = rate; player.rate = rate; clock.setRate(Double(rate)) }
//     func mediaPlayerTimeChanged(_ n: Notification) { clock.report(TimeInterval(player.time.intValue) / 1000) }
//     func mediaPlayerStateChanged(_ n: Notification) {
//         switch player.state {
//         case .playing: wantsPlaying = true; clock.setPlaying(true)
//         case .paused, .stopped, .ended, .error: wantsPlaying = false; clock.setPlaying(false)
//         default: break
//         }
//     }
// }

// MARK: - Manager

/// One object owns the Watch Together session of the app.
final class WatchTogetherManager: NSObject, ObservableObject,
                                  WatchTogetherListener, WatchTogetherInvitationListener {

    // MARK: Published state (bind your UI to it)

    @Published private(set) var invitations: [WatchTogetherInvitation] = []
    @Published private(set) var state: WatchTogetherState?
    @Published private(set) var participants: [WatchTogetherParticipant] = []
    @Published private(set) var statusMessage: String?     // e.g. "Reconnecting…"
    @Published private(set) var lastError: String?

    /// The player the UI renders. Replace `AVPlayer` with your own player type if needed.
    let player = AVPlayer()

    private(set) var session: WatchTogetherSession?
    /// Strong reference: the session drives the adapter but does not own it.
    private var clock: PlayerClock?
    private var foregroundObserver: NSObjectProtocol?

    /// Enable the "Watch together" button with this.
    var isAvailable: Bool { WatchTogether.isAvailable }

    override init() {
        super.init()
        // The session may be suspended by iOS in the background.
        foregroundObserver = NotificationCenter.default.addObserver(
            forName: UIApplication.didBecomeActiveNotification,
            object: nil, queue: .main) { [weak self] _ in
            self?.session?.resumeAfterForeground()
        }
    }

    deinit {
        if let foregroundObserver { NotificationCenter.default.removeObserver(foregroundObserver) }
    }

    // MARK: Invitations (guest side)

    /// Call when the screen that can show a banner appears.
    func startListeningForInvitations() {
        do {
            try WatchTogether.setInvitationListener(self)     // held weakly
            invitations = WatchTogether.invitations
        } catch {
            report(error)
        }
    }

    /// Call when that screen goes away.
    func stopListeningForInvitations() {
        try? WatchTogether.setInvitationListener(nil)
        invitations = []
    }

    /// Re-read the whole list: several sessions can run nearby. Show them ALL (one banner, or a list
    /// when there are several), in this order (discovery order). Never auto-join `invitations.first`.
    func onInvitation(_ invitation: WatchTogetherInvitation) {
        invitations = WatchTogether.invitations
    }

    func onInvitationWithdrawn(_ invitation: WatchTogetherInvitation) {
        invitations = WatchTogether.invitations          // session ended or host out of range
    }

    /// Row label, e.g. "Alice is watching Movie · 3 devices".
    func label(for invitation: WatchTogetherInvitation) -> String {
        let count = invitation.participantCount.map { " · \($0) device\($0 == 1 ? "" : "s")" } ?? ""
        return "\(invitation.hostName) is watching \(invitation.title)\(count)"
    }

    // MARK: Host

    /// Host a local file. `itemId` travels in the invitation `metadata` (opaque, small, NO secrets).
    func host(file: URL, title: String, duration: TimeInterval?, itemId: String) {
        let media = WatchTogetherMedia(title: title,
                                       duration: duration,
                                       contentType: nil,                 // derived from the extension
                                       metadata: Data(itemId.utf8))
        start { try WatchTogether.host(source: .file(file), media: media, listener: self) }
    }

    /// Host a stream from your media server. The origin must honour byte ranges.
    /// Headers stay on this device. `serverId` (the sourceGroupId) is yours to define.
    func host(streamURL: URL, token: String, serverId: String,
              title: String, duration: TimeInterval?, itemId: String) {
        let origin = WatchTogetherHTTPSource(
            url: streamURL,
            headers: ["Authorization": "Bearer \(token)"],               // ADAPT
            sourceGroupId: serverId)
        let media = WatchTogetherMedia(title: title, duration: duration,
                                       metadata: Data(itemId.utf8))
        start { try WatchTogether.host(source: .http(origin), media: media, listener: self) }
    }

    // MARK: Join

    func join(_ invitation: WatchTogetherInvitation) {
        var options = WatchTogetherOptions()
        // Server streams: give THIS device its own URL and credentials for the same media.
        // Return nil to rely on nearby devices only.
        options.serverSource = { [weak self] info in
            guard info.isServerStream, let self else { return nil }
            return self.myServerSource(for: info)
        }
        start { try WatchTogether.join(invitation, options: options, listener: self) }
    }

    /// ADAPT: build this device's own access to the origin, or return nil.
    private func myServerSource(for info: WatchTogetherSessionInfo) -> WatchTogetherHTTPSource? {
        guard info.sourceGroupId == "media-server-7",                    // ADAPT: your server id
              let itemId = info.metadata.flatMap({ String(data: $0, encoding: .utf8) }),
              let url = URL(string: "https://media.example.com/items/\(itemId)/stream")  // ADAPT
        else { return nil }
        return WatchTogetherHTTPSource(url: url,
                                       headers: ["Authorization": "Bearer \(currentUserToken())"],
                                       sourceGroupId: info.sourceGroupId)
    }

    /// ADAPT: this user's own credential for your server.
    private func currentUserToken() -> String { "user-token" }

    private func start(_ make: () throws -> WatchTogetherSession) {
        lastError = nil
        do {
            session = try make()
        } catch WatchTogetherError.sdkDisabled {
            lastError = "Sharing is disabled."                // key revoked: hide the feature
        } catch WatchTogetherError.notProvisioned {
            lastError = "Not provisioned yet."                // call HopcastSDK.provision(...) first
        } catch WatchTogetherError.invitationExpired {
            lastError = "This session is over."
            invitations = WatchTogether.invitations
        } catch {
            report(error)                                     // notEnabled, alreadyInSession, fileNotFound…
        }
    }

    // MARK: Playback controls: route them through the session so everyone follows

    func play() { session?.play() }
    func pause() { session?.pause() }
    func seek(to seconds: TimeInterval) { session?.seek(to: seconds) }
    func setRate(_ rate: Float) { session?.setRate(rate) }

    /// The original host that came back takes the lead again.
    func resumeControl() { session?.claimMaster() }

    // Offer BOTH actions on the player screen, on every device (host and guests):

    /// "Leave the session": only this device stops; the others keep watching. If this device was
    /// leading, the lead passes to another participant at once (they get masterChanged, no hostLost).
    func leave() { session?.leave() }

    /// "Stop playback for everyone": any participant can. The others end with
    /// `.ended(.endedBy(participantId:name:))`; this device with `.ended(.left)`.
    func endForEveryone() { session?.end() }

    // MARK: WatchTogetherListener

    func onPlaybackURLReady(_ session: WatchTogetherSession, url: URL) {
        // Open the local URL FIRST, then attach the adapter.
        player.replaceCurrentItem(with: AVPlayerItem(url: url))
        let adapter = AVPlayerClock(player: player)
        clock = adapter
        session.attach(player: adapter)
    }

    func onStateChanged(_ session: WatchTogetherSession, state: WatchTogetherState) {
        self.state = state
        switch state {
        case .preparing, .active:
            statusMessage = nil
        case .hostLost:
            statusMessage = "Reconnecting…"          // playback continues; nothing else to do
        case .needsServerOrSamePlatformPeer:
            statusMessage = "Move closer to a device that has the video."
        case .ended(let reason):
            session.detach()
            clock = nil
            player.replaceCurrentItem(with: nil)
            self.session = nil
            participants = []
            statusMessage = nil
            switch reason {
            case .endedBy(_, let name):
                statusMessage = "\(name) stopped playback."   // someone chose "Stop for everyone"
            case .failed(let error):
                lastError = "Session failed: \(error)"
            case .left, .sdkDisabled:
                break                                         // .sdkDisabled: hide the Watch Together UI
            @unknown default:
                break
            }
        @unknown default:
            break
        }
    }

    func onParticipantsChanged(_ session: WatchTogetherSession,
                               participants: [WatchTogetherParticipant]) {
        self.participants = participants
    }

    func onEvent(_ session: WatchTogetherSession, event: WatchTogetherEvent) {
        switch event {
        case .hostLost:
            statusMessage = "Reconnecting…"          // leader vanished; NOT sent when it left with leave()
        case .hostRecovered:
            statusMessage = nil
        case .masterChanged(_, let isLocal):
            statusMessage = isLocal ? "You now lead playback." : "Another device now leads playback."
        case .serverSourceFailed(let error):
            lastError = "Server access failed: \(error)"   // the device is still fed by nearby devices
        case .participantJoined, .participantLeft, .stalled, .resynced,
             .serverSourceEnabled, .complete:
            break
        @unknown default:
            break
        }
    }

    // MARK: Counters (energy / data accounting) and dashboard

    /// Bytes moved by THIS device since the session started.
    var counters: WatchTogetherByteCounters? { session?.counters }

    /// Whole-session view: poll it from a timer while your dashboard is on screen.
    var stats: WatchTogetherStats? { session?.stats }

    private func report(_ error: Error) {
        lastError = "\(error)"
    }
}

// MARK: - Kill switch (SDK 0.6.1+)

/// Register BEFORE `build()`. When the SDK key is revoked, Hopcast becomes a no-op:
/// hide the sharing UI. A running Watch Together session ends with `.ended(.sdkDisabled)`.
final class HopcastStatus: SdkDisabledListener {
    var onDisabled: (() -> Void)?

    func onSdkDisabled(reason: SdkDisabledReason) {
        onDisabled?()
    }
}
