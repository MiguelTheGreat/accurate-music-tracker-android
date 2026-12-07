pub mod browser_guard;
pub mod normalizer;
pub mod session_engine;
pub mod stats;

pub use browser_guard::{BrowserMediaGuard, GuardDecision, MediaSourceCategory};
pub use normalizer::{AdAndPlaceholderFilter, MusicMetadataNormalizer, NormalizedTrack, UNKNOWN_ARTIST};
pub use session_engine::{
    CompletedListenSession, MediaMetadataSnapshot, NowTrackingState, PlaySessionStateMachine,
    PlaybackEvent, PlaybackStateSnapshot, PlaybackStatus, SystemTrackerClock, TrackerClock,
};
pub use stats::{
    CompletedAlbumOccurrence, DiscoveryTag, HourlyRhythm, ListeningInsightsCalculator,
    ListeningStreak, MergeResult, MilestoneProgress, MilestoneType, OverlapDeduplicator,
    RankDelta, SummaryDelta, SyncableListenEvent,
};
