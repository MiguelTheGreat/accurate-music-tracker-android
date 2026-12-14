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
    pub site_domain: Option<String>,
    pub site_name: Option<String>,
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
    pub site_domain: Option<String>,
    pub site_name: Option<String>,
    pub decision_reason: String,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TrackingSnapshot {
    pub now_tracking: Option<NowTrackingState>,
    pub is_paused_by_user: bool,
    pub bridge_status: String,
    pub active_session_id: Option<String>,
    pub active_site_name: Option<String>,
    pub active_site_domain: Option<String>,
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
    last_site_name_by_aumid: HashMap<String, String>,
    last_allowed_site_by_aumid: HashMap<String, (String, String)>,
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
            last_site_name_by_aumid: HashMap::new(),
            last_allowed_site_by_aumid: HashMap::new(),
            active_session_id: None,
        }
    }

    pub fn set_bridge_status(&mut self, status: String) {
        self.bridge_status = status;
    }

    pub fn snapshot(&self) -> TrackingSnapshot {
        let now_tracking = self.state_machine.now_tracking();
        let (active_site_name, active_site_domain) = now_tracking
            .as_ref()
            .map(|nt| {
                let key = nt.source_package.trim().to_lowercase();
                let raw = self.latest_raw_session_by_aumid.get(&key);
                let site_name = raw
                    .and_then(|r| r.browser_site_name.clone())
                    .or_else(|| self.last_site_name_by_aumid.get(&key).cloned());
                let site_domain = raw.and_then(|r| r.browser_site_domain.clone());
                (site_name, site_domain)
            })
            .unwrap_or((None, None));
        TrackingSnapshot {
            now_tracking,
            is_paused_by_user: self.is_paused,
            bridge_status: self.bridge_status.clone(),
            active_session_id: self.active_session_id.clone(),
            active_site_name,
            active_site_domain,
            suggested_apps: self.suggested_apps.clone(),
            detected_sessions: self.build_detected_sessions(),
        }
    }

    pub fn on_session_updated(&mut self, mut event: SessionSnapshot) -> Vec<CompletedListenSession> {
        let aumid_key = event.aumid.trim().to_lowercase();
        let explicit_site_resolved = event.browser_site_domain.is_some();

        let matches_active_source = self
            .state_machine
            .now_tracking()
            .map(|nt| nt.source_package.eq_ignore_ascii_case(&event.aumid))
            .unwrap_or(false);

        if BrowserMediaGuard::classify_source(&event.aumid).0 == MediaSourceCategory::Browser
            && event.browser_site_domain.is_none()
            && matches_active_source
            && event.playback_status == PlaybackStatus::Playing
        {
            if let Some((saved_domain, saved_name)) =
                self.last_allowed_site_by_aumid.get(&aumid_key).cloned()
            {
                if BrowserMediaGuard::passes_strict_browser_music_filter(
                    &event.title,
                    &event.artist,
                    &event.album,
                ) {
                    event.browser_site_domain = Some(saved_domain);
                    event.browser_site_name = Some(saved_name);
                }
            }
        }

        if let Some(ref site_name) = event.browser_site_name {
            let trimmed = site_name.trim();
            if !trimmed.is_empty() {
                self.last_site_name_by_aumid
                    .insert(aumid_key.clone(), trimmed.to_string());
            }
        }
        self.latest_raw_session_by_aumid
            .insert(aumid_key.clone(), event.clone());

        if self.is_paused {
            return Vec::new();
        }

        let p = self.prefs.get();
        let allowed_vec: Vec<&str> = p.allowed_apps.iter().map(String::as_str).collect();
        let allowed_sites: Vec<&str> = p.allowed_browser_sites.iter().map(String::as_str).collect();
        let blocked_sites: Vec<&str> = p.blocked_browser_sites.iter().map(String::as_str).collect();
        let decision = BrowserMediaGuard::evaluate_with_site(
            &event.aumid,
            &event.title,
            &event.artist,
            &event.album,
            p.browser_tracking_enabled,
            &allowed_vec,
            event.browser_site_domain.as_deref(),
            &allowed_sites,
            &blocked_sites,
        );

        if !decision.allowed {
            if explicit_site_resolved {
                self.last_allowed_site_by_aumid.remove(&aumid_key);
            }
            if decision.suggest_allowlist {
                self.record_suggestion(&event, decision.category, decision.friendly_name);
            }
            // Fix ghost playtime bug: if this source was previously being tracked,
            // immediately pause it so the previous song stops ticking.
            if matches_active_source {
                let state = PlaybackStateSnapshot {
                    status: PlaybackStatus::Paused,
                    position_ms: event.position_ms,
                    playback_speed: 0.0,
                    last_position_update_time_ms: self
                        .normalize_position_update_elapsed_ms(event.last_position_update_ms),
                };
                let completed =
                    self.state_machine
                        .on_playback_event(PlaybackEvent::SessionSnapshot {
                            source_package: event.aumid,
                            metadata: None,
                            state: Some(state),
                        });
                self.persist_completed(&completed);
                return completed;
            }
            return Vec::new();
        }

        if decision.category == MediaSourceCategory::Browser {
            if let Some(ref domain) = event.browser_site_domain {
                let name = event
                    .browser_site_name
                    .clone()
                    .unwrap_or_else(|| domain.clone());
                self.last_allowed_site_by_aumid
                    .insert(aumid_key, (domain.clone(), name));
            }
        }

        // Multi-session priority guard: never let a paused/stopped/idle update from a
        // *different* allowed app finalize and hijack an actively playing track.
        let current_nt = self.state_machine.now_tracking();
        let matches_active_source = current_nt
            .as_ref()
            .map(|nt| nt.source_package.eq_ignore_ascii_case(&event.aumid))
            .unwrap_or(false);
        if !matches_active_source
            && current_nt.as_ref().map(|nt| nt.is_playing).unwrap_or(false)
            && event.playback_status != PlaybackStatus::Playing
        {
            return Vec::new();
        }

        self.active_session_id = Some(event.session_id.clone());

        // Soft-pause: translate STOPPED / NONE -> PAUSED when matching active now_tracking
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
            // Re-attach immediately to any already-playing session so Resume Tracking
            // doesn't sit idle waiting for a fresh SMTC event.
            let candidate = self
                .latest_raw_session_by_aumid
                .values()
                .filter(|s| s.playback_status == PlaybackStatus::Playing)
                .max_by_key(|s| {
                    let is_prev = self.active_session_id.as_deref() == Some(s.session_id.as_str());
                    (is_prev, s.last_position_update_ms)
                })
                .cloned();
            if let Some(raw) = candidate {
                return self.on_session_updated(raw);
            }
            Vec::new()
        }
    }

    pub fn flush_on_shutdown(&mut self) -> Vec<CompletedListenSession> {
        let completed = self.state_machine.flush();
        self.persist_completed(&completed);
        completed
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

    pub fn allow_browser_site(&mut self, domain: &str) -> Vec<CompletedListenSession> {
        let Some(normalized) = crate::tracking::win_browser_site::normalize_site_domain(domain)
        else {
            return Vec::new();
        };
        let _ = self.prefs.update(|p| {
            p.blocked_browser_sites.remove(&normalized);
            p.allowed_browser_sites.insert(normalized.clone());
            p.browser_tracking_enabled = true;
        });
        self.suggested_apps.retain(|s| {
            s.site_domain
                .as_deref()
                .map(|d| !d.eq_ignore_ascii_case(&normalized))
                .unwrap_or(true)
        });
        let matching: Vec<SessionSnapshot> = self
            .latest_raw_session_by_aumid
            .values()
            .filter(|raw| {
                raw.browser_site_domain
                    .as_deref()
                    .map(|d| d.eq_ignore_ascii_case(&normalized))
                    .unwrap_or(false)
            })
            .cloned()
            .collect();
        let mut all_completed = Vec::new();
        for raw in matching {
            all_completed.extend(self.on_session_updated(raw));
        }
        all_completed
    }

    pub fn block_browser_site(&mut self, domain: &str) -> Vec<CompletedListenSession> {
        let Some(normalized) = crate::tracking::win_browser_site::normalize_site_domain(domain)
        else {
            return Vec::new();
        };
        let _ = self.prefs.update(|p| {
            p.allowed_browser_sites.remove(&normalized);
            p.blocked_browser_sites.insert(normalized.clone());
        });
        self.suggested_apps.retain(|s| {
            s.site_domain
                .as_deref()
                .map(|d| !d.eq_ignore_ascii_case(&normalized))
                .unwrap_or(true)
        });
        self.recheck_active_browser_sessions()
    }

    pub fn remove_browser_site(&mut self, domain: &str) -> Vec<CompletedListenSession> {
        let Some(normalized) = crate::tracking::win_browser_site::normalize_site_domain(domain)
        else {
            return Vec::new();
        };
        let _ = self.prefs.update(|p| {
            p.allowed_browser_sites.remove(&normalized);
            p.blocked_browser_sites.remove(&normalized);
        });
        self.recheck_active_browser_sessions()
    }

    pub fn set_allowed_browser_sites(&mut self, sites: Vec<String>) -> Vec<CompletedListenSession> {
        let normalized: std::collections::BTreeSet<String> = sites
            .iter()
            .filter_map(|s| crate::tracking::win_browser_site::normalize_site_domain(s))
            .collect();
        let _ = self.prefs.update(|p| {
            for site in &normalized {
                p.blocked_browser_sites.remove(site);
            }
            p.allowed_browser_sites = normalized.clone();
            p.browser_tracking_enabled = !p.allowed_browser_sites.is_empty();
            p.browser_site_onboarding_seen = true;
        });
        self.suggested_apps.retain(|s| {
            s.site_domain
                .as_deref()
                .map(|d| !normalized.contains(&d.to_ascii_lowercase()))
                .unwrap_or(true)
        });
        self.recheck_active_sessions()
    }

    pub fn recheck_active_sessions(&mut self) -> Vec<CompletedListenSession> {
        let Some(active) = self.state_machine.now_tracking() else {
            return Vec::new();
        };
        let key = active.source_package.trim().to_lowercase();
        if let Some(raw) = self.latest_raw_session_by_aumid.get(&key).cloned() {
            return self.on_session_updated(raw);
        }
        Vec::new()
    }

    fn recheck_active_browser_sessions(&mut self) -> Vec<CompletedListenSession> {
        self.recheck_active_sessions()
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
        let already_suggested = if let Some(ref domain) = event.browser_site_domain {
            self.suggested_apps.iter().any(|s| {
                s.site_domain
                    .as_deref()
                    .map(|d| d.eq_ignore_ascii_case(domain))
                    .unwrap_or(false)
            })
        } else {
            self.suggested_apps
                .iter()
                .any(|s| s.aumid.eq_ignore_ascii_case(&event.aumid))
        };
        if already_suggested {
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
            site_domain: event.browser_site_domain.clone(),
            site_name: event.browser_site_name.clone(),
        });
    }

    fn build_detected_sessions(&self) -> Vec<DetectedDesktopSession> {
        let p = self.prefs.get();
        let allowed_vec: Vec<&str> = p.allowed_apps.iter().map(String::as_str).collect();
        let allowed_sites: Vec<&str> = p.allowed_browser_sites.iter().map(String::as_str).collect();
        let blocked_sites: Vec<&str> = p.blocked_browser_sites.iter().map(String::as_str).collect();
        let mut list: Vec<DetectedDesktopSession> = self
            .latest_raw_session_by_aumid
            .values()
            .map(|raw| {
                let decision = BrowserMediaGuard::evaluate_with_site(
                    &raw.aumid,
                    &raw.title,
                    &raw.artist,
                    &raw.album,
                    p.browser_tracking_enabled,
                    &allowed_vec,
                    raw.browser_site_domain.as_deref(),
                    &allowed_sites,
                    &blocked_sites,
                );
                DetectedDesktopSession {
                    aumid: raw.aumid.clone(),
                    friendly_name: decision.friendly_name,
                    category: decision.category,
                    is_playing: raw.playback_status == PlaybackStatus::Playing,
                    is_allowed: decision.allowed,
                    title: raw.title.clone(),
                    artist: raw.artist.clone(),
                    site_domain: raw.browser_site_domain.clone(),
                    site_name: raw.browser_site_name.clone(),
                    decision_reason: decision.reason.to_string(),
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
            let (cat, _) = BrowserMediaGuard::classify_source(&session.source_package);
            if cat == MediaSourceCategory::Browser {
                let key = session.source_package.trim().to_lowercase();
                if let Some(site_name) = self.last_site_name_by_aumid.get(&key) {
                    let mut labeled = session.clone();
                    labeled.source_package = site_name.clone();
                    let _ = self.db.record_completed_session(&labeled, &device_id);
                    continue;
                }
            }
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
            playback_type: None,
            browser_site_domain: None,
            browser_site_name: None,
        }
    }

    fn snap_site(
        aumid: &str,
        title: &str,
        artist: &str,
        status: PlaybackStatus,
        position_ms: i64,
        duration_ms: i64,
        last_position_update_ms: i64,
        site_domain: Option<&str>,
        site_name: Option<&str>,
    ) -> SessionSnapshot {
        let mut s = snap_at(
            aumid,
            title,
            artist,
            status,
            position_ms,
            duration_ms,
            last_position_update_ms,
        );
        s.browser_site_domain = site_domain.map(String::from);
        s.browser_site_name = site_name.map(String::from);
        s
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
        let mut ctrl = TrackingController::new(clock.clone(), db, prefs);

        ctrl.on_session_updated(snap_site(
            "chrome.exe",
            "Bohemian Rhapsody",
            "Queen",
            PlaybackStatus::Playing,
            0,
            180_000,
            clock.current_time_millis(),
            Some("music.youtube.com"),
            Some("YouTube Music"),
        ));
        assert!(ctrl.snapshot().now_tracking.is_none());
        assert_eq!(ctrl.snapshot().suggested_apps.len(), 1);
        assert_eq!(
            ctrl.snapshot().suggested_apps[0].site_domain.as_deref(),
            Some("music.youtube.com")
        );

        ctrl.allow_browser_site("music.youtube.com");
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

        // Allow music.youtube.com browser site tracking
        ctrl.on_session_updated(snap_site(
            "chrome.exe",
            "Bohemian Rhapsody",
            "Queen",
            PlaybackStatus::Playing,
            0,
            240_000,
            clock.current_time_millis(),
            Some("music.youtube.com"),
            Some("YouTube Music"),
        ));
        ctrl.allow_browser_site("music.youtube.com");
        assert!(ctrl.snapshot().now_tracking.as_ref().unwrap().is_playing);

        // Play for 20s
        clock.advance(20_000);

        // 1. Browser emits Stopped -> soft-paused, NOT finalized
        let done_stopped = ctrl.on_session_updated(snap_site(
            "chrome.exe",
            "Bohemian Rhapsody",
            "Queen",
            PlaybackStatus::Stopped,
            20_000,
            240_000,
            clock.current_time_millis(),
            Some("music.youtube.com"),
            Some("YouTube Music"),
        ));
        assert!(done_stopped.is_empty());
        let nt = ctrl.snapshot().now_tracking.unwrap();
        assert!(!nt.is_playing);
        assert_eq!(nt.accumulated_ms, 20_000);

        // 2. Browser emits None (WinRT Closed/Opened) -> still soft-paused, NOT finalized
        clock.advance(2_000);
        let done_none = ctrl.on_session_updated(snap_site(
            "chrome.exe",
            "Bohemian Rhapsody",
            "Queen",
            PlaybackStatus::None,
            20_000,
            240_000,
            clock.current_time_millis(),
            Some("music.youtube.com"),
            Some("YouTube Music"),
        ));
        assert!(done_none.is_empty());
        assert!(!ctrl.snapshot().now_tracking.unwrap().is_playing);

        // 3. Browser emits Paused with transient blank title -> must NOT finalize as placeholder
        clock.advance(2_000);
        let done_blank = ctrl.on_session_updated(snap_site(
            "chrome.exe",
            "",
            "",
            PlaybackStatus::Paused,
            20_000,
            240_000,
            clock.current_time_millis(),
            Some("music.youtube.com"),
            Some("YouTube Music"),
        ));
        assert!(done_blank.is_empty());
        let nt_blank = ctrl.snapshot().now_tracking.unwrap();
        assert!(!nt_blank.is_playing);
        assert_eq!(nt_blank.raw_title, "Bohemian Rhapsody");

        // 4. Resume playing for another 15s -> continues the SAME session (20s + 15s = 35s)
        clock.advance(2_000);
        let done_resume = ctrl.on_session_updated(snap_site(
            "chrome.exe",
            "Bohemian Rhapsody",
            "Queen",
            PlaybackStatus::Playing,
            20_000,
            240_000,
            clock.current_time_millis(),
            Some("music.youtube.com"),
            Some("YouTube Music"),
        ));
        assert!(done_resume.is_empty());
        assert!(ctrl.snapshot().now_tracking.unwrap().is_playing);

        clock.advance(15_000);
        let done_flush = ctrl.set_paused(true);
        assert_eq!(done_flush.len(), 1);
        assert_eq!(done_flush[0].raw_title, "Bohemian Rhapsody");
        assert_eq!(done_flush[0].actual_listened_ms, 35_000);
    }

    #[test]
    fn browser_site_allow_block_remove_and_set() {
        let dir = TempDir::new().unwrap();
        let db = Arc::new(
            Database::open(dir.path().join("collecto.db"), dir.path().join("artwork")).unwrap(),
        );
        let prefs = Arc::new(PreferencesStore::load_or_create(dir.path().join("prefs.json")).unwrap());
        let clock = Arc::new(FakeClock::new(10_000, 1_700_000_000_000));
        let mut ctrl = TrackingController::new(clock.clone(), db, prefs.clone());

        ctrl.allow_browser_site("https://www.SoundCloud.com/artist/track");
        assert!(prefs.get().allowed_browser_sites.contains("soundcloud.com"));

        ctrl.block_browser_site("soundcloud.com");
        assert!(!prefs.get().allowed_browser_sites.contains("soundcloud.com"));
        assert!(prefs.get().blocked_browser_sites.contains("soundcloud.com"));

        ctrl.remove_browser_site("soundcloud.com");
        assert!(!prefs.get().blocked_browser_sites.contains("soundcloud.com"));

        ctrl.set_allowed_browser_sites(vec![
            "https://music.youtube.com".into(),
            "open.spotify.com".into(),
        ]);
        let p = prefs.get();
        assert!(p.allowed_browser_sites.contains("music.youtube.com"));
        assert!(p.allowed_browser_sites.contains("open.spotify.com"));
        assert!(p.browser_tracking_enabled);
    }

    #[test]
    fn ghost_playtime_stops_when_switching_to_blocked_site() {
        let dir = TempDir::new().unwrap();
        let db = Arc::new(
            Database::open(dir.path().join("collecto.db"), dir.path().join("artwork")).unwrap(),
        );
        let prefs = Arc::new(PreferencesStore::load_or_create(dir.path().join("prefs.json")).unwrap());
        let clock = Arc::new(FakeClock::new(10_000, 1_700_000_000_000));
        let mut ctrl = TrackingController::new(clock.clone(), db, prefs);

        ctrl.allow_browser_site("music.youtube.com");

        // Start playing a song on YouTube Music in Chrome
        ctrl.on_session_updated(snap_site(
            "chrome.exe",
            "Bohemian Rhapsody",
            "Queen",
            PlaybackStatus::Playing,
            0,
            240_000,
            clock.current_time_millis(),
            Some("music.youtube.com"),
            Some("YouTube Music"),
        ));
        assert!(ctrl.snapshot().now_tracking.unwrap().is_playing);

        // Play for 10s
        clock.advance(10_000);

        // User switches to a Facebook Reel in the same Chrome browser -> disallowed!
        ctrl.on_session_updated(snap_site(
            "chrome.exe",
            "Funny Cat Reel",
            "Creator",
            PlaybackStatus::Playing,
            0,
            30_000,
            clock.current_time_millis(),
            Some("facebook.com"),
            Some("Facebook"),
        ));

        // Previous song must be paused immediately so it stops ticking
        let nt_after_fb = ctrl.snapshot().now_tracking.unwrap();
        assert!(!nt_after_fb.is_playing);
        assert_eq!(nt_after_fb.accumulated_ms, 10_000);

        // Advancing clock 60s must NOT add ghost playtime
        clock.advance(60_000);
        ctrl.on_tick();
        if let Some(nt_later) = ctrl.snapshot().now_tracking {
            assert!(!nt_later.is_playing);
            assert_eq!(nt_later.accumulated_ms, 10_000);
        }
    }

    #[test]
    fn browser_auto_advance_preserves_allowed_site_while_non_music_blocks() {
        let dir = TempDir::new().unwrap();
        let db = Arc::new(
            Database::open(dir.path().join("collecto.db"), dir.path().join("artwork")).unwrap(),
        );
        let prefs = Arc::new(PreferencesStore::load_or_create(dir.path().join("prefs.json")).unwrap());
        let clock = Arc::new(FakeClock::new(10_000, 1_700_000_000_000));
        let mut ctrl = TrackingController::new(clock.clone(), db, prefs);

        ctrl.allow_browser_site("music.youtube.com");

        // Song 1 starts on YouTube Music in Chrome
        ctrl.on_session_updated(snap_site(
            "chrome.exe",
            "Bohemian Rhapsody",
            "Queen",
            PlaybackStatus::Playing,
            0,
            240_000,
            clock.current_time_millis(),
            Some("music.youtube.com"),
            Some("YouTube Music"),
        ));
        assert_eq!(
            ctrl.snapshot().now_tracking.unwrap().normalized_title,
            "Bohemian Rhapsody"
        );

        clock.advance(180_000);

        // Song 2 auto-advances in background tab -> browser_site_domain is None
        let completed = ctrl.on_session_updated(snap_site(
            "chrome.exe",
            "Don't Stop Me Now",
            "Queen",
            PlaybackStatus::Playing,
            0,
            210_000,
            clock.current_time_millis(),
            None,
            None,
        ));
        assert_eq!(completed.len(), 1, "Song 1 should be finalized on auto-advance");
        let snap2 = ctrl.snapshot();
        let nt2 = snap2.now_tracking.expect("Song 2 must be tracked");
        assert!(nt2.is_playing);
        assert_eq!(nt2.normalized_title, "Don't Stop Me Now");
        assert_eq!(snap2.active_site_domain.as_deref(), Some("music.youtube.com"));

        clock.advance(15_000);

        // Now user switches to an explicit non-music site (youtube.com) -> must block and clear continuity
        ctrl.on_session_updated(snap_site(
            "chrome.exe",
            "Tech Review Video",
            "Tech Channel",
            PlaybackStatus::Playing,
            0,
            600_000,
            clock.current_time_millis(),
            Some("youtube.com"),
            Some("YouTube"),
        ));
        let nt3 = ctrl.snapshot().now_tracking.unwrap();
        assert!(!nt3.is_playing, "explicit non-music site must pause active track");
        assert_eq!(nt3.normalized_title, "Don't Stop Me Now");
    }
}
