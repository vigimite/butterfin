@file:OptIn(UnstableApi::class)

package dev.butterfin.app

import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.SilenceMediaSource
import dev.butterfin.app.state.DetailState
import dev.butterfin.app.state.SeriesState
import dev.butterfin.app.ui.player.PlayerController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSystemClock
import uniffi.butterfin_core.AdjacentEpisode
import uniffi.butterfin_core.AudioChannelLayout
import uniffi.butterfin_core.AudioCodec
import uniffi.butterfin_core.AudioTrack
import uniffi.butterfin_core.BitrateOption
import uniffi.butterfin_core.CardAspect
import uniffi.butterfin_core.CardBadge
import uniffi.butterfin_core.CardClickAction
import uniffi.butterfin_core.EpisodeItem
import uniffi.butterfin_core.ItemDetail
import uniffi.butterfin_core.ItemMetadata
import uniffi.butterfin_core.ItemSubtitle
import uniffi.butterfin_core.MediaBadges
import uniffi.butterfin_core.MediaCard
import uniffi.butterfin_core.MediaKind
import uniffi.butterfin_core.MediaSegment
import uniffi.butterfin_core.MediaStreamInfo
import uniffi.butterfin_core.MediaVersionOption
import uniffi.butterfin_core.PersonCredit
import uniffi.butterfin_core.PlaybackChapter
import uniffi.butterfin_core.PlaybackMode
import uniffi.butterfin_core.PlaybackPlan
import uniffi.butterfin_core.SavedAccount
import uniffi.butterfin_core.SavedServer
import uniffi.butterfin_core.SeasonSummary
import uniffi.butterfin_core.SeriesOverview
import uniffi.butterfin_core.ServerEndpointKind
import uniffi.butterfin_core.SessionSummary
import uniffi.butterfin_core.SubtitleCodec
import uniffi.butterfin_core.SubtitleDelivery
import uniffi.butterfin_core.SubtitleSelection
import uniffi.butterfin_core.SubtitleTrack
import uniffi.butterfin_core.TrickplayTrack
import uniffi.butterfin_core.VideoResolutionTier
import java.time.Duration

internal fun testSession(
    accountId: String = "srv-1:usr-1",
    serverId: String = "srv-1",
    serverUrl: String = "https://jf.local",
    localUrl: String? = "https://jf.local",
    remoteUrl: String? = null,
    activeEndpointKind: ServerEndpointKind = ServerEndpointKind.LOCAL,
    serverName: String = "Jellyfin",
    userId: String = "usr-1",
    username: String = "alice",
    avatarUrl: String? = null,
    hasPin: Boolean = false,
): SessionSummary =
    SessionSummary(
        accountId = accountId,
        serverId = serverId,
        serverUrl = serverUrl,
        localUrl = localUrl,
        remoteUrl = remoteUrl,
        activeEndpointKind = activeEndpointKind,
        serverName = serverName,
        userId = userId,
        username = username,
        avatarUrl = avatarUrl,
        hasPin = hasPin,
    )

internal fun testSavedAccount(
    accountId: String = "srv-1:usr-1",
    serverId: String = "srv-1",
    serverName: String = "Jellyfin",
    serverUrl: String = "https://jf.local",
    userId: String = "usr-1",
    username: String = "alice",
    avatarUrl: String? = null,
    isActive: Boolean = true,
    hasPin: Boolean = false,
): SavedAccount =
    SavedAccount(
        accountId = accountId,
        serverId = serverId,
        serverName = serverName,
        serverUrl = serverUrl,
        userId = userId,
        username = username,
        avatarUrl = avatarUrl,
        isActive = isActive,
        hasPin = hasPin,
    )

internal fun testSavedServer(
    serverId: String = "srv-1",
    serverName: String = "Jellyfin",
    serverUrl: String = "https://jf.local",
    localUrl: String? = "https://jf.local",
    remoteUrl: String? = null,
    activeEndpointKind: ServerEndpointKind = ServerEndpointKind.LOCAL,
): SavedServer =
    SavedServer(
        serverId = serverId,
        serverName = serverName,
        serverUrl = serverUrl,
        localUrl = localUrl,
        remoteUrl = remoteUrl,
        activeEndpointKind = activeEndpointKind,
    )

