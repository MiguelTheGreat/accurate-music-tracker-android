//! Background online artwork backfill worker for tracks missing cover art
//! (e.g., phone-synced listens without HTTP artwork URLs, or Spotify/Last.fm imports).
//!
//! Queries the public iTunes Search API (zero API key required) with strict
//! normalized artist matching, downloads a 300x300 cover image into
//! `artwork_cache_dir`, and updates `tracks.artwork_uri_or_hash` in SQLite.

use crate::db::database::{Database, TrackMissingArtwork};
use serde::Deserialize;
use sha2::{Digest, Sha256};
use std::collections::HashSet;
use std::fs;
use std::path::PathBuf;
use std::sync::{Arc, Mutex};
use std::time::Duration;

const MAX_BACKFILL_BATCH: u32 = 40;
const REQUEST_SPACING_MS: u64 = 250;
const MAX_DOWNLOAD_BYTES: usize = 2 * 1024 * 1024;

#[derive(Debug, Deserialize)]
struct ItunesSearchResponse {
    #[serde(default)]
    results: Vec<ItunesTrackResult>,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
struct ItunesTrackResult {
    #[serde(default)]
    track_name: Option<String>,
    #[serde(default)]
    artist_name: Option<String>,
    #[serde(default)]
    collection_name: Option<String>,
    #[serde(default)]
    artwork_url100: Option<String>,
}

fn canonical_token(s: &str) -> String {
    s.to_lowercase()
        .chars()
        .map(|c| if c.is_alphanumeric() { c } else { ' ' })
        .collect::<String>()
        .split_whitespace()
        .collect::<Vec<_>>()
        .join(" ")
}

fn artists_match(expected: &str, candidate: &str) -> bool {
    let e = canonical_token(expected);
    let c = canonical_token(candidate);
    if e.is_empty() || c.is_empty() || e == "unknown artist" {
        return false;
    }
    if e == c {
        return true;
    }
    // Allow "Artist A" matching "Artist A & Artist B" / "Artist A feat Artist B"
    // at a word boundary, but never let a short candidate like "MK" match "Mk.gee".
    c.starts_with(&format!("{e} "))
}

/// Parses an iTunes Search API JSON response and picks the best matching
/// cover art URL (upgraded from 100x100 to 300x300) using strict artist matching.
pub fn pick_itunes_artwork_url(
    json_body: &str,
    expected_title: &str,
    expected_artist: &str,
    expected_album: &str,
) -> Option<String> {
    let parsed: ItunesSearchResponse = serde_json::from_str(json_body).ok()?;
    let norm_title = canonical_token(expected_title);
    let norm_album = canonical_token(expected_album);

    let mut best: Option<(i32, String)> = None;
    for item in parsed.results {
        let Some(ref raw_url) = item.artwork_url100 else {
            continue;
        };
        let url_trimmed = raw_url.trim();
        if !url_trimmed.starts_with("http://") && !url_trimmed.starts_with("https://") {
            continue;
        }
        let cand_artist = item.artist_name.as_deref().unwrap_or("");
        if !artists_match(expected_artist, cand_artist) {
            continue;
        }

        let mut score = 10;
        let cand_title = canonical_token(item.track_name.as_deref().unwrap_or(""));
        if !norm_title.is_empty() && !cand_title.is_empty() {
            if cand_title == norm_title {
                score += 20;
            } else if norm_title.len() >= 3
                && (cand_title.contains(&norm_title) || norm_title.contains(&cand_title))
            {
                score += 10;
            }
        }

        let cand_album = canonical_token(item.collection_name.as_deref().unwrap_or(""));
        if !norm_album.is_empty() && !cand_album.is_empty() {
            if cand_album == norm_album {
                score += 15;
            } else if cand_album.contains(&norm_album) || norm_album.contains(&cand_album) {
                score += 6;
            }
        }

        let upgraded = url_trimmed.replace("100x100bb.", "300x300bb.");
        let is_better = match &best {
            None => true,
            Some((best_score, _)) => score > *best_score,
        };
        if is_better {
            best = Some((score, upgraded));
        }
    }

    best.map(|(_, url)| url)
}

pub struct ArtworkBackfillWorker {
    client: reqwest::Client,
    attempted_keys: Mutex<HashSet<String>>,
}

impl Default for ArtworkBackfillWorker {
    fn default() -> Self {
        Self::new()
    }
}

impl ArtworkBackfillWorker {
    pub fn new() -> Self {
        let client = reqwest::Client::builder()
            .timeout(Duration::from_secs(8))
            .user_agent("CollectoDesktop/5.5")
            .build()
            .unwrap_or_else(|_| reqwest::Client::new());
        Self {
            client,
            attempted_keys: Mutex::new(HashSet::new()),
        }
    }

