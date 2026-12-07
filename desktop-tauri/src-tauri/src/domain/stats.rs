use chrono::{DateTime, Datelike, NaiveDate, TimeZone, Timelike};
use serde::{Deserialize, Serialize};
use std::collections::{BTreeMap, HashMap, HashSet};

pub const DEFAULT_OVERLAP_WINDOW_MS: i64 = 10_000;
pub const ACTIVE_DAY_MIN_LISTENED_MS: i64 = 30_000;
pub const WEEKLY_10H_TARGET_MS: i64 = 36_000_000;
pub const ALBUM_COMPLETION_WINDOW_MS: i64 = 48 * 3_600_000;

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SyncableListenEvent {
    pub event_uuid: String,
    pub dedup_key: String,
    pub origin_device_id: String,
    pub started_at_epoch: i64,
    pub ended_at_epoch: i64,
    pub actual_listened_ms: i64,
    pub updated_at_epoch: i64,
    pub is_active_output_device: bool,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct MergeResult {
    pub merged: Vec<SyncableListenEvent>,
    pub added_or_updated: Vec<SyncableListenEvent>,
    pub dropped_duplicate_uuids: HashSet<String>,
}

pub struct OverlapDeduplicator;

impl OverlapDeduplicator {
    pub fn merge(
        existing: &[SyncableListenEvent],
        incoming: &[SyncableListenEvent],
        overlap_window_ms: i64,
    ) -> MergeResult {
        let mut existing_by_uuid: HashMap<String, SyncableListenEvent> = HashMap::new();
        for ev in existing {
            existing_by_uuid.insert(ev.event_uuid.clone(), ev.clone());
        }

        // Pass 1: UUID merge (latest updated_at_epoch wins)
        let mut by_uuid = existing_by_uuid.clone();
        for cand in incoming {
            match by_uuid.get(&cand.event_uuid) {
                Some(cur) if cand.updated_at_epoch <= cur.updated_at_epoch => {}
                _ => {
                    by_uuid.insert(cand.event_uuid.clone(), cand.clone());
                }
            }
        }

        // Pass 2: Cross-device overlap dedup grouped by dedup_key
        let mut by_dedup: HashMap<String, Vec<SyncableListenEvent>> = HashMap::new();
        for ev in by_uuid.into_values() {
            by_dedup.entry(ev.dedup_key.clone()).or_default().push(ev);
        }

        let mut merged = Vec::new();
        let mut dropped_duplicate_uuids = HashSet::new();

        for (_key, mut group) in by_dedup {
            group.sort_by(|a, b| {
                b.actual_listened_ms
                    .cmp(&a.actual_listened_ms)
                    .then_with(|| b.is_active_output_device.cmp(&a.is_active_output_device))
                    .then_with(|| a.event_uuid.cmp(&b.event_uuid))
            });

            let mut accepted: Vec<SyncableListenEvent> = Vec::new();
            for cand in group {
                let is_dup = accepted.iter().any(|acc| {
                    acc.origin_device_id != cand.origin_device_id
                        && acc.started_at_epoch <= cand.ended_at_epoch + overlap_window_ms
                        && cand.started_at_epoch <= acc.ended_at_epoch + overlap_window_ms
                });
                if is_dup {
                    dropped_duplicate_uuids.insert(cand.event_uuid.clone());
                } else {
                    accepted.push(cand);
                }
            }
            merged.extend(accepted);
        }

        merged.sort_by(|a, b| {
            a.started_at_epoch
                .cmp(&b.started_at_epoch)
                .then_with(|| a.ended_at_epoch.cmp(&b.ended_at_epoch))
                .then_with(|| a.event_uuid.cmp(&b.event_uuid))
        });

        let added_or_updated = merged
            .iter()
            .filter(|ev| existing_by_uuid.get(&ev.event_uuid) != Some(*ev))
            .cloned()
            .collect();

        MergeResult {
            merged,
            added_or_updated,
            dropped_duplicate_uuids,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct InsightListenEvent {
    pub dedup_key: String,
    pub normalized_artist: String,
    pub album: String,
    pub album_artist: Option<String>,
    pub genre: Option<String>,
    pub track_number: Option<i32>,
    pub album_track_count: Option<i32>,
    pub started_at_epoch: i64,
    pub actual_listened_ms: i64,
    pub was_skipped: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ListeningStreak {
    pub current_streak_days: i32,
    pub longest_streak_days: i32,
    pub active_days_count: i32,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct CompletedAlbumOccurrence {
    pub album: String,
    pub album_artist: String,
    pub track_count: i32,
    pub started_at_epoch: i64,
    pub completed_at_epoch: i64,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum MilestoneType {
    FirstSpin,
    Streak3,
    Streak7,
    Streak30,
    Weekly10h,
    Artist100,
    Discovery50,
    Centurion500,
    AlbumCompletion,
    GenreExplorer,
    NightOwl,
    EarlyBird,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct MilestoneProgress {
    pub milestone_type: MilestoneType,
    pub current: i64,
    pub target: i64,
    pub unlocked: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct HourlyRhythm {
    pub hourly_ms: [i64; 24],
    pub peak_hour: Option<usize>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SummaryDelta {
    pub listened_ms_delta: i64,
    pub listened_pct_delta: Option<f64>,
    pub play_count_delta: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct RankDelta {
    pub key: String,
    pub current_rank: usize,
    pub previous_rank: Option<usize>,
    pub delta: Option<i32>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum DiscoveryTag {
    Obsession,
    NewDiscovery,
    Loyalist,
}

pub struct ListeningInsightsCalculator;

impl ListeningInsightsCalculator {
    fn date_of<Tz: TimeZone>(epoch_ms: i64, tz: &Tz) -> Option<NaiveDate> {
        DateTime::from_timestamp_millis(epoch_ms).map(|dt| dt.with_timezone(tz).date_naive())
    }

    pub fn compute_streak<Tz: TimeZone>(
        events: &[InsightListenEvent],
        now_epoch_ms: i64,
        tz: &Tz,
    ) -> ListeningStreak {
        let mut day_stats: BTreeMap<NaiveDate, (i64, i32)> = BTreeMap::new();
        for ev in events {
            if let Some(day) = Self::date_of(ev.started_at_epoch, tz) {
                let entry = day_stats.entry(day).or_insert((0, 0));
                entry.0 += ev.actual_listened_ms.max(0);
                if !ev.was_skipped {
                    entry.1 += 1;
                }
            }
        }

        let active_days: Vec<NaiveDate> = day_stats
            .into_iter()
            .filter(|(_, (ms, non_skipped))| *ms >= ACTIVE_DAY_MIN_LISTENED_MS || *non_skipped >= 1)
            .map(|(d, _)| d)
            .collect();

        let active_set: HashSet<NaiveDate> = active_days.iter().copied().collect();

        // Longest streak
        let mut longest = 0i32;
        let mut run = 0i32;
        let mut prev: Option<NaiveDate> = None;
        for d in &active_days {
            if let Some(p) = prev {
                if *d == p.succ_opt().unwrap_or(p) {
                    run += 1;
                } else {
                    run = 1;
                }
            } else {
                run = 1;
            }
            if run > longest {
                longest = run;
            }
            prev = Some(*d);
        }

        // Current streak (from today if active, else yesterday if active, else 0)
        let current = if let Some(today) = Self::date_of(now_epoch_ms, tz) {
            let start = if active_set.contains(&today) {
                Some(today)
            } else {
                today.pred_opt().filter(|y| active_set.contains(y))
            };
            if let Some(mut cursor) = start {
                let mut count = 0i32;
                while active_set.contains(&cursor) {
                    count += 1;
                    match cursor.pred_opt() {
                        Some(p) => cursor = p,
                        None => break,
                    }
                }
                count
            } else {
                0
            }
        } else {
            0
        };

        ListeningStreak {
            current_streak_days: current,
            longest_streak_days: longest,
            active_days_count: active_days.len() as i32,
        }
    }

    pub fn find_completed_albums_in_order(
        events: &[InsightListenEvent],
        window_ms: i64,
    ) -> Vec<CompletedAlbumOccurrence> {
        let mut non_skipped: Vec<&InsightListenEvent> =
            events.iter().filter(|e| !e.was_skipped).collect();
        non_skipped.sort_by_key(|e| e.started_at_epoch);

        let mut prefix_start_by_album: HashMap<String, HashMap<i32, i64>> = HashMap::new();
        let mut completed = Vec::new();

        for ev in non_skipped {
            let album = ev.album.trim();
            if album.is_empty() {
                continue;
            }
            let (Some(tn), Some(tc)) = (ev.track_number, ev.album_track_count) else {
                continue;
            };
            if tc < 2 || tn < 1 || tn > tc {
                continue;
            }
            let album_artist = ev
                .album_artist
                .as_deref()
                .map(str::trim)
                .filter(|s| !s.is_empty())
                .unwrap_or(ev.normalized_artist.trim());
            let key = format!("{}::{}", album.to_lowercase(), album_artist.to_lowercase());
            let map = prefix_start_by_album.entry(key).or_default();

            if tn == 1 {
                map.insert(1, ev.started_at_epoch);
            } else if let Some(&prev_start) = map.get(&(tn - 1)) {
                if ev.started_at_epoch - prev_start <= window_ms {
                    map.insert(tn, prev_start);
                    if tn == tc {
                        completed.push(CompletedAlbumOccurrence {
                            album: album.to_string(),
                            album_artist: album_artist.to_string(),
                            track_count: tc,
                            started_at_epoch: prev_start,
                            completed_at_epoch: ev.started_at_epoch,
                        });
                        map.clear();
                    }
                }
            }
        }
        completed
    }

    pub fn compute_milestones<Tz: TimeZone>(
        events: &[InsightListenEvent],
        streak: &ListeningStreak,
        tz: &Tz,
    ) -> Vec<MilestoneProgress> {
        let non_skipped: Vec<&InsightListenEvent> =
            events.iter().filter(|e| !e.was_skipped).collect();
        let total_non_skipped = non_skipped.len() as i64;

        // Max weekly listened ms (ISO week)
        let mut weekly_ms: HashMap<(i32, u32), i64> = HashMap::new();
        let mut artist_counts: HashMap<String, i64> = HashMap::new();
        let mut unique_tracks: HashSet<String> = HashSet::new();
        let mut unique_genres: HashSet<String> = HashSet::new();
        let mut night_owl = 0i64;
        let mut early_bird = 0i64;

        for ev in events {
            if let Some(dt) = DateTime::from_timestamp_millis(ev.started_at_epoch) {
                let local = dt.with_timezone(tz);
                let iso = local.iso_week();
                *weekly_ms.entry((iso.year(), iso.week())).or_insert(0) +=
                    ev.actual_listened_ms.max(0);
            }
        }

        for ev in &non_skipped {
            *artist_counts
                .entry(ev.normalized_artist.to_lowercase())
                .or_insert(0) += 1;
            unique_tracks.insert(ev.dedup_key.clone());
            if let Some(g) = ev.genre.as_deref().map(str::trim).filter(|s| !s.is_empty()) {
                unique_genres.insert(g.to_lowercase());
            }
            if let Some(dt) = DateTime::from_timestamp_millis(ev.started_at_epoch) {
                let h = dt.with_timezone(tz).hour();
                if h <= 4 {
                    night_owl += 1;
                } else if (5..=8).contains(&h) {
                    early_bird += 1;
                }
            }
        }

        let max_weekly_ms = weekly_ms.values().copied().max().unwrap_or(0);
        let max_artist_plays = artist_counts.values().copied().max().unwrap_or(0);
        let completed_albums =
            Self::find_completed_albums_in_order(events, ALBUM_COMPLETION_WINDOW_MS).len() as i64;
        let longest = streak.longest_streak_days as i64;

        let make = |t: MilestoneType, cur: i64, target: i64| MilestoneProgress {
            milestone_type: t,
            current: cur,
            target,
            unlocked: cur >= target,
        };

        vec![
            make(MilestoneType::FirstSpin, total_non_skipped, 1),
            make(MilestoneType::Streak3, longest, 3),
            make(MilestoneType::Streak7, longest, 7),
            make(MilestoneType::Streak30, longest, 30),
            make(MilestoneType::Weekly10h, max_weekly_ms, WEEKLY_10H_TARGET_MS),
            make(MilestoneType::Artist100, max_artist_plays, 100),
            make(MilestoneType::Discovery50, unique_tracks.len() as i64, 50),
            make(MilestoneType::Centurion500, total_non_skipped, 500),
            make(MilestoneType::AlbumCompletion, completed_albums, 1),
            make(MilestoneType::GenreExplorer, unique_genres.len() as i64, 5),
            make(MilestoneType::NightOwl, night_owl, 10),
            make(MilestoneType::EarlyBird, early_bird, 10),
        ]
    }

    pub fn compute_listening_rhythm<Tz: TimeZone>(
        events: &[InsightListenEvent],
        since_epoch_ms: i64,
        tz: &Tz,
    ) -> HourlyRhythm {
        let mut hourly_ms = [0i64; 24];
        for ev in events {
            if ev.started_at_epoch < since_epoch_ms {
                continue;
            }
            if let Some(dt) = DateTime::from_timestamp_millis(ev.started_at_epoch) {
                let hour = dt.with_timezone(tz).hour() as usize;
                if hour < 24 {
                    hourly_ms[hour] += ev.actual_listened_ms.max(0);
                }
            }
        }
        let mut peak_hour = None;
        let mut max_ms = 0i64;
        for (h, &ms) in hourly_ms.iter().enumerate() {
            if ms > max_ms {
                max_ms = ms;
                peak_hour = Some(h);
            }
        }
        HourlyRhythm {
            hourly_ms,
            peak_hour,
        }
    }

    pub fn compute_summary_delta(
        current_ms: i64,
        previous_ms: i64,
        current_plays: i64,
        previous_plays: i64,
    ) -> SummaryDelta {
        let listened_ms_delta = current_ms - previous_ms;
        let listened_pct_delta = if previous_ms > 0 {
            Some((listened_ms_delta as f64 / previous_ms as f64) * 100.0)
        } else {
            None
        };
        SummaryDelta {
            listened_ms_delta,
            listened_pct_delta,
            play_count_delta: current_plays - previous_plays,
        }
    }

    pub fn compute_rank_deltas(current_keys: &[String], previous_keys: &[String]) -> Vec<RankDelta> {
        let prev_map: HashMap<&str, usize> = previous_keys
            .iter()
            .enumerate()
            .map(|(i, k)| (k.as_str(), i + 1))
            .collect();
        current_keys
            .iter()
            .enumerate()
            .map(|(i, k)| {
                let cur_rank = i + 1;
                let prev_rank = prev_map.get(k.as_str()).copied();
                let delta = prev_rank.map(|p| p as i32 - cur_rank as i32);
                RankDelta {
                    key: k.clone(),
                    current_rank: cur_rank,
                    previous_rank: prev_rank,
                    delta,
                }
            })
            .collect()
    }

    pub fn compute_discovery_tag(
        is_artist: bool,
        plays_last_7d: i64,
        total_plays: i64,
        first_seen_epoch_ms: i64,
        now_epoch_ms: i64,
    ) -> Option<DiscoveryTag> {
        let obsession_threshold = if is_artist { 10 } else { 5 };
        if plays_last_7d >= obsession_threshold {
            return Some(DiscoveryTag::Obsession);
        }
        let age_ms = (now_epoch_ms - first_seen_epoch_ms).max(0);
        let day_ms = 24 * 3_600_000i64;
        if age_ms <= 7 * day_ms {
            return Some(DiscoveryTag::NewDiscovery);
        }
        if age_ms >= 30 * day_ms && total_plays >= 5 {
            return Some(DiscoveryTag::Loyalist);
        }
        None
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use chrono::Utc;

    fn sync_ev(
        uuid: &str,
        dedup: &str,
        dev: &str,
        start: i64,
        end: i64,
        ms: i64,
        upd: i64,
        active: bool,
    ) -> SyncableListenEvent {
        SyncableListenEvent {
            event_uuid: uuid.into(),
            dedup_key: dedup.into(),
            origin_device_id: dev.into(),
            started_at_epoch: start,
            ended_at_epoch: end,
            actual_listened_ms: ms,
            updated_at_epoch: upd,
            is_active_output_device: active,
        }
    }

    #[test]
    fn overlap_deduplicator_uuid_and_cross_device_rules() {
        let e1 = sync_ev("u1", "a::t", "pc", 100_000, 200_000, 90_000, 200_000, true);
        let e1_newer = sync_ev("u1", "a::t", "pc", 100_000, 205_000, 95_000, 205_000, true);
        let e2_overlap = sync_ev("u2", "a::t", "phone", 105_000, 195_000, 80_000, 195_000, false);
        let e3_far = sync_ev("u3", "a::t", "phone", 500_000, 600_000, 80_000, 600_000, false);

        let res = OverlapDeduplicator::merge(
            &[e1],
            &[e1_newer.clone(), e2_overlap, e3_far.clone()],
            DEFAULT_OVERLAP_WINDOW_MS,
        );
        assert_eq!(res.merged.len(), 2);
        assert!(res.dropped_duplicate_uuids.contains("u2"));
        assert_eq!(res.merged[0], e1_newer);
        assert_eq!(res.merged[1], e3_far);
    }

    #[test]
    fn streak_and_milestones_and_album_completion() {
        let day_ms = 24 * 3_600_000i64;
        let base = 1_700_000_000_000i64; // UTC
        let evs = vec![
            InsightListenEvent {
                dedup_key: "a::1".into(),
                normalized_artist: "Artist".into(),
                album: "LP".into(),
                album_artist: None,
                genre: Some("Rock".into()),
                track_number: Some(1),
                album_track_count: Some(2),
                started_at_epoch: base - 2 * day_ms,
                actual_listened_ms: 120_000,
                was_skipped: false,
            },
            InsightListenEvent {
                dedup_key: "a::2".into(),
                normalized_artist: "Artist".into(),
                album: "LP".into(),
                album_artist: None,
                genre: Some("Rock".into()),
                track_number: Some(2),
                album_track_count: Some(2),
                started_at_epoch: base - day_ms,
                actual_listened_ms: 120_000,
                was_skipped: false,
            },
        ];
        let streak = ListeningInsightsCalculator::compute_streak(&evs, base, &Utc);
        assert_eq!(streak.current_streak_days, 2); // yesterday grace
        assert_eq!(streak.longest_streak_days, 2);

        let albums = ListeningInsightsCalculator::find_completed_albums_in_order(
            &evs,
            ALBUM_COMPLETION_WINDOW_MS,
        );
        assert_eq!(albums.len(), 1);
        assert_eq!(albums[0].album, "LP");

        let milestones = ListeningInsightsCalculator::compute_milestones(&evs, &streak, &Utc);
        assert_eq!(milestones.len(), 12);
        assert!(
            milestones
                .iter()
                .find(|m| m.milestone_type == MilestoneType::FirstSpin)
                .unwrap()
                .unlocked
        );
        assert!(
            milestones
                .iter()
                .find(|m| m.milestone_type == MilestoneType::AlbumCompletion)
                .unwrap()
                .unlocked
        );
    }
}