internal fun testMediaCard(
    id: String = "mov-1",
    title: String = "Movie 1",
    subtitle: ItemSubtitle? = null,
    year: UInt? = 2020u,
    runtimeMinutes: UInt? = 120u,
    communityRating: Float? = null,
    officialRating: String? = null,
    overview: String? = null,
    badge: CardBadge? = null,
    kind: MediaKind = MediaKind.MOVIE,
    aspect: CardAspect = CardAspect.POSTER,
    clickAction: CardClickAction = CardClickAction.OPEN_DETAIL,
    seriesId: String? = null,
    seriesName: String? = null,
    imageUrl: String? = null,
    backdropUrl: String? = null,
    progressFraction: Float? = null,
    canResume: Boolean = false,
    isPlayed: Boolean = false,
    isFavorite: Boolean = false,
): MediaCard =
    MediaCard(
        id = id,
        title = title,
        subtitle = subtitle,
        metadata =
            ItemMetadata(
                year = year,
                runtimeMinutes = runtimeMinutes,
                communityRating = communityRating,
                officialRating = officialRating,
            ),
        overview = overview,
        badge = badge,
        kind = kind,
        aspect = aspect,
        clickAction = clickAction,
        seriesId = seriesId,
        seriesName = seriesName,
        imageUrl = imageUrl,
        backdropUrl = backdropUrl,
        progressFraction = progressFraction,
        canResume = canResume,
        isPlayed = isPlayed,
        isFavorite = isFavorite,
    )

internal fun testEpisodeItem(
    id: String = "ep-1",
    title: String = "Pilot",
    seasonNumber: UInt? = 1u,
    episodeNumber: UInt? = 1u,
    year: UInt? = 2022u,
    runtimeMinutes: UInt? = 42u,
    overview: String? = "Opening chapter.",
    imageUrl: String? = null,
    progressFraction: Float? = null,
    resumePositionMs: ULong = 0UL,
    remainingMinutes: UInt? = null,
    canResume: Boolean = false,
    isPlayed: Boolean = false,
    isFavorite: Boolean = false,
): EpisodeItem =
    EpisodeItem(
        id = id,
        title = title,
        seasonNumber = seasonNumber,
        episodeNumber = episodeNumber,
        metadata = ItemMetadata(year = year, runtimeMinutes = runtimeMinutes, communityRating = null, officialRating = null),
        overview = overview,
        imageUrl = imageUrl,
        progressFraction = progressFraction,
        resumePositionMs = resumePositionMs,
        remainingMinutes = remainingMinutes,
        canResume = canResume,
        isPlayed = isPlayed,
        isFavorite = isFavorite,
    )

internal fun testAudioTrack(
    index: UInt = 1u,
    title: String? = "English",
    language: String? = "ENG",
    normalizedLanguage: String? = "en",
    codec: String? = "AAC",
    codecKind: AudioCodec? = AudioCodec.AAC,
    channels: UInt? = 2u,
    channelLayout: String? = "stereo",
    isDefault: Boolean = false,
): AudioTrack =
    AudioTrack(
        index = index,
        title = title,
        language = language,
        normalizedLanguage = normalizedLanguage,
        codec = codec,
        codecKind = codecKind,
        channels = channels,
        channelLayout = channelLayout,
        isDefault = isDefault,
    )

