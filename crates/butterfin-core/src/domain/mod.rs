mod error;
mod local_store;
mod media_server;
mod model;
pub(crate) mod pin;
pub(crate) mod presentation;

pub use error::ButterfinError;
pub(crate) use local_store::LocalStore;
pub(crate) use media_server::MediaServer;
pub use model::{
    AccentPalette, AdjacentEpisode, AppSettings, AudioChannelLayout, AudioCodec,
    AudioCodecPreference, AudioNormalizationMode, AudioTrack, BitrateOption, CardAspect, CardBadge,
    CardClickAction, CriticRating, DateFormatPreference, DiscoveredServer, DisplayProfile,
    EpisodeItem, FavoritesFeed, HdrCapabilities, HomeFeed, HomeLayoutPreferences,
    HomeSectionConfig, HomeSectionId, IdleBackdropItem, IdleTimeoutOption, ItemDetail,
    ItemMetadata, ItemSubtitle, LanguageOption, LanguagePreferences, LibraryFilterOptions,
    LibraryFilters, LibraryKind, LibraryPage, LibraryPageRequest, LibraryScanStatus, LibrarySortBy,
    LibrarySummary, LibraryViewPreferences, MatchFrameRateMode, MediaBadges, MediaCard, MediaKind,
    MediaRail, MediaSegment, MediaSegmentKind, MediaStreamInfo, MediaVersionOption, PersonCredit,
    PlayMethod, PlaybackChapter, PlaybackEvent, PlaybackOptions, PlaybackPlan, PublicUser,
    QuickConnectAuthorizeOutcome, QuickConnectSession, QuickConnectStatus, RailKind,
    RemoteGeneralCommand, RemoteNowPlaying, RemotePlaystateCommand, RemoteSession,
    RemoteSubtitleResult, SavedAccount, SavedServer, SearchScope, SeasonSummary, SegmentSkipMode,
    SegmentSkipPreferences, SeriesOverview, SeriesSubtitlePreference, SeriesTrackPreference,
    ServerConnectionInfo, ServerEndpointKind, ServerInfo, ServerPushEvent, SessionSummary,
    SortOrder, StartupBehavior, SubtitleBackground, SubtitleCodec, SubtitleColor, SubtitleDelivery,
    SubtitleEdge, SubtitleMode, SubtitlePosition, SubtitleSelection, SubtitleSize, SubtitleStyle,
    SubtitleTrack, TimeFormatPreference, TrickplayTrack, VideoCodec, VideoCodecPreference,
    VideoResolutionTier, WatchStatusFilter,
};
pub(crate) use model::{
    ActiveSession, DeviceIdentity, GenreQuery, ImageWidths, ItemId, LibraryQuery, PlaybackReport,
    PlaybackRequest, RemoteSubtitleQuery, SearchQuery, SearchTarget, ServerEndpoints, ServerUrl,
    classify_endpoint_kind, normalize_language_code, normalize_quick_connect_code,
    parse_remote_subtitle_id, resolve_endpoint_kind, rewrite_url_base,
};
pub(crate) use pin::StoredAccountPin;
