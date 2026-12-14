use crate::domain::normalizer::{AdAndPlaceholderFilter, MusicMetadataNormalizer};
use serde::{Deserialize, Serialize};
use std::sync::Arc;
use std::time::{Instant, SystemTime, UNIX_EPOCH};

pub const DEFAULT_DEBOUNCE_MS: i64 = 1_500;
pub const DEFAULT_IDLE_PAUSE_TIMEOUT_MS: i64 = 3 * 60 * 1_000;
pub const LOOP_END_WINDOW_MS: i64 = 5_000;
pub const LOOP_END_RATIO: f64 = 0.90;
pub const LOOP_START_WINDOW_MS: i64 = 3_000;
pub const LOOP_MIN_DROP_MS: i64 = 3_000;
pub const LOOP_MIN_LISTENED_MS: i64 = 10_000;
pub const NEAR_END_PAUSE_WINDOW_MS: i64 = 3_000;
pub const NEAR_END_PAUSE_RATIO: f64 = 0.95;
pub const SKIP_COMPLETION_THRESHOLD: f32 = 0.50;
pub const SKIP_UNKNOWN_DURATION_MS: i64 = 30_000;
pub const TRACK_OVERRUN_GRACE_MS: i64 = 15_000;
pub const STALL_THRESHOLD_MS: i64 = 20_000;
pub const STALE_ATTACH_GRACE_MS: i64 = 60_000;
pub const MAX_UNKNOWN_DURATION_SEGMENT_MS: i64 = 2 * 60 * 60 * 1_000;

pub trait TrackerClock: Send + Sync {
    fn elapsed_realtime_ms(&self) -> i64;
    fn current_time_millis(&self) -> i64;
}

pub struct SystemTrackerClock {
    boot: Instant,
}

impl SystemTrackerClock {
    pub fn new() -> Self {
        Self {
            boot: Instant::now(),
        }
    }
}

impl Default for SystemTrackerClock {
    fn default() -> Self {
        Self::new()
    }
}

impl TrackerClock for SystemTrackerClock {
    fn elapsed_realtime_ms(&self) -> i64 {
        self.boot.elapsed().as_millis() as i64
    }