    /// Backfills missing artwork for the most recently played tracks in SQLite.
    /// Calls `on_batch_updated` whenever one or more new covers are saved.
    pub async fn backfill_missing<F>(
        &self,
        db: Arc<Database>,
        artwork_cache_dir: PathBuf,
        mut on_batch_updated: F,
    ) -> usize
    where
        F: FnMut(),
    {
        let candidates: Vec<TrackMissingArtwork> = match db.get_tracks_missing_artwork(MAX_BACKFILL_BATCH) {
            Ok(list) => list,
            Err(_) => return 0,
        };
        if candidates.is_empty() {
            return 0;
        }

        let mut updated_total = 0usize;
        let mut updated_since_notify = 0usize;

        for track in candidates {
            let dedup_key = track.dedup_key.trim().to_string();
            if dedup_key.is_empty()
                || track.normalized_title.trim().is_empty()
                || track.normalized_artist.trim().is_empty()
                || track
                    .normalized_artist
                    .eq_ignore_ascii_case("Unknown Artist")
            {
                continue;
            }

            {
                let mut attempted = self.attempted_keys.lock().unwrap();
                if attempted.len() > 2048 {
                    attempted.clear();
                }
                if !attempted.insert(dedup_key.clone()) {
                    continue;
                }
            }

            if let Some(saved_path) = self
                .fetch_and_cache(&track, &artwork_cache_dir)
                .await
            {
                if db
                    .update_track_artwork(
                        track.track_id,
                        &track.normalized_artist,
                        &track.album,
                        &saved_path,
                    )
                    .is_ok()
                {
                    updated_total += 1;
                    updated_since_notify += 1;
                    if updated_since_notify >= 4 {
                        on_batch_updated();
                        updated_since_notify = 0;
                    }
                }
            }

            tokio::time::sleep(Duration::from_millis(REQUEST_SPACING_MS)).await;
        }

        if updated_since_notify > 0 {
            on_batch_updated();
        }
        updated_total
    }

    async fn fetch_and_cache(
        &self,
        track: &TrackMissingArtwork,
        artwork_cache_dir: &PathBuf,
    ) -> Option<String> {
        let term = format!("{} {}", track.normalized_artist, track.normalized_title);
        let resp = self
            .client
            .get("https://itunes.apple.com/search")
            .query(&[
                ("media", "music"),
                ("entity", "song"),
                ("limit", "5"),
                ("term", term.as_str()),
            ])
            .send()
            .await
            .ok()?;
        if !resp.status().is_success() {
            return None;
        }
        let body = resp.text().await.ok()?;
        let art_url = pick_itunes_artwork_url(
            &body,
            &track.normalized_title,
            &track.normalized_artist,
            &track.album,
        )?;

        let img_resp = self.client.get(&art_url).send().await.ok()?;
        if !img_resp.status().is_success() {
            return None;
        }
        let bytes = img_resp.bytes().await.ok()?;
        if bytes.is_empty() || bytes.len() > MAX_DOWNLOAD_BYTES {
            return None;
        }

        let _ = fs::create_dir_all(artwork_cache_dir);
        let digest = Sha256::digest(&bytes);
        let short_hex: String = digest[..8].iter().map(|b| format!("{b:02x}")).collect();
        let path = artwork_cache_dir.join(format!("itunes_{short_hex}.img"));
        if !path.exists() {
            fs::write(&path, &bytes).ok()?;
        }
        Some(path.to_string_lossy().into_owned())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn pick_itunes_artwork_url_strictly_matches_artist_and_upgrades_resolution() {
        let json = r#"{
            "resultCount": 2,
            "results": [
                {
                    "trackName": "Digital Love",
                    "artistName": "Some Tribute Band",
                    "collectionName": "Tribute Album",
                    "artworkUrl100": "https://is1-ssl.mzstatic.com/image/thumb/wrong/100x100bb.jpg"
                },
                {
                    "trackName": "Digital Love",
                    "artistName": "Daft Punk",
                    "collectionName": "Discovery",
                    "artworkUrl100": "https://is1-ssl.mzstatic.com/image/thumb/right/100x100bb.jpg"
                }
            ]
        }"#;

        let url = pick_itunes_artwork_url(json, "Digital Love", "Daft Punk", "Discovery");
        assert_eq!(
            url.as_deref(),
            Some("https://is1-ssl.mzstatic.com/image/thumb/right/300x300bb.jpg")
        );

        let none = pick_itunes_artwork_url(json, "Digital Love", "Completely Different Artist", "");
        assert!(none.is_none());

        // Regression: short candidate artist "MK" must never match "Mk.gee"
        assert!(!artists_match("Mk.gee", "MK"));
        assert!(!artists_match("Mk.gee", "Gee"));
        assert!(artists_match("Mk.gee", "Mk.gee"));
        assert!(artists_match("Mk.gee", "Mk.gee & Dijon"));
    }
}
