use crate::db::database::Database;
use crate::db::preferences::PreferencesStore;
use crate::domain::browser_guard::{BrowserMediaGuard, MediaSourceCategory};
use crate::domain::session_engine::{
    CompletedListenSession, MediaMetadataSnapshot, NowTrackingState, PlaySessionStateMachine,
    PlaybackEvent, PlaybackStateSnapshot, PlaybackStatus, TrackerClock,
};
use crate::tracking::SessionSnapshot;
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::sync::Arc;

const MAX_SUGGESTED_APPS: usize = 4;

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SuggestedDesktopApp {
    pub aumid: String,
    pub friendly_name: String,
    pub category: MediaSourceCategory,
    pub sample_title: String,
    pub sample_artist: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct DetectedDesktopSession {
    pub aumid: String,
    pub friendly_name: String,
    pub category: MediaSourceCategory,
    pub is_playing: bool,
    pub is_allowed: bool,
    pub title: String,
    pub artist: String,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TrackingSnapshot {
    pub now_tracking: Option<NowTrackingState>,
    pub is_paused_by_user: bool,
    pub bridge_status: String,
    pub active_session_id: Option<String>,
    pub suggested_apps: Vec<SuggestedDesktopApp>,
    pub detected_sessions: Vec<DetectedDesktopSession>,
}

pub struct TrackingController {
    clock: Arc<dyn TrackerClock>,
    state_machine: PlaySessionStateMachine,
    db: Arc<Database>,
    prefs: Arc<PreferencesStore>,
    is_paused: bool,
    bridge_status: String,
    suggested_apps: Vec<SuggestedDesktopApp>,
    dismissed_aumids: Vec<String>,
    latest_raw_session_by_aumid: HashMap<String, SessionSnapshot>,
    active_session_id: Option<String>,
}

impl TrackingController {
    pub fn new(
        clock: Arc<dyn TrackerClock>,
        db: Arc<Database>,
        prefs: Arc<PreferencesStore>,
    ) -> Self {
        Self {
            state_machine: PlaySessionStateMachine::new(clock.clone()),
            clock,
            db,
            prefs,
            is_paused: false,
            bridge_status: "Starting".to_string(),
            suggested_apps: Vec::new(),
            dismissed_aumids: Vec::new(),
            latest_raw_session_by_aumid: HashMap::new(),
            active_session_id: None,
        }
    }

    pub fn set_bridge_status(&mut self, status: String) {
        self.bridge_status = status;
    }

    pub fn snapshot(&self) -> TrackingSnapshot {
        TrackingSnapshot {
            now_tracking: self.state_machine.now_tracking(),
            is_paused_by_user: self.is_paused,
            bridge_status: self.bridge_status.clone(),
            active_session_id: self.active_session_id.clone(),
            suggested_apps: self.suggested_apps.clone(),
            detected_sessions: self.build_detected_sessions(),
        }
    }

    pub fn on_session_updated(&mut self, event: SessionSnapshot) -> Vec<CompletedListenSession> {
        let aumid_key = event.aumid.trim().to_lowercase();
        self.latest_raw_session_by_aumid
            .insert(aumid_key, event.clone());

        if self.is_paused {
            return Vec::new();
        }

        let p = self.prefs.get();
        let allowed_vec: Vec<&str> = p.allowed_apps.iter().map(String::as_str).collect();
        let decision = BrowserMediaGuard::evaluate(
            &event.aumid,
            &event.title,
            &event.artist,
            &event.album,
            p.browser_tracking_enabled,
            &allowed_vec,
        );

        if !decision.allowed {
            if decision.suggest_allowlist {
                self.record_suggestion(&event, decision.category, decision.friendly_name);
            }
            return Vec::new();
        }

        self.active_session_id = Some(event.session_id.clone());

        // Soft-pause: translate STOPPED / NONE -> PAUSED when matching active now_tracking
        let matches_active_source = self
            .state_machine
            .now_tracking()
            .map(|nt| nt.source_package.eq_ignore_ascii_case(&event.aumid))
            .unwrap_or(false);
        let mut status = event.playback_status;
        if matches_active_source
            && matches!(status, PlaybackStatus::Stopped | PlaybackStatus::None)
        {
            status = PlaybackStatus::Paused;
        }

        // Ignore transient blank metadata when a paused/stopped browser session temporarily
        // drops its title while matching the active now_tracking source.
        let metadata = if matches_active_source
            && status == PlaybackStatus::Paused
            && event.title.trim().is_empty()
        {
            None
        } else {
            Some(MediaMetadataSnapshot {
                title: event.title.clone(),
                artist: event.artist.clone(),
                album: event.album.clone(),
                duration_ms: event.duration_ms,
                artwork_uri: event.artwork_path.clone(),
                is_advertisement: false,
                album_artist: event.album_artist.clone(),
                track_number: event.track_number,
                album_track_count: event.album_track_count,
                disc_number: None,
            })
        };
        let state = PlaybackStateSnapshot {
            status,
            position_ms: event.position_ms,
            playback_speed: event.playback_speed,
            last_position_update_time_ms: self
                .normalize_position_update_elapsed_ms(event.last_position_update_ms),
        };

        let completed = self
            .state_machine
            .on_playback_event(PlaybackEvent::SessionSnapshot {
                source_package: event.aumid,
                metadata,
                state: Some(state),
            });
        self.persist_completed(&completed);
        completed
    }

    pub fn on_session_removed(&mut self, aumid: &str) -> Vec<CompletedListenSession> {
        let key = aumid.trim().to_lowercase();
        let last_raw = self.latest_raw_session_by_aumid.remove(&key);

        if !self.is_paused {
            if let Some(nt) = self.state_machine.now_tracking() {
                if nt.source_package.eq_ignore_ascii_case(aumid) {
                    // Soft-pause on SessionRemoved so brief browser/Electron drops don't split a listen
                    let state = PlaybackStateSnapshot {
                        status: PlaybackStatus::Paused,
                        position_ms: last_raw.as_ref().map(|r| r.position_ms).unwrap_or(0),
                        playback_speed: 0.0,
                        last_position_update_time_ms: last_raw
                            .as_ref()
                            .map(|r| self.normalize_position_update_elapsed_ms(r.last_position_update_ms))
                            .unwrap_or(0),
                    };
                    let completed =
                        self.state_machine
                            .on_playback_event(PlaybackEvent::SessionSnapshot {
                                source_package: aumid.to_string(),
                                metadata: None,
                                state: Some(state),
                            });
                    self.persist_completed(&completed);
                    return completed;
                }
            }
        }

        let completed = self.state_machine.on_session_ended(aumid);
        self.persist_completed(&completed);
        completed
    }

    pub fn on_tick(&mut self) -> Vec<CompletedListenSession> {
        if self.is_paused {
            return Vec::new();
        }
        let completed = self.state_machine.on_playback_event(PlaybackEvent::Tick);
        self.persist_completed(&completed);
        completed
    }

    pub fn set_paused(&mut self, paused: bool) -> Vec<CompletedListenSession> {
        self.is_paused = paused;
        if paused {
            let completed = self.state_machine.flush();
            self.persist_completed(&completed);
            completed
        } else {
            Vec::new()
        }
    }

    pub fn approve_suggested_app(&mut self, aumid: &str) -> Vec<CompletedListenSession> {
        let trimmed = aumid.trim().to_string();
        if trimmed.is_empty() {
            return Vec::new();
        }
        let (category, _) = BrowserMediaGuard::classify_source(&trimmed);
        let _ = self.prefs.update(|p| {
            p.allowed_apps.insert(trimmed.clone());
            if category == MediaSourceCategory::Browser {
                p.browser_tracking_enabled = true;
            }
        });
        self.suggested_apps
            .retain(|s| !s.aumid.eq_ignore_ascii_case(&trimmed));
        if let Some(raw) = self
            .latest_raw_session_by_aumid
            .get(&trimmed.to_lowercase())
            .cloned()
        {
            return self.on_session_updated(raw);
        }
        Vec::new()
    }

    pub fn dismiss_suggested_app(&mut self, aumid: &str) {
        let trimmed = aumid.trim().to_string();
        if !self
            .dismissed_aumids
            .iter()
            .any(|d| d.eq_ignore_ascii_case(&trimmed))
        {
            self.dismissed_aumids.push(trimmed.clone());
        }
        self.suggested_apps
            .retain(|s| !s.aumid.eq_ignore_ascii_case(&trimmed));
    }

    pub fn remove_allowed_app(&mut self, aumid: &str) -> Vec<CompletedListenSession> {
        let trimmed = aumid.trim();
        let _ = self.prefs.update(|p| {
            p.allowed_apps.retain(|a| !a.eq_ignore_ascii_case(trimmed));
        });
        let completed = self.state_machine.on_session_ended(trimmed);
        self.persist_completed(&completed);
        completed
    }

    fn record_suggestion(
        &mut self,
        event: &SessionSnapshot,
        category: MediaSourceCategory,
        friendly_name: String,
    ) {
        if self
            .dismissed_aumids
            .iter()
            .any(|d| d.eq_ignore_ascii_case(&event.aumid))
        {
            return;
        }
        if self
            .suggested_apps
            .iter()
            .any(|s| s.aumid.eq_ignore_ascii_case(&event.aumid))
        {
            return;
        }
        if self.suggested_apps.len() >= MAX_SUGGESTED_APPS {
            return;
        }
        self.suggested_apps.push(SuggestedDesktopApp {
            aumid: event.aumid.clone(),
            friendly_name,
            category,
            sample_title: event.title.clone(),
            sample_artist: event.artist.clone(),
        });
    }

    fn build_detected_sessions(&self) -> Vec<DetectedDesktopSession> {
        let p = self.prefs.get();
        let allowed_vec: Vec<&str> = p.allowed_apps.iter().map(String::as_str).collect();
        let mut list: Vec<DetectedDesktopSession> = self
            .latest_raw_session_by_aumid
            .values()
            .map(|raw| {
                let decision = BrowserMediaGuard::evaluate(
                    &raw.aumid,
                    &raw.title,
                    &raw.artist,
                    &raw.album,
                    p.browser_tracking_enabled,
                    &allowed_vec,
                );
                DetectedDesktopSession {
                    aumid: raw.aumid.clone(),
                    friendly_name: decision.friendly_name,
                    category: decision.category,
                    is_playing: raw.playback_status == PlaybackStatus::Playing,
                    is_allowed: decision.allowed,
                    title: raw.title.clone(),
                    artist: raw.artist.clone(),
                }
            })
            .collect();

        list.sort_by(|a, b| {
            b.is_playing
                .cmp(&a.is_playing)
                .then_with(|| {
                    a.friendly_name
                        .to_lowercase()
                        .cmp(&b.friendly_name.to_lowercase())
                })
                .then_with(|| a.aumid.to_lowercase().cmp(&b.aumid.to_lowercase()))
        });
        list
    }

    fn normalize_position_update_elapsed_ms(&self, last_position_update_ms: i64) -> i64 {
        if last_position_update_ms <= 0 {
            return 0;
        }
        let now_epoch = self.clock.current_time_millis();
        let now_elapsed = self.clock.elapsed_realtime_ms();
        let age_ms = (now_epoch - last_position_update_ms).max(0);
        now_elapsed - age_ms
    }

    fn persist_completed(&self, completed: &[CompletedListenSession]) {
        let device_id = self.prefs.get().device_id;
        for session in completed {
            let _ = self.db.record_completed_session(session, &device_id);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::tracking::derive_session_id;
    use std::sync::atomic::{AtomicI64, Ordering};
    use tempfile::TempDir;

    struct FakeClock {
        elapsed: AtomicI64,
        epoch: AtomicI64,
    }

    impl FakeClock {
        fn new(elapsed: i64, epoch: i64) -> Self {
            Self {
                elapsed: AtomicI64::new(elapsed),
                epoch: AtomicI64::new(epoch),
            }
        }
        fn advance(&self, delta_ms: i64) {
            self.elapsed.fetch_add(delta_ms, Ordering::SeqCst);
            self.epoch.fetch_add(delta_ms, Ordering::SeqCst);
        }
    }

    impl TrackerClock for FakeClock {
        fn elapsed_realtime_ms(&self) -> i64 {
            self.elapsed.load(Ordering::SeqCst)
        }
        fn current_time_millis(&self) -> i64 {
            self.epoch.load(Ordering::SeqCst)
        }
    }

    fn snap_at(
        aumid: &str,
        title: &str,
        artist: &str,
        status: PlaybackStatus,
        position_ms: i64,
        duration_ms: i64,
        last_position_update_ms: i64,
    ) -> SessionSnapshot {
        SessionSnapshot {
            session_id: derive_session_id(aumid),
            aumid: aumid.into(),
            title: title.into(),
            artist: artist.into(),
            album: "".into(),
            album_artist: None,
            track_number: None,
            album_track_count: None,
            playback_status: status,
            position_ms,
            duration_ms,
            playback_speed: 1.0,
            thumbnail_hash: None,
            artwork_path: None,
            last_position_update_ms,
        }
    }

    fn snap(aumid: &str, title: &str, artist: &str, status: PlaybackStatus) -> SessionSnapshot {
        snap_at(aumid, title, artist, status, 0, 180_000, 1_700_000_000_000)
    }

    #[test]
    fn soft_pause_on_stopped_and_session_removed() {
        let dir = TempDir::new().unwrap();
        let db = Arc::new(
            Database::open(dir.path().join("collecto.db"), dir.path().join("artwork")).unwrap(),
        );
        let prefs = Arc::new(PreferencesStore::load_or_create(dir.path().join("prefs.json")).unwrap());
        let clock = Arc::new(FakeClock::new(10_000, 1_700_000_000_000));
        let mut ctrl = TrackingController::new(clock.clone(), db.clone(), prefs);

        ctrl.on_session_updated(snap("Spotify.exe", "Song 1", "Artist 1", PlaybackStatus::Playing));
        clock.advance(5_000);

        // STOPPED should soft-pause, NOT finalize immediately
        let done1 = ctrl.on_session_updated(snap_at(
            "Spotify.exe",
            "Song 1",
            "Artist 1",
            PlaybackStatus::Stopped,
            5_000,
            180_000,
            clock.current_time_millis(),
        ));
        assert!(done1.is_empty());
        assert!(ctrl.snapshot().now_tracking.is_some());
        assert!(!ctrl.snapshot().now_tracking.unwrap().is_playing);

        // SessionRemoved should also soft-pause, NOT finalize immediately
        let done2 = ctrl.on_session_removed("Spotify.exe");
        assert!(done2.is_empty());
        assert!(ctrl.snapshot().now_tracking.is_some());
    }

    #[test]
    fn browser_suggestion_and_approval_flow() {
        let dir = TempDir::new().unwrap();
        let db = Arc::new(
            Database::open(dir.path().join("collecto.db"), dir.path().join("artwork")).unwrap(),
        );
        let prefs = Arc::new(PreferencesStore::load_or_create(dir.path().join("prefs.json")).unwrap());
        let clock = Arc::new(FakeClock::new(10_000, 1_700_000_000_000));
        let mut ctrl = TrackingController::new(clock, db, prefs);

        ctrl.on_session_updated(snap("chrome.exe", "Bohemian Rhapsody", "Queen", PlaybackStatus::Playing));
        assert!(ctrl.snapshot().now_tracking.is_none());
        assert_eq!(ctrl.snapshot().suggested_apps.len(), 1);

        ctrl.approve_suggested_app("chrome.exe");
        assert!(ctrl.snapshot().suggested_apps.is_empty());
        assert!(ctrl.snapshot().now_tracking.is_some());
    }

    #[test]
    fn stall_guard_with_epoch_timestamps_and_zero_based_elapsed_clock() {
        let dir = TempDir::new().unwrap();
        let db = Arc::new(
            Database::open(dir.path().join("collecto.db"), dir.path().join("artwork")).unwrap(),
        );
        let prefs = Arc::new(PreferencesStore::load_or_create(dir.path().join("prefs.json")).unwrap());
        let clock = Arc::new(FakeClock::new(0, 1_700_000_000_000));
        let mut ctrl = TrackingController::new(clock.clone(), db, prefs);

        // Poll 1 at elapsed=0, epoch=1_700_000_000_000
        ctrl.on_session_updated(snap_at(
            "Spotify.exe",
            "Stall Song",
            "Artist",
            PlaybackStatus::Playing,
            10_000,
            180_000,
            clock.current_time_millis(),
        ));
        assert!(ctrl.snapshot().now_tracking.unwrap().is_playing);

        // Poll 2 at elapsed=2_000 with unchanged position: must NOT false-trigger stall guard
        clock.advance(2_000);
        ctrl.on_session_updated(snap_at(
            "Spotify.exe",
            "Stall Song",
            "Artist",
            PlaybackStatus::Playing,
            10_000,
            180_000,
            clock.current_time_millis(),
        ));
        assert!(
            ctrl.snapshot().now_tracking.unwrap().is_playing,
            "stall guard must not false-trigger at 2_000ms"
        );

        // Poll 3 at elapsed=20_000 with still-unchanged position: MUST trigger stall guard
        clock.advance(18_000);
        ctrl.on_session_updated(snap_at(
            "Spotify.exe",
            "Stall Song",
            "Artist",
            PlaybackStatus::Playing,
            10_000,
            180_000,
            clock.current_time_millis(),
        ));
        assert!(
            !ctrl.snapshot().now_tracking.unwrap().is_playing,
            "stall guard must pause session at >= 20_000ms"
        );
    }

    #[test]
    fn overrun_guard_with_epoch_timestamps_and_zero_based_elapsed_clock() {
        let dir = TempDir::new().unwrap();
        let db = Arc::new(
            Database::open(dir.path().join("collecto.db"), dir.path().join("artwork")).unwrap(),
        );
        let prefs = Arc::new(PreferencesStore::load_or_create(dir.path().join("prefs.json")).unwrap());
        let clock = Arc::new(FakeClock::new(0, 1_700_000_000_000));
        let mut ctrl = TrackingController::new(clock.clone(), db, prefs);

        // Start a 60s track at pos=0, elapsed=0, epoch=1_700_000_000_000
        ctrl.on_session_updated(snap_at(
            "Spotify.exe",
            "Overrun Song",
            "Artist",
            PlaybackStatus::Playing,
            0,
            60_000,
            clock.current_time_millis(),
        ));
        assert!(ctrl.snapshot().now_tracking.unwrap().is_playing);

        // At duration + 15_000ms (75_000ms), overrun guard has not yet exceeded projected_end
        clock.advance(75_000);
        ctrl.on_tick();
        assert!(ctrl.snapshot().now_tracking.unwrap().is_playing);

        // At duration + 15_001ms, overrun guard caps the open segment and pauses
        clock.advance(1);
        ctrl.on_tick();
        let nt = ctrl.snapshot().now_tracking.unwrap();
        assert!(!nt.is_playing);
        assert_eq!(nt.accumulated_ms, 75_000);
    }

    #[test]
    fn stale_attach_grace_check_with_epoch_to_monotonic_conversion() {
        let dir = TempDir::new().unwrap();
        let db = Arc::new(
            Database::open(dir.path().join("collecto.db"), dir.path().join("artwork")).unwrap(),
        );
        let prefs = Arc::new(PreferencesStore::load_or_create(dir.path().join("prefs.json")).unwrap());
        let clock = Arc::new(FakeClock::new(0, 1_700_000_000_000));
        let mut ctrl = TrackingController::new(clock.clone(), db, prefs);

        // Stale snapshot: 60s track at pos=30s, but last_position_update_ms was 100s ago
        // projected_pos = 30_000 + 100_000 = 130_000 > 60_000 + 60_000 (STALE_ATTACH_GRACE_MS)
        ctrl.on_session_updated(snap_at(
            "Spotify.exe",
            "Stale Song",
            "Artist",
            PlaybackStatus::Playing,
            30_000,
            60_000,
            clock.current_time_millis() - 100_000,
        ));
        // Note: on_session_updated sends SessionSnapshot which calls handle_metadata (is_valid_attach_playing=false)
        // followed by handle_state_changed. Verify directly via normalize_position_update_elapsed_ms:
        assert_eq!(
            ctrl.normalize_position_update_elapsed_ms(clock.current_time_millis() - 100_000),
            -100_000
        );
    }

    #[test]
    fn browser_stopped_none_and_blank_title_pause_then_resume_continues_same_session() {
        let dir = TempDir::new().unwrap();
        let db = Arc::new(
            Database::open(dir.path().join("collecto.db"), dir.path().join("artwork")).unwrap(),
        );
        let prefs = Arc::new(PreferencesStore::load_or_create(dir.path().join("prefs.json")).unwrap());
        let clock = Arc::new(FakeClock::new(10_000, 1_700_000_000_000));
        let mut ctrl = TrackingController::new(clock.clone(), db, prefs);

        // Allow chrome.exe browser tracking
        ctrl.on_session_updated(snap_at(
            "chrome.exe",
            "Bohemian Rhapsody",
            "Queen",
            PlaybackStatus::Playing,
            0,
            240_000,
            clock.current_time_millis(),
        ));
        ctrl.approve_suggested_app("chrome.exe");
        assert!(ctrl.snapshot().now_tracking.as_ref().unwrap().is_playing);

        // Play for 20s
        clock.advance(20_000);

        // 1. Browser emits Stopped -> soft-paused, NOT finalized
        let done_stopped = ctrl.on_session_updated(snap_at(
            "chrome.exe",
            "Bohemian Rhapsody",
            "Queen",
            PlaybackStatus::Stopped,
            20_000,
            240_000,
            clock.current_time_millis(),
        ));
        assert!(done_stopped.is_empty());
        let nt = ctrl.snapshot().now_tracking.unwrap();
        assert!(!nt.is_playing);
        assert_eq!(nt.accumulated_ms, 20_000);

        // 2. Browser emits None (WinRT Closed/Opened) -> still soft-paused, NOT finalized
        clock.advance(2_000);
        let done_none = ctrl.on_session_updated(snap_at(
            "chrome.exe",
            "Bohemian Rhapsody",
            "Queen",
            PlaybackStatus::None,
            20_000,
            240_000,
            clock.current_time_millis(),
        ));
        assert!(done_none.is_empty());
        assert!(!ctrl.snapshot().now_tracking.unwrap().is_playing);

        // 3. Browser emits Paused with transient blank title -> must NOT finalize as placeholder
        clock.advance(2_000);
        let done_blank = ctrl.on_session_updated(snap_at(
            "chrome.exe",
            "",
            "",
            PlaybackStatus::Paused,
            20_000,
            240_000,
            clock.current_time_millis(),
        ));
        assert!(done_blank.is_empty());
        let nt_blank = ctrl.snapshot().now_tracking.unwrap();
        assert!(!nt_blank.is_playing);
        assert_eq!(nt_blank.raw_title, "Bohemian Rhapsody");

        // 4. Resume playing for another 15s -> continues the SAME session (20s + 15s = 35s)
        clock.advance(2_000);
        let done_resume = ctrl.on_session_updated(snap_at(
            "chrome.exe",
            "Bohemian Rhapsody",
            "Queen",
            PlaybackStatus::Playing,
            20_000,
            240_000,
            clock.current_time_millis(),
        ));
        assert!(done_resume.is_empty());
        assert!(ctrl.snapshot().now_tracking.unwrap().is_playing);

        clock.advance(15_000);
        let done_flush = ctrl.set_paused(true);
        assert_eq!(done_flush.len(), 1);
        assert_eq!(done_flush[0].raw_title, "Bohemian Rhapsody");
        assert_eq!(done_flush[0].actual_listened_ms, 35_000);
    }
}