    fn current_time_millis(&self) -> i64 {
        SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map(|d| d.as_millis() as i64)
            .unwrap_or(0)
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum PlaybackStatus {
    None,
    Stopped,
    Paused,
    Playing,
    FastForwarding,
    Rewinding,
    Buffering,
    Error,
    Connecting,
    SkippingToPrevious,
    SkippingToNext,
    SkippingToQueueItem,
}

impl PlaybackStatus {
    pub fn is_terminal(self) -> bool {
        matches!(self, Self::Stopped | Self::None | Self::Error)
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PlaybackStateSnapshot {
    pub status: PlaybackStatus,
    pub position_ms: i64,
    pub playback_speed: f32,
    pub last_position_update_time_ms: i64,
}

impl Default for PlaybackStateSnapshot {
    fn default() -> Self {
        Self {
            status: PlaybackStatus::None,
            position_ms: 0,
            playback_speed: 1.0,
            last_position_update_time_ms: 0,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct MediaMetadataSnapshot {
    pub title: String,
    pub artist: String,
    pub album: String,
    pub duration_ms: i64,
    pub artwork_uri: Option<String>,
    pub is_advertisement: bool,
    pub album_artist: Option<String>,
    pub track_number: Option<i32>,
    pub album_track_count: Option<i32>,
    pub disc_number: Option<i32>,
}

#[derive(Debug, Clone, PartialEq)]
pub enum PlaybackEvent {
    Tick,
    MetadataChanged {
        source_package: String,
        metadata: MediaMetadataSnapshot,
    },
    StateChanged {
        source_package: String,
        state: PlaybackStateSnapshot,
    },
    SessionSnapshot {
        source_package: String,
        metadata: Option<MediaMetadataSnapshot>,
        state: Option<PlaybackStateSnapshot>,
    },
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct NowTrackingState {
    pub source_package: String,
    pub raw_title: String,
    pub raw_artist: String,
    pub normalized_title: String,
    pub normalized_artist: String,
    pub album: String,
    pub duration_ms: i64,
    pub artwork_uri: Option<String>,
    pub is_playing: bool,
    pub accumulated_ms: i64,
    pub effective_listened_ms: i64,
    pub playback_position_ms: i64,
    pub segment_start_elapsed_ms: Option<i64>,
    pub is_debouncing: bool,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct CompletedListenSession {
    pub source_package: String,
    pub raw_title: String,
    pub raw_artist: String,
    pub album: String,
    pub duration_ms: i64,
    pub artwork_uri: Option<String>,
    pub started_at_epoch: i64,
    pub ended_at_epoch: i64,
    pub actual_listened_ms: i64,
    pub completed_ratio: f32,
    pub was_skipped: bool,
    pub album_artist: Option<String>,
    pub track_number: Option<i32>,
    pub album_track_count: Option<i32>,
    pub disc_number: Option<i32>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum SessionPhase {
    Pending,
    Active,
}

#[derive(Debug, Clone)]
struct ActiveSession {
    source_package: String,
    raw_title: String,
    raw_artist: String,
    normalized_title: String,
    normalized_artist: String,
    dedup_key: String,
    album: String,
    duration_ms: i64,
    artwork_uri: Option<String>,
    album_artist: Option<String>,
    track_number: Option<i32>,
    album_track_count: Option<i32>,
    disc_number: Option<i32>,
    started_at_epoch: i64,
    phase: SessionPhase,
    accumulated_ms: i64,
    segment_start_elapsed_ms: Option<i64>,
    paused_since_elapsed_ms: Option<i64>,
    last_playing_position_ms: i64,
    last_position_update_elapsed_ms: i64,
    last_real_progress_elapsed_ms: i64,
    last_playback_speed: f32,
}

impl ActiveSession {
    fn effective_listened_ms(&self, now_elapsed_ms: i64) -> i64 {
        let open = match self.segment_start_elapsed_ms {
            Some(start) => (now_elapsed_ms - start).max(0),
            None => 0,
        };
        let total = self.accumulated_ms + open;
        if self.duration_ms <= 0 {
            total.min(MAX_UNKNOWN_DURATION_SEGMENT_MS)
        } else {
            total
        }
    }

    fn close_open_segment(&mut self, end_elapsed_ms: i64) {
        if let Some(start) = self.segment_start_elapsed_ms.take() {
            let delta = (end_elapsed_ms - start).max(0);
            self.accumulated_ms += delta;
            if self.duration_ms <= 0 && self.accumulated_ms > MAX_UNKNOWN_DURATION_SEGMENT_MS {
                self.accumulated_ms = MAX_UNKNOWN_DURATION_SEGMENT_MS;
            }
        }
    }

    fn to_now_tracking(&self, now_elapsed_ms: i64) -> NowTrackingState {
        let effective_listened_ms = self.effective_listened_ms(now_elapsed_ms);
        let playback_position_ms = if self.last_playing_position_ms > 0 {
            let speed = if self.last_playback_speed.is_finite() && self.last_playback_speed > 0.0 {
                self.last_playback_speed as f64
            } else {
                1.0
            };
            let delta = if self.segment_start_elapsed_ms.is_some() {
                ((now_elapsed_ms - self.last_position_update_elapsed_ms).max(0) as f64 * speed)
                    as i64
            } else {
                0
            };
            let projected = self.last_playing_position_ms + delta;
            if self.duration_ms > 0 {
                projected.clamp(0, self.duration_ms)
            } else {
                projected.max(0)
            }
        } else if self.duration_ms > 0 {
            effective_listened_ms.clamp(0, self.duration_ms)
        } else {
            effective_listened_ms.max(0)
        };
        NowTrackingState {
            source_package: self.source_package.clone(),
            raw_title: self.raw_title.clone(),
            raw_artist: self.raw_artist.clone(),
            normalized_title: self.normalized_title.clone(),
            normalized_artist: self.normalized_artist.clone(),
            album: self.album.clone(),
            duration_ms: self.duration_ms,
            artwork_uri: self.artwork_uri.clone(),
            is_playing: self.segment_start_elapsed_ms.is_some(),
            accumulated_ms: self.accumulated_ms,
            effective_listened_ms,
            playback_position_ms,
            segment_start_elapsed_ms: self.segment_start_elapsed_ms,
            is_debouncing: self.phase == SessionPhase::Pending,
        }
    }
}

pub struct PlaySessionStateMachine {
    clock: Arc<dyn TrackerClock>,
    debounce_ms: i64,
    idle_pause_timeout_ms: i64,
    current: Option<ActiveSession>,
}

impl PlaySessionStateMachine {
    pub fn new(clock: Arc<dyn TrackerClock>) -> Self {
        Self::with_config(clock, DEFAULT_DEBOUNCE_MS, DEFAULT_IDLE_PAUSE_TIMEOUT_MS)
    }

    pub fn with_config(
        clock: Arc<dyn TrackerClock>,
        debounce_ms: i64,
        idle_pause_timeout_ms: i64,
    ) -> Self {
        Self {
            clock,
            debounce_ms,
            idle_pause_timeout_ms,
            current: None,
        }
    }

    pub fn now_tracking(&self) -> Option<NowTrackingState> {
        let now = self.clock.elapsed_realtime_ms();
        self.current.as_ref().map(|s| s.to_now_tracking(now))
    }

    pub fn on_playback_event(&mut self, event: PlaybackEvent) -> Vec<CompletedListenSession> {
        let now_elapsed = self.clock.elapsed_realtime_ms();
        let now_epoch = self.clock.current_time_millis();
        let mut completed = Vec::new();

        // Check idle pause timeout first
        if let Some(done) = self.check_idle_pause_timeout(now_elapsed, now_epoch) {
            completed.push(done);
        }

        // Check promotion / overrun / stall on active segment
        self.promote_if_ready(now_elapsed);
        if self.check_overrun_guard(now_elapsed) {
            if let Some(done) = self.check_idle_pause_timeout(now_elapsed, now_epoch) {
                completed.push(done);
            }
        }

        match event {
            PlaybackEvent::Tick => {}
            PlaybackEvent::MetadataChanged {
                source_package,
                metadata,
            } => {
                self.handle_metadata(&source_package, &metadata, None, now_elapsed, now_epoch, &mut completed);
            }
            PlaybackEvent::StateChanged {
                source_package,
                state,
            } => {
                self.handle_state_changed(&source_package, &state, now_elapsed, now_epoch, &mut completed);
            }
            PlaybackEvent::SessionSnapshot {
                source_package,
                metadata,
                state,
            } => {
                let mut skip_state_changed = false;
                if let Some(meta) = metadata {
                    skip_state_changed = self.handle_metadata(
                        &source_package,
                        &meta,
                        state.as_ref(),
                        now_elapsed,
                        now_epoch,
                        &mut completed,
                    );
                }
                if !skip_state_changed {
                    if let Some(st) = state {
                        self.handle_state_changed(&source_package, &st, now_elapsed, now_epoch, &mut completed);
                    }
                }
            }
        }

        self.promote_if_ready(now_elapsed);
        completed
    }

    pub fn on_session_ended(&mut self, source_package: &str) -> Vec<CompletedListenSession> {
        let now_elapsed = self.clock.elapsed_realtime_ms();
        let now_epoch = self.clock.current_time_millis();
        let mut completed = Vec::new();
        let matches = self
            .current
            .as_ref()
            .map(|s| s.source_package.eq_ignore_ascii_case(source_package))
            .unwrap_or(false);
        if matches {
            if let Some(done) = self.finalize_current(now_elapsed, now_epoch, false) {
                completed.push(done);
            }
        }
        completed
    }

    pub fn flush(&mut self) -> Vec<CompletedListenSession> {
        let now_elapsed = self.clock.elapsed_realtime_ms();
        let now_epoch = self.clock.current_time_millis();
        let mut completed = Vec::new();
        if let Some(done) = self.finalize_current(now_elapsed, now_epoch, false) {
            completed.push(done);
        }
        completed
    }

    fn handle_metadata(
        &mut self,
        source_package: &str,
        metadata: &MediaMetadataSnapshot,
        initial_state: Option<&PlaybackStateSnapshot>,
        now_elapsed: i64,
        now_epoch: i64,
        completed: &mut Vec<CompletedListenSession>,
    ) -> bool {
        if AdAndPlaceholderFilter::is_ad_or_placeholder(
            &metadata.title,
            &metadata.artist,
            &metadata.album,
            metadata.is_advertisement,
        ) || AdAndPlaceholderFilter::is_short_unknown_artist_ad(
            &metadata.title,
            &metadata.artist,
            metadata.duration_ms,
        ) {
            if let Some(done) = self.finalize_current(now_elapsed, now_epoch, false) {
                completed.push(done);
            }
            return false;
        }

        let norm = MusicMetadataNormalizer::normalize(&metadata.title, &metadata.artist);

        // Same-track metadata patching
        if let Some(cur) = self.current.as_mut() {
            let same_pkg = cur.source_package.eq_ignore_ascii_case(source_package);
            let same_identity = cur.raw_title == metadata.title && cur.raw_artist == metadata.artist;
            let same_dedup = cur.dedup_key == norm.dedup_key;
            if same_pkg && (same_identity || same_dedup) {
                if metadata.duration_ms > 0 {
                    cur.duration_ms = metadata.duration_ms;
                }
                if !metadata.album.trim().is_empty() {
                    cur.album = metadata.album.clone();
                }
                if metadata.album_artist.as_deref().map(|s| !s.trim().is_empty()).unwrap_or(false) {
                    cur.album_artist = metadata.album_artist.clone();
                }
                if metadata.track_number.is_some() {
                    cur.track_number = metadata.track_number;
                }
                if metadata.album_track_count.is_some() {
                    cur.album_track_count = metadata.album_track_count;
                }
                if metadata.disc_number.is_some() {
                    cur.disc_number = metadata.disc_number;
                }
                if metadata.artwork_uri.as_deref().map(|s| !s.trim().is_empty()).unwrap_or(false) {
                    cur.artwork_uri = metadata.artwork_uri.clone();
                }
                return false;
            }
        }

        // Different track -> finalize current and start new Pending session
        let was_switching_track = self.current.is_some();
        if let Some(done) = self.finalize_current(now_elapsed, now_epoch, false) {
            completed.push(done);
        }

        let mut is_valid_playing = initial_state
            .map(|st| self.is_valid_attach_playing(st, metadata.duration_ms, now_elapsed))
            .unwrap_or(false);

        let mut pos = initial_state.map(|s| s.position_ms).unwrap_or(0);
        let speed = initial_state.map(|s| s.playback_speed).unwrap_or(1.0);
        let mut upd = initial_state
            .map(|s| s.last_position_update_time_ms)
            .filter(|&t| t != 0)
            .unwrap_or(now_elapsed);
        let mut clamped_stale_pos = false;

        if was_switching_track {
            if let Some(st) = initial_state {
                let speed_ok = st.playback_speed.is_finite() && st.playback_speed > 0.0;
                if st.status == PlaybackStatus::Playing && speed_ok {
                    let stale_carried_pos = !is_valid_playing
                        || (metadata.duration_ms > 0 && pos >= metadata.duration_ms);
                    if stale_carried_pos {
                        is_valid_playing = true;
                        pos = 0;
                        upd = now_elapsed;
                        clamped_stale_pos = true;
                    }
                }
            }
        }

        self.current = Some(ActiveSession {
            source_package: source_package.to_string(),
            raw_title: metadata.title.clone(),
            raw_artist: metadata.artist.clone(),
            normalized_title: norm.normalized_title,
            normalized_artist: norm.normalized_artist,
            dedup_key: norm.dedup_key,
            album: metadata.album.clone(),
            duration_ms: metadata.duration_ms,
            artwork_uri: metadata.artwork_uri.clone(),
            album_artist: metadata.album_artist.clone(),
            track_number: metadata.track_number,
            album_track_count: metadata.album_track_count,
            disc_number: metadata.disc_number,
            started_at_epoch: now_epoch,
            phase: SessionPhase::Pending,
            accumulated_ms: 0,
            segment_start_elapsed_ms: if is_valid_playing { Some(now_elapsed) } else { None },
            paused_since_elapsed_ms: if is_valid_playing { None } else { Some(now_elapsed) },
            last_playing_position_ms: pos,
            last_position_update_elapsed_ms: upd,
            last_real_progress_elapsed_ms: now_elapsed,
            last_playback_speed: if speed.is_finite() && speed > 0.0 { speed } else { 1.0 },
        });
        clamped_stale_pos
    }

    fn is_valid_attach_playing(
        &self,
        state: &PlaybackStateSnapshot,
        duration_ms: i64,
        now_elapsed: i64,
    ) -> bool {
        if state.status != PlaybackStatus::Playing {
            return false;
        }
        if !state.playback_speed.is_finite() || state.playback_speed <= 0.0 {
            return false;
        }
        if duration_ms > 0 && state.last_position_update_time_ms != 0 {
            let elapsed_since_upd = (now_elapsed - state.last_position_update_time_ms).max(0);
            let projected_pos =
                state.position_ms + (elapsed_since_upd as f64 * state.playback_speed as f64) as i64;
            if projected_pos > duration_ms + STALE_ATTACH_GRACE_MS {
                return false;
            }
        }
        true
    }

    fn handle_state_changed(
        &mut self,
        source_package: &str,
        state: &PlaybackStateSnapshot,
        now_elapsed: i64,
        now_epoch: i64,
        completed: &mut Vec<CompletedListenSession>,
    ) {
        let same_pkg = self
            .current
            .as_ref()
            .map(|s| s.source_package.eq_ignore_ascii_case(source_package))
            .unwrap_or(false);
        if !same_pkg {
            return;
        }

        // Terminal states finalize immediately
        if state.status.is_terminal() {
            if let Some(done) = self.finalize_current(now_elapsed, now_epoch, false) {
                completed.push(done);
            }
            return;
        }

        // Treat Playing with speed <= 0 or NaN as Paused
        let effective_playing = state.status == PlaybackStatus::Playing
            && state.playback_speed.is_finite()
            && state.playback_speed > 0.0;

        if effective_playing {
            // Check single-track loop restart
            if self.is_single_track_loop(state.position_ms, now_elapsed) {
                let cloned_meta = self.current.as_ref().map(|s| MediaMetadataSnapshot {
                    title: s.raw_title.clone(),
                    artist: s.raw_artist.clone(),
                    album: s.album.clone(),
                    duration_ms: s.duration_ms,
                    artwork_uri: s.artwork_uri.clone(),
                    is_advertisement: false,
                    album_artist: s.album_artist.clone(),
                    track_number: s.track_number,
                    album_track_count: s.album_track_count,
                    disc_number: s.disc_number,
                });
                let pkg = source_package.to_string();
                if let Some(done) = self.finalize_current(now_elapsed, now_epoch, true) {
                    completed.push(done);
                }
                if let Some(meta) = cloned_meta {
                    self.handle_metadata(&pkg, &meta, Some(state), now_elapsed, now_epoch, completed);
                }
                return;
            }

            // Check stall guard
            if let Some(cur) = self.current.as_mut() {
                if cur.segment_start_elapsed_ms.is_some()
                    && state.position_ms > 0
                    && cur.last_position_update_elapsed_ms > 0
                    && state.last_position_update_time_ms > cur.last_position_update_elapsed_ms
                    && state.position_ms == cur.last_playing_position_ms
                    && (state.last_position_update_time_ms - cur.last_real_progress_elapsed_ms)
                        >= STALL_THRESHOLD_MS
                {
                    let stall_end = cur.last_real_progress_elapsed_ms.min(now_elapsed);
                    cur.close_open_segment(stall_end);
                    cur.paused_since_elapsed_ms = Some(now_elapsed);
                    return;
                }

                // Update telemetry
                if state.position_ms != cur.last_playing_position_ms {
                    cur.last_real_progress_elapsed_ms = now_elapsed;
                }
                cur.last_playing_position_ms = state.position_ms;
                if state.last_position_update_time_ms != 0 {
                    cur.last_position_update_elapsed_ms = state.last_position_update_time_ms;
                } else {
                    cur.last_position_update_elapsed_ms = now_elapsed;
                }
                cur.last_playback_speed = state.playback_speed;

                if cur.segment_start_elapsed_ms.is_none() {
                    cur.segment_start_elapsed_ms = Some(now_elapsed);
                    cur.paused_since_elapsed_ms = None;
                }
            }
        } else {
            // Paused / Buffering / etc.
            let near_end = if let Some(cur) = self.current.as_mut() {
                cur.close_open_segment(now_elapsed);
                if cur.paused_since_elapsed_ms.is_none() {
                    cur.paused_since_elapsed_ms = Some(now_elapsed);
                }
                state.status == PlaybackStatus::Paused
                    && cur.phase == SessionPhase::Active
                    && cur.duration_ms > 0
                    && state.position_ms >= cur.duration_ms
                    && ((cur.accumulated_ms as f64 / cur.duration_ms as f64) >= 0.90
                        || (cur.duration_ms - cur.accumulated_ms) <= NEAR_END_PAUSE_WINDOW_MS)
            } else {
                false
            };

            if near_end {
                if let Some(done) = self.finalize_current(now_elapsed, now_epoch, false) {
                    completed.push(done);
                }
            }
        }
    }

    fn is_single_track_loop(&self, new_pos_ms: i64, now_elapsed: i64) -> bool {
        let Some(cur) = self.current.as_ref() else {
            return false;
        };
        if cur.phase != SessionPhase::Active || cur.duration_ms <= 0 {
            return false;
        }
        let dur = cur.duration_ms;
        if !(0..=LOOP_START_WINDOW_MS).contains(&new_pos_ms) {
            return false;
        }
        let prev_pos = cur.last_playing_position_ms;
        let near_end = (dur > LOOP_END_WINDOW_MS && prev_pos >= dur - LOOP_END_WINDOW_MS)
            || (prev_pos as f64 / dur as f64) >= LOOP_END_RATIO;
        if !near_end {
            return false;
        }
        let min_drop = LOOP_MIN_DROP_MS.min(dur / 2);
        if new_pos_ms >= prev_pos - min_drop {
            return false;
        }
        let min_listened = LOOP_MIN_LISTENED_MS.min((dur as f64 * 0.5) as i64);
        cur.effective_listened_ms(now_elapsed) >= min_listened
    }

    fn promote_if_ready(&mut self, now_elapsed: i64) {
        if let Some(cur) = self.current.as_mut() {
            if cur.phase == SessionPhase::Pending
                && cur.effective_listened_ms(now_elapsed) >= self.debounce_ms
            {
                cur.phase = SessionPhase::Active;
            }
        }
    }

    fn check_overrun_guard(&mut self, now_elapsed: i64) -> bool {
        let Some(cur) = self.current.as_mut() else {
            return false;
        };
        if cur.segment_start_elapsed_ms.is_none() || cur.duration_ms <= 0 {
            return false;
        }
        let remaining = (cur.duration_ms - cur.last_playing_position_ms).max(0);
        let speed = if cur.last_playback_speed.is_finite() && cur.last_playback_speed > 0.0 {
            cur.last_playback_speed as f64
        } else {
            1.0
        };
        let projected_end = cur.last_position_update_elapsed_ms
            + (remaining as f64 / speed) as i64
            + TRACK_OVERRUN_GRACE_MS;
        if now_elapsed > projected_end {
            cur.close_open_segment(projected_end.min(now_elapsed));
            if cur.paused_since_elapsed_ms.is_none() {
                cur.paused_since_elapsed_ms = Some(now_elapsed);
            }
            return true;
        }
        false
    }

    fn check_idle_pause_timeout(
        &mut self,
        now_elapsed: i64,
        now_epoch: i64,
    ) -> Option<CompletedListenSession> {
        let timed_out = self
            .current
            .as_ref()
            .map(|cur| {
                cur.segment_start_elapsed_ms.is_none()
                    && cur
                        .paused_since_elapsed_ms
                        .map(|p| now_elapsed - p >= self.idle_pause_timeout_ms)
                        .unwrap_or(false)
            })
            .unwrap_or(false);

        if timed_out {
            self.finalize_current(now_elapsed, now_epoch, false)
        } else {
            None
        }
    }

    fn finalize_current(
        &mut self,
        now_elapsed: i64,
        now_epoch: i64,
        is_loop_restart: bool,
    ) -> Option<CompletedListenSession> {
        let mut session = self.current.take()?;
        session.close_open_segment(now_elapsed);
        if session.phase == SessionPhase::Pending && session.accumulated_ms >= self.debounce_ms {
            session.phase = SessionPhase::Active;
        }
        if session.phase != SessionPhase::Active || session.accumulated_ms <= 0 {
            return None;
        }

        let actual_ms = session.accumulated_ms;
        let completed_ratio = if session.duration_ms > 0 {
            (actual_ms as f32 / session.duration_ms as f32).clamp(0.0, 1.0)
        } else {
            0.0
        };
        let was_skipped = if is_loop_restart {
            false
        } else if session.duration_ms > 0 {
            completed_ratio < SKIP_COMPLETION_THRESHOLD
        } else {
            actual_ms < SKIP_UNKNOWN_DURATION_MS
        };

        Some(CompletedListenSession {
            source_package: session.source_package,
            raw_title: session.raw_title,
            raw_artist: session.raw_artist,
            album: session.album,
            duration_ms: session.duration_ms,
            artwork_uri: session.artwork_uri,
            started_at_epoch: session.started_at_epoch,
            ended_at_epoch: now_epoch.max(session.started_at_epoch),
            actual_listened_ms: actual_ms,
            completed_ratio,
            was_skipped,
            album_artist: session.album_artist,
            track_number: session.track_number,
            album_track_count: session.album_track_count,
            disc_number: session.disc_number,
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::atomic::{AtomicI64, Ordering};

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

    fn meta(title: &str, artist: &str, duration_ms: i64) -> MediaMetadataSnapshot {
        MediaMetadataSnapshot {
            title: title.to_string(),
            artist: artist.to_string(),
            album: "Test Album".to_string(),
            duration_ms,
            ..Default::default()
        }
    }

    fn playing(pos: i64, upd: i64) -> PlaybackStateSnapshot {
        PlaybackStateSnapshot {
            status: PlaybackStatus::Playing,
            position_ms: pos,
            playback_speed: 1.0,
            last_position_update_time_ms: upd,
        }
    }

    #[test]
    fn sub_debounce_track_is_discarded() {
        let clock = Arc::new(FakeClock::new(10_000, 1_700_000_000_000));
        let mut sm = PlaySessionStateMachine::new(clock.clone());
        sm.on_playback_event(PlaybackEvent::SessionSnapshot {
            source_package: "spotify".into(),
            metadata: Some(meta("Song A", "Artist A", 200_000)),
            state: Some(playing(0, 10_000)),
        });
        assert!(sm.now_tracking().unwrap().is_debouncing);

        clock.advance(1_000); // < 1500ms
        let done = sm.on_session_ended("spotify");
        assert!(done.is_empty());
    }

    #[test]
    fn now_tracking_effective_listened_ms_includes_open_segment() {
        let clock = Arc::new(FakeClock::new(10_000, 1_700_000_000_000));
        let mut sm = PlaySessionStateMachine::new(clock.clone());
        sm.on_playback_event(PlaybackEvent::SessionSnapshot {
            source_package: "spotify".into(),
            metadata: Some(meta("Live Track", "Artist A", 240_000)),
            state: Some(playing(0, 10_000)),
        });
        clock.advance(45_000);
        sm.on_playback_event(PlaybackEvent::Tick);
        let nt = sm.now_tracking().unwrap();
        assert!(!nt.is_debouncing);
        assert!(nt.is_playing);
        assert_eq!(nt.accumulated_ms, 0);
        assert_eq!(nt.effective_listened_ms, 45_000);
    }

    #[test]
    fn debounce_promotion_and_skip_classification() {
        let clock = Arc::new(FakeClock::new(10_000, 1_700_000_000_000));
        let mut sm = PlaySessionStateMachine::new(clock.clone());
        sm.on_playback_event(PlaybackEvent::SessionSnapshot {
            source_package: "spotify".into(),
            metadata: Some(meta("Song A", "Artist A", 200_000)),
            state: Some(playing(0, 10_000)),
        });
        clock.advance(10_000); // 10s / 200s = 5% -> skipped
        let done = sm.on_session_ended("spotify");
        assert_eq!(done.len(), 1);
        assert_eq!(done[0].actual_listened_ms, 10_000);
        assert!(done[0].was_skipped);
    }

    #[test]
    fn idle_pause_timeout_finalizes_after_3_minutes() {
        let clock = Arc::new(FakeClock::new(10_000, 1_700_000_000_000));
        let mut sm = PlaySessionStateMachine::new(clock.clone());
        sm.on_playback_event(PlaybackEvent::SessionSnapshot {
            source_package: "spotify".into(),
            metadata: Some(meta("Song A", "Artist A", 100_000)),
            state: Some(playing(0, 10_000)),
        });
        clock.advance(60_000);
        sm.on_playback_event(PlaybackEvent::StateChanged {
            source_package: "spotify".into(),
            state: PlaybackStateSnapshot {
                status: PlaybackStatus::Paused,
                position_ms: 60_000,
                playback_speed: 0.0,
                last_position_update_time_ms: 70_000,
            },
        });
        clock.advance(DEFAULT_IDLE_PAUSE_TIMEOUT_MS);
        let done = sm.on_playback_event(PlaybackEvent::Tick);
        assert_eq!(done.len(), 1);
        assert_eq!(done[0].actual_listened_ms, 60_000);
        assert!(!done[0].was_skipped);
    }

    #[test]
    fn single_track_loop_restart_emits_non_skipped_and_starts_new() {
        let clock = Arc::new(FakeClock::new(10_000, 1_700_000_000_000));
        let mut sm = PlaySessionStateMachine::new(clock.clone());
        sm.on_playback_event(PlaybackEvent::SessionSnapshot {
            source_package: "spotify".into(),
            metadata: Some(meta("Loop Song", "Artist", 60_000)),
            state: Some(playing(0, 10_000)),
        });
        clock.advance(56_000);
        sm.on_playback_event(PlaybackEvent::StateChanged {
            source_package: "spotify".into(),
            state: playing(56_000, 66_000),
        });
        clock.advance(4_000);
        let done = sm.on_playback_event(PlaybackEvent::StateChanged {
            source_package: "spotify".into(),
            state: playing(500, 70_000),
        });
        assert_eq!(done.len(), 1);
        assert!(!done[0].was_skipped);
        assert!(sm.now_tracking().is_some());
        assert!(sm.now_tracking().unwrap().is_debouncing);
    }

    #[test]
    fn mid_track_metadata_patch_does_not_split_session() {
        let clock = Arc::new(FakeClock::new(10_000, 1_700_000_000_000));
        let mut sm = PlaySessionStateMachine::new(clock.clone());
        sm.on_playback_event(PlaybackEvent::SessionSnapshot {
            source_package: "spotify".into(),
            metadata: Some(meta("Track 1", "Artist", 0)),
            state: Some(playing(0, 10_000)),
        });
        clock.advance(5_000);
        let done = sm.on_playback_event(PlaybackEvent::MetadataChanged {
            source_package: "spotify".into(),
            metadata: meta("Track 1", "Artist", 180_000),
        });
        assert!(done.is_empty());
        assert_eq!(sm.now_tracking().unwrap().duration_ms, 180_000);
    }

    #[test]
    fn ad_interruption_finalizes_real_song() {
        let clock = Arc::new(FakeClock::new(10_000, 1_700_000_000_000));
        let mut sm = PlaySessionStateMachine::new(clock.clone());
        sm.on_playback_event(PlaybackEvent::SessionSnapshot {
            source_package: "spotify".into(),
            metadata: Some(meta("Real Song", "Real Artist", 100_000)),
            state: Some(playing(0, 10_000)),
        });
        clock.advance(60_000);
        let done = sm.on_playback_event(PlaybackEvent::MetadataChanged {
            source_package: "spotify".into(),
            metadata: meta("Advertisement", "Spotify", 30_000),
        });
        assert_eq!(done.len(), 1);
        assert_eq!(done[0].raw_title, "Real Song");
        assert!(sm.now_tracking().is_none());
    }

    #[test]
    fn stall_guard_does_not_false_trigger_at_2s_and_triggers_at_20s_from_zero_elapsed() {
        let clock = Arc::new(FakeClock::new(0, 1_700_000_000_000));
        let mut sm = PlaySessionStateMachine::new(clock.clone());
        sm.on_playback_event(PlaybackEvent::SessionSnapshot {
            source_package: "spotify".into(),
            metadata: Some(meta("Stall Track", "Artist", 180_000)),
            state: Some(playing(5_000, 0)),
        });
        assert!(sm.now_tracking().unwrap().is_playing);

        // At 2_000ms with unchanged position, must remain playing
        clock.advance(2_000);
        sm.on_playback_event(PlaybackEvent::StateChanged {
            source_package: "spotify".into(),
            state: playing(5_000, 2_000),
        });
        assert!(sm.now_tracking().unwrap().is_playing);

        // At 20_000ms with unchanged position, stall guard must pause session
        clock.advance(18_000);
        sm.on_playback_event(PlaybackEvent::StateChanged {
            source_package: "spotify".into(),
            state: playing(5_000, 20_000),
        });
        let nt = sm.now_tracking().unwrap();
        assert!(!nt.is_playing);
        assert_eq!(nt.accumulated_ms, 0);
    }

    #[test]
    fn overrun_guard_triggers_at_duration_plus_15s_from_zero_elapsed() {
        let clock = Arc::new(FakeClock::new(0, 1_700_000_000_000));
        let mut sm = PlaySessionStateMachine::new(clock.clone());
        sm.on_playback_event(PlaybackEvent::SessionSnapshot {
            source_package: "spotify".into(),
            metadata: Some(meta("Short Track", "Artist", 60_000)),
            state: Some(playing(0, 0)),
        });
        assert!(sm.now_tracking().unwrap().is_playing);

        clock.advance(60_000 + TRACK_OVERRUN_GRACE_MS);
        sm.on_playback_event(PlaybackEvent::Tick);
        assert!(sm.now_tracking().unwrap().is_playing);

        clock.advance(1);
        sm.on_playback_event(PlaybackEvent::Tick);
        let nt = sm.now_tracking().unwrap();
        assert!(!nt.is_playing);
        assert_eq!(nt.accumulated_ms, 60_000 + TRACK_OVERRUN_GRACE_MS);
    }

    #[test]
    fn stale_attach_rejects_pre_boot_negative_monotonic_timestamp() {
        let clock = Arc::new(FakeClock::new(0, 1_700_000_000_000));
        let mut sm = PlaySessionStateMachine::new(clock.clone());
        // Track duration 60s, position 30s, last update was 100s before app start (-100_000)
        // projected_pos = 30_000 + 100_000 = 130_000 > 60_000 + 60_000 (STALE_ATTACH_GRACE_MS)
        let stale_state = playing(30_000, -100_000);
        sm.handle_metadata(
            "spotify",
            &meta("Stale Track", "Artist", 60_000),
            Some(&stale_state),
            0,
            1_700_000_000_000,
            &mut Vec::new(),
        );
        assert!(!sm.now_tracking().unwrap().is_playing);
    }

    #[test]
    fn mid_song_pause_with_position_equal_duration_stays_paused() {
        let clock = Arc::new(FakeClock::new(10_000, 1_700_000_000_000));
        let mut sm = PlaySessionStateMachine::new(clock.clone());
        sm.on_playback_event(PlaybackEvent::SessionSnapshot {
            source_package: "chrome.exe".into(),
            metadata: Some(meta("MSE Track", "Browser Artist", 200_000)),
            state: Some(playing(0, 10_000)),
        });

        // Listen for 120s (60% of 200s — above 50% skip threshold, below 90% near-end)
        clock.advance(120_000);

        // Browser MSE stream reports position_ms == duration_ms on pause
        let done = sm.on_playback_event(PlaybackEvent::StateChanged {
            source_package: "chrome.exe".into(),
            state: PlaybackStateSnapshot {
                status: PlaybackStatus::Paused,
                position_ms: 200_000,
                playback_speed: 0.0,
                last_position_update_time_ms: 130_000,
            },
        });
        assert!(done.is_empty(), "mid-song MSE pause must not prematurely finalize");
        let nt = sm.now_tracking().expect("session must stay active while paused");
        assert!(!nt.is_playing);
        assert_eq!(nt.accumulated_ms, 120_000);
    }

    #[test]
    fn track_switch_with_stale_high_position_clamps_to_zero_and_avoids_overrun() {
        let clock = Arc::new(FakeClock::new(10_000, 1_700_000_000_000));
        let mut sm = PlaySessionStateMachine::new(clock.clone());

        // Track 1 plays for 200s
        sm.on_playback_event(PlaybackEvent::SessionSnapshot {
            source_package: "spotify".into(),
            metadata: Some(meta("Long Song", "Artist A", 240_000)),
            state: Some(playing(0, 10_000)),
        });
        clock.advance(200_000);

        // Switch to Track 2 (120s) while SMTC still reports stale carried-over pos=240_000
        let done = sm.on_playback_event(PlaybackEvent::SessionSnapshot {
            source_package: "spotify".into(),
            metadata: Some(meta("Short Song", "Artist B", 120_000)),
            state: Some(playing(240_000, clock.elapsed_realtime_ms())),
        });
        assert_eq!(done.len(), 1);
        let nt = sm.now_tracking().expect("new track must be active");
        assert!(nt.is_playing, "new track with stale carried-over position must attach as playing");
        assert_eq!(nt.playback_position_ms, 0);

        // Advancing 30s and ticking must NOT trip overrun guard
        clock.advance(30_000);
        sm.on_playback_event(PlaybackEvent::Tick);
        let nt_later = sm.now_tracking().unwrap();
        assert!(nt_later.is_playing, "clamped new track must not trip overrun guard");
        assert_eq!(nt_later.playback_position_ms, 30_000);
    }

    #[test]
    fn static_zero_position_or_zero_update_time_never_trips_stall_guard() {
        let clock = Arc::new(FakeClock::new(10_000, 1_700_000_000_000));
        let mut sm = PlaySessionStateMachine::new(clock.clone());

        // Player reports position_ms == 0 and last_position_update_time_ms == 0
        sm.on_playback_event(PlaybackEvent::SessionSnapshot {
            source_package: "browser".into(),
            metadata: Some(meta("Stream Track", "Artist", 180_000)),
            state: Some(playing(0, 0)),
        });

        // Advance 30s (> STALL_THRESHOLD_MS) with position still 0
        clock.advance(30_000);
        sm.on_playback_event(PlaybackEvent::StateChanged {
            source_package: "browser".into(),
            state: playing(0, clock.elapsed_realtime_ms()),
        });
        assert!(
            sm.now_tracking().unwrap().is_playing,
            "position_ms == 0 must not falsely trip stall guard"
        );

        // Advance another 30s with last_position_update_time_ms == 0
        clock.advance(30_000);
        sm.on_playback_event(PlaybackEvent::StateChanged {
            source_package: "browser".into(),
            state: playing(0, 0),
        });
        assert!(
            sm.now_tracking().unwrap().is_playing,
            "last_position_update_time_ms == 0 must not falsely trip stall guard"
        );
    }
}