internal fun testSubtitleTrack(
    index: UInt,
    codec: String? = "SUBRIP",
    codecKind: SubtitleCodec? = SubtitleCodec.SRT,
    isText: Boolean = true,
    directPlaySupported: Boolean = true,
    delivery: SubtitleDelivery = SubtitleDelivery.EMBEDDED,
    mimeType: String? = if (delivery == SubtitleDelivery.EXTERNAL && isText) "text/x-ssa" else null,
    url: String? = if (delivery == SubtitleDelivery.EXTERNAL) "http://127.0.0.1:1/sub.${codec.orEmpty()}" else null,
    title: String? = "English",
    language: String? = "ENG",
    normalizedLanguage: String? = "en",
    isDefault: Boolean = false,
    isForced: Boolean = false,
): SubtitleTrack =
    SubtitleTrack(
        index = index,
        title = title,
        language = language,
        normalizedLanguage = normalizedLanguage,
        codec = codec,
        codecKind = codecKind,
        mimeType = mimeType,
        url = url,
        isDefault = isDefault,
        isForced = isForced,
        isText = isText,
        directPlaySupported = directPlaySupported,
        delivery = delivery,
    )

internal fun testMediaStreamInfo(
    container: String? = "MKV",
    sourceBitrateBps: UInt? = 8_000_000u,
    videoCodec: String? = "H264",
    videoWidth: UInt? = 1920u,
    videoHeight: UInt? = 1080u,
    videoFps: Float? = 24f,
    videoRange: String? = null,
    audioCodec: String? = "AAC",
    audioChannels: UInt? = 2u,
    audioLanguage: String? = "ENG",
): MediaStreamInfo =
    MediaStreamInfo(
        container = container,
        sourceBitrateBps = sourceBitrateBps,
        videoCodec = videoCodec,
        videoWidth = videoWidth,
        videoHeight = videoHeight,
        videoFps = videoFps,
        videoRange = videoRange,
        audioCodec = audioCodec,
        audioChannels = audioChannels,
        audioLanguage = audioLanguage,
    )

internal fun testPlaybackPlan(
    itemId: String = "mov-1",
    mediaSourceId: String = "src-1",
    playSessionId: String = "session-1",
    title: String = "Test Movie",
    subtitle: ItemSubtitle? = null,
    streamUrl: String = "http://127.0.0.1:1/video.mkv",
    authHeader: String = "MediaBrowser Token=\"test\"",
    mode: PlaybackMode = PlaybackMode.OnlineDirectPlay,
    resumePositionMs: ULong = 0UL,
    durationMs: ULong? = 600_000UL,
    audioTracks: List<AudioTrack> = emptyList(),
    subtitleTracks: List<SubtitleTrack> = emptyList(),
    previousEpisode: AdjacentEpisode? = null,
    nextEpisode: AdjacentEpisode? = null,
    selectedAudioIndex: UInt? = null,
    selectedSubtitle: SubtitleSelection = SubtitleSelection.Off,
    maxBitrateBps: UInt? = null,
    bitrateOptions: List<BitrateOption> = emptyList(),
    mediaVersions: List<MediaVersionOption> = emptyList(),
    mediaInfo: MediaStreamInfo = testMediaStreamInfo(),
    trickplay: TrickplayTrack? = null,
    chapters: List<PlaybackChapter> = emptyList(),
    segments: List<MediaSegment> = emptyList(),
    artworkUrl: String? = null,
    mediaKind: MediaKind? = null,
    seriesId: String? = null,
): PlaybackPlan =
    PlaybackPlan(
        itemId = itemId,
        mediaSourceId = mediaSourceId,
        playSessionId = playSessionId,
        title = title,
        subtitle = subtitle,
        streamUrl = streamUrl,
        authHeader = authHeader,
        mode = mode,
        resumePositionMs = resumePositionMs,
        durationMs = durationMs,
        audioTracks = audioTracks,
        subtitleTracks = subtitleTracks,
        previousEpisode = previousEpisode,
        nextEpisode = nextEpisode,
        selectedAudioIndex = selectedAudioIndex,
        selectedSubtitle = selectedSubtitle,
        maxBitrateBps = maxBitrateBps,
        bitrateOptions = bitrateOptions,
        mediaVersions = mediaVersions,
        mediaInfo = mediaInfo,
        trickplay = trickplay,
        chapters = chapters,
        segments = segments,
        artworkUrl = artworkUrl,
        mediaKind = mediaKind,
        seriesId = seriesId,
    )

internal fun testMediaVersions(): List<MediaVersionOption> =
    listOf(
        MediaVersionOption(
            id = "src-4k",
            name = "Arrival - 4K HDR",
            resolution = VideoResolutionTier.Uhd4k,
            videoRange = "HDR10",
            videoCodec = "HEVC",
            container = "MKV",
            bitrateBps = 24_500_000u,
        ),
        MediaVersionOption(
            id = "src-1080p",
            name = "Arrival - 1080p SDR",
            resolution = VideoResolutionTier.Hd1080p,
            videoRange = null,
            videoCodec = "H264",
            container = "MP4",
            bitrateBps = 8_000_000u,
        ),
    )

internal fun testDetailState(
    itemId: String = "mov-1",
    title: String = "Arrival",
    mediaVersions: List<MediaVersionOption> = emptyList(),
    similar: List<MediaCard> = emptyList(),
    extras: List<MediaCard> = emptyList(),
    localTrailerId: String? = null,
): DetailState =
    DetailState(
        itemId = itemId,
        detail =
            ItemDetail(
                id = itemId,
                title = title,
                subtitle = null,
                metadata = ItemMetadata(year = 2016u, runtimeMinutes = 116u, communityRating = 7.9f, officialRating = "PG-13"),
                overview = "A linguist works with the military to communicate with alien lifeforms.",
                tagline = "Why are they here?",
                genres = listOf("Sci-Fi", "Drama"),
                directors = listOf("Denis Villeneuve"),
                writers = listOf("Eric Heisserer"),
                cast =
                    listOf(
                        PersonCredit(id = "act-1", name = "Amy Adams", role = "Louise Banks", imageUrl = null, initials = "AA"),
                        PersonCredit(id = "act-2", name = "Jeremy Renner", role = "Ian Donnelly", imageUrl = null, initials = "JR"),
                    ),
                mediaBadges =
                    MediaBadges(
                        resolution = VideoResolutionTier.Uhd4k,
                        videoRange = "HDR10",
                        audioCodec = "EAC3",
                        audioChannels = AudioChannelLayout.Surround51,
                        hasSubtitles = true,
                    ),
                mediaVersions = mediaVersions,
                kind = MediaKind.MOVIE,
                backdropUrl = null,
                posterUrl = "http://127.0.0.1:1/poster.jpg",
                seriesId = null,
                seriesName = null,
                progressFraction = null,
                canStartOver = false,
                isPlayed = false,
                isFavorite = false,
                resumePositionMs = 0UL,
                similar = similar,
                extras = extras,
                localTrailerId = localTrailerId,
            ),
    )

internal fun testSeriesState(): SeriesState =
    SeriesState(
        seriesId = "series-1",
        overview =
            SeriesOverview(
                id = "series-1",
                title = "Andor",
                metadata = ItemMetadata(year = 2022u, runtimeMinutes = null, communityRating = 8.4f, officialRating = "TV-14"),
                overview = "Rebellion takes shape.",
                backdropUrl = null,
                seasons =
                    listOf(
                        SeasonSummary(id = "season-1", name = "Season 1", indexNumber = 1u, episodeCount = 2u),
                        SeasonSummary(id = "season-2", name = "Season 2", indexNumber = 2u, episodeCount = 2u),
                    ),
                selectedSeasonId = "season-1",
                focusEpisodeId = "ep-1",
                episodes =
                    listOf(
                        testEpisodeItem(id = "ep-1", title = "Pilot", episodeNumber = 1u, runtimeMinutes = 42u),
                        testEpisodeItem(
                            id = "ep-2",
                            title = "Second Chapter",
                            episodeNumber = 2u,
                            runtimeMinutes = 40u,
                            overview = "Follow-up chapter.",
                        ),
                    ),
            ),
    )

internal fun prepareReadyPlayingMedia(
    controller: PlayerController,
    durationMs: Long,
    positionMs: Long,
) {
    controller.player.setMediaSource(SilenceMediaSource(durationMs * 1_000L), positionMs)
    controller.player.playWhenReady = true
    controller.player.prepare()
    waitUntilPlaying(controller)
}

internal fun preparePausedMedia(
    controller: PlayerController,
    durationMs: Long,
    positionMs: Long,
) {
    controller.player.playWhenReady = false
    controller.player.setMediaSource(SilenceMediaSource(durationMs * 1_000L), positionMs)
    controller.player.prepare()
    shadowOf(Looper.getMainLooper()).idle()
}

internal fun playToEnd(
    controller: PlayerController,
    durationMs: Long,
    startPositionMs: Long,
) {
    controller.player.setMediaSource(SilenceMediaSource(durationMs * 1_000L), startPositionMs)
    controller.player.playWhenReady = true
    controller.player.prepare()
    waitUntilEnded(controller)
}

internal fun waitUntilPlaying(controller: PlayerController) {
    val deadline = System.nanoTime() + Duration.ofSeconds(3).toNanos()
    while (!(controller.player.isPlaying && controller.hudState.isPlaying) && System.nanoTime() < deadline) {
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(5L)
    }
    assertTrue(controller.player.isPlaying)
    assertTrue(controller.hudState.isPlaying)
}

internal fun waitUntilPaused(controller: PlayerController) {
    val deadline = System.nanoTime() + Duration.ofSeconds(3).toNanos()
    while ((controller.player.isPlaying || controller.hudState.isPlaying) && System.nanoTime() < deadline) {
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(5L)
    }
    assertFalse(controller.player.isPlaying)
    assertFalse(controller.hudState.isPlaying)
}

internal fun waitUntilEnded(controller: PlayerController) {
    val playbackLooper = controller.player.playbackLooper
    val deadline = System.nanoTime() + Duration.ofSeconds(3).toNanos()
    while (controller.player.playbackState != Player.STATE_ENDED && System.nanoTime() < deadline) {
        shadowOf(playbackLooper).idle()
        shadowOf(Looper.getMainLooper()).idle()
        if (controller.player.playbackState == Player.STATE_ENDED) break
        ShadowSystemClock.advanceBy(Duration.ofMillis(25L))
        Thread.sleep(1L)
    }
    shadowOf(Looper.getMainLooper()).idle()
    assertEquals(Player.STATE_ENDED, controller.player.playbackState)
}

internal fun videoTracksGroup(
    id: String = "0",
    mimeType: String = MimeTypes.VIDEO_H265,
    selected: Boolean = true,
): Tracks.Group =
    Tracks.Group(
        TrackGroup(
            id,
            Format
                .Builder()
                .setId(id)
                .setSampleMimeType(mimeType)
                .build(),
        ),
        false,
        intArrayOf(C.FORMAT_HANDLED),
        booleanArrayOf(selected),
    )

internal fun audioTracksGroup(
    groupId: String,
    vararg formats: Format,
    support: IntArray = IntArray(formats.size) { C.FORMAT_HANDLED },
    selected: BooleanArray = BooleanArray(formats.size),
): Tracks.Group = Tracks.Group(TrackGroup(groupId, *formats), false, support, selected)

internal fun textTracksGroup(
    id: String,
    mimeType: String,
    language: String? = null,
    selected: Boolean = false,
    support: Int = C.FORMAT_HANDLED,
    codecs: String? = null,
    groupId: String = id,
): Tracks.Group =
    Tracks.Group(
        TrackGroup(
            groupId,
            Format
                .Builder()
                .setId(id)
                .setSampleMimeType(mimeType)
                .apply {
                    if (language != null) setLanguage(language)
                    if (codecs != null) setCodecs(codecs)
                }.build(),
        ),
        false,
        intArrayOf(support),
        booleanArrayOf(selected),
    )

internal fun tracksOf(vararg groups: Tracks.Group): Tracks = Tracks(groups.toList())
