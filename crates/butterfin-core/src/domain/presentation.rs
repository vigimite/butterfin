use crate::domain::{
    BitrateOption, CardClickAction, DownloadCompatibilityWarning, DownloadQuality,
    DownloadQualityOption, IdleTimeoutOption, MediaKind,
};

const TICKS_PER_MS: u64 = 10_000;
const TICKS_PER_MINUTE: u64 = 600_000_000;
pub(crate) const DEFAULT_DOWNLOAD_MIN_FREE_BYTES: u64 = 500 * 1024 * 1024;
pub(crate) const DEFAULT_SEEK_BACK_SECONDS: u32 = 10;
pub(crate) const DEFAULT_SEEK_FORWARD_SECONDS: u32 = 30;
pub(crate) const MIN_SEEK_INTERVAL_SECONDS: u32 = 5;
pub(crate) const MAX_SEEK_INTERVAL_SECONDS: u32 = 120;
pub(crate) const DEFAULT_IDLE_TIMEOUT_MINUTES: u32 = 5;
pub(crate) const MIN_IDLE_TIMEOUT_MINUTES: u32 = 1;
pub(crate) const MAX_IDLE_TIMEOUT_MINUTES: u32 = 60;
pub(crate) const MAX_IDLE_BACKDROPS: u32 = 50;
pub(crate) const AUDIO_OFFSET_MIN_MS: i32 = -5_000;
pub(crate) const AUDIO_OFFSET_MAX_MS: i32 = 5_000;
pub(crate) const AUDIO_OFFSET_STEP_MS: i32 = 25;

const _: () = {
    assert!(AUDIO_OFFSET_STEP_MS > 0);
    assert!(AUDIO_OFFSET_MIN_MS < AUDIO_OFFSET_MAX_MS);
    assert!(AUDIO_OFFSET_MIN_MS % AUDIO_OFFSET_STEP_MS == 0);
    assert!(AUDIO_OFFSET_MAX_MS % AUDIO_OFFSET_STEP_MS == 0);
};
const SEEK_INTERVAL_PRESETS: [u32; 7] = [5, 10, 15, 20, 30, 45, 60];
const IDLE_TIMEOUT_PRESETS: [Option<u32>; 5] = [None, Some(2), Some(5), Some(10), Some(15)];
const BITRATE_PRESETS_BPS: [u32; 7] = [
    20_000_000, 10_000_000, 6_000_000, 4_000_000, 3_000_000, 2_000_000, 1_000_000,
];

pub(crate) fn is_valid_seek_interval(seconds: u32) -> bool {
    (MIN_SEEK_INTERVAL_SECONDS..=MAX_SEEK_INTERVAL_SECONDS).contains(&seconds)
}

pub(crate) fn seek_interval_presets() -> Vec<u32> {
    SEEK_INTERVAL_PRESETS.to_vec()
}

pub(crate) fn is_valid_idle_timeout_minutes(minutes: u32) -> bool {
    (MIN_IDLE_TIMEOUT_MINUTES..=MAX_IDLE_TIMEOUT_MINUTES).contains(&minutes)
}

pub(crate) fn is_valid_audio_offset_ms(offset_ms: i32) -> bool {
    (AUDIO_OFFSET_MIN_MS..=AUDIO_OFFSET_MAX_MS).contains(&offset_ms)
}

pub(crate) fn idle_timeout_presets() -> Vec<IdleTimeoutOption> {
    IDLE_TIMEOUT_PRESETS
        .into_iter()
        .map(|minutes| IdleTimeoutOption { minutes })
        .collect()
}

pub(crate) fn default_bitrate_options() -> Vec<BitrateOption> {
    bitrate_options_for(None, None)
}

pub(crate) fn bitrate_options_for(
    source_bitrate_bps: Option<u32>,
    active_cap_bps: Option<u32>,
) -> Vec<BitrateOption> {
    let source_bps = source_bitrate_bps.filter(|&b| b > 0);
    let mut caps: Vec<u32> = BITRATE_PRESETS_BPS
        .into_iter()
        .filter(|&bps| source_bps.is_none_or(|src| bps < src))
        .collect();

    if let Some(active) = active_cap_bps.filter(|&b| b > 0)
        && !caps.contains(&active)
    {
        caps.push(active);
        caps.sort_unstable_by(|a, b| b.cmp(a));
    }

    std::iter::once(None)
        .chain(caps.into_iter().map(Some))
        .map(|max_bitrate_bps| BitrateOption { max_bitrate_bps })
        .collect()
}

pub(crate) fn ticks_to_ms(ticks: u64) -> u64 {
    ticks / TICKS_PER_MS
}

pub(crate) fn ms_to_ticks(ms: u64) -> u64 {
    ms.saturating_mul(TICKS_PER_MS)
}

pub(crate) fn duration_minutes(ticks: Option<u64>) -> Option<u32> {
    let ticks = ticks.filter(|&t| t > 0)?;
    let minutes = (ticks.saturating_add(TICKS_PER_MINUTE / 2)) / TICKS_PER_MINUTE;
    let minutes = minutes.max(1);
    Some(u32::try_from(minutes).unwrap_or(u32::MAX))
}

pub(crate) fn remaining_minutes(
    position_ticks: Option<u64>,
    runtime_ticks: Option<u64>,
) -> Option<u32> {
    let position = position_ticks?;
    let runtime = runtime_ticks?;
    if position == 0 || runtime == 0 || position >= runtime {
        return None;
    }

    duration_minutes(Some(runtime - position))
}

pub(crate) fn progress_fraction(
    played_percentage: Option<f64>,
    position_ticks: Option<u64>,
    runtime_ticks: Option<u64>,
) -> Option<f32> {
    if let Some(pct) = played_percentage
        && pct.is_finite()
        && pct > 0.0
    {
        return Some(((pct / 100.0) as f32).clamp(0.0, 1.0));
    }

    let position = position_ticks?;
    let runtime = runtime_ticks?;
    if position == 0 || runtime == 0 {
        return None;
    }

    Some(((position as f64 / runtime as f64) as f32).clamp(0.0, 1.0))
}

pub(crate) fn click_action_for(kind: MediaKind) -> CardClickAction {
    match kind {
        MediaKind::Series | MediaKind::Season => CardClickAction::OpenSeries,
        MediaKind::Collection => CardClickAction::OpenCollection,
        MediaKind::Movie | MediaKind::Episode | MediaKind::Other => CardClickAction::OpenDetail,
    }
}

pub(crate) fn estimate_download_bytes(
    quality: DownloadQuality,
    source_size_bytes: Option<u64>,
    source_bitrate_bps: Option<u32>,
    duration_ms: Option<u64>,
) -> (Option<u64>, bool) {
    let exact_source_size = source_size_bytes.filter(|&size| size > 0);
    let duration_ms = duration_ms.filter(|&ms| ms > 0);
    let source_bitrate_bps = source_bitrate_bps.filter(|&bps| bps > 0);

    match quality {
        DownloadQuality::Original => {
            if let Some(size) = exact_source_size {
                return (Some(size), true);
            }
            let estimated = source_bitrate_bps.zip(duration_ms).map(|(bps, ms)| {
                let bytes = u128::from(bps).saturating_mul(u128::from(ms)) / 8_000;
                u64::try_from(bytes).unwrap_or(u64::MAX).max(1)
            });
            (estimated, false)
        }
        DownloadQuality::High1080p
        | DownloadQuality::Balanced720p
        | DownloadQuality::Compact720p
        | DownloadQuality::DataSaver480p => {
            let estimated = quality
                .target_total_bitrate_bps()
                .zip(duration_ms)
                .map(|(bps, ms)| {
                    let raw_bytes = u128::from(bps).saturating_mul(u128::from(ms)) / 8_000;
                    let clamped = u64::try_from(raw_bytes).unwrap_or(u64::MAX).max(1);
                    exact_source_size.map_or(clamped, |src| clamped.min(src))
                });
            (estimated, false)
        }
    }
}

const TRANSCODE_MIN_SAVINGS_PERCENT: u64 = 85;

pub(crate) fn transcoded_preset_useful(
    quality: DownloadQuality,
    source_size_bytes: Option<u64>,
    source_bitrate_bps: Option<u32>,
    duration_ms: Option<u64>,
    has_original_warning: bool,
) -> bool {
    let Some(target) = quality.target_total_bitrate_bps() else {
        return true;
    };
    if has_original_warning {
        return true;
    }
    if let (Some(src_size), Some(ms)) = (
        source_size_bytes.filter(|&size| size > 0),
        duration_ms.filter(|&dur| dur > 0),
    ) {
        let raw_bytes = u128::from(target).saturating_mul(u128::from(ms)) / 8_000;
        let src_u128 = u128::from(src_size);
        return raw_bytes.saturating_mul(100)
            < src_u128.saturating_mul(u128::from(TRANSCODE_MIN_SAVINGS_PERCENT));
    }
    let Some(src) = source_bitrate_bps.filter(|&bps| bps > 0) else {
        return true;
    };
    u64::from(target).saturating_mul(100)
        < u64::from(src).saturating_mul(TRANSCODE_MIN_SAVINGS_PERCENT)
}

pub(crate) fn download_quality_options(
    source_size_bytes: Option<u64>,
    source_bitrate_bps: Option<u32>,
    duration_ms: Option<u64>,
    original_warning: Option<DownloadCompatibilityWarning>,
) -> Vec<DownloadQualityOption> {
    let has_warning = original_warning.is_some();
    let mut options = Vec::with_capacity(DownloadQuality::ALL.len());

    for quality in DownloadQuality::ALL {
        if quality != DownloadQuality::Original
            && !transcoded_preset_useful(
                quality,
                source_size_bytes,
                source_bitrate_bps,
                duration_ms,
                has_warning,
            )
        {
            continue;
        }
        let (estimated_bytes, is_exact_size) =
            estimate_download_bytes(quality, source_size_bytes, source_bitrate_bps, duration_ms);
        options.push(DownloadQualityOption {
            quality,
            estimated_bytes,
            is_exact_size,
            compatibility_warning: if quality == DownloadQuality::Original {
                original_warning
            } else {
                None
            },
        });
    }

    options
}

pub(crate) fn recommended_download_quality(
    preferred: DownloadQuality,
    options: &[DownloadQualityOption],
) -> DownloadQuality {
    if options
        .iter()
        .any(|opt| opt.quality == preferred && opt.compatibility_warning.is_none())
    {
        return preferred;
    }
    if options
        .iter()
        .any(|opt| opt.quality == DownloadQuality::Original && opt.compatibility_warning.is_none())
    {
        return DownloadQuality::Original;
    }
    if let Some(target_bps) = preferred.target_video_bitrate_bps()
        && let Some(fallback) = options
            .iter()
            .filter(|opt| opt.compatibility_warning.is_none())
            .filter_map(|opt| {
                opt.quality
                    .target_video_bitrate_bps()
                    .map(|bps| (bps, opt.quality))
            })
            .filter(|(bps, _)| *bps <= target_bps)
            .max_by_key(|(bps, _)| *bps)
            .map(|(_, quality)| quality)
    {
        return fallback;
    }
    options
        .iter()
        .find(|opt| opt.compatibility_warning.is_none())
        .or_else(|| options.first())
        .map_or(DownloadQuality::Original, |opt| opt.quality)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn converts_between_ticks_and_milliseconds() {
        assert_eq!(ticks_to_ms(0), 0);
        assert_eq!(ticks_to_ms(120_000 * TICKS_PER_MS), 120_000);
        assert_eq!(ms_to_ticks(0), 0);
        assert_eq!(ms_to_ticks(12_000), 120_000_000);
        assert_eq!(ms_to_ticks(u64::MAX), u64::MAX);
    }

    #[test]
    fn computes_duration_minutes_with_rounding() {
        assert_eq!(duration_minutes(None), None);
        assert_eq!(duration_minutes(Some(0)), None);
        assert_eq!(duration_minutes(Some(100_000_000)), Some(1));
        assert_eq!(duration_minutes(Some(155 * TICKS_PER_MINUTE)), Some(155));
        assert_eq!(duration_minutes(Some(28_000_000_000)), Some(47));
    }

    #[test]
    fn computes_remaining_minutes_only_when_partially_watched() {
        let one_hour = 60 * TICKS_PER_MINUTE;
        let eighteen_min = 18 * TICKS_PER_MINUTE;
        assert_eq!(
            remaining_minutes(Some(eighteen_min), Some(one_hour)),
            Some(42)
        );
        assert_eq!(
            remaining_minutes(Some(10 * TICKS_PER_MINUTE), Some(135 * TICKS_PER_MINUTE)),
            Some(125)
        );
        assert_eq!(remaining_minutes(Some(0), Some(one_hour)), None);
        assert_eq!(remaining_minutes(Some(one_hour), Some(one_hour)), None);
        assert_eq!(remaining_minutes(Some(one_hour + 1), Some(one_hour)), None);
        assert_eq!(remaining_minutes(None, Some(one_hour)), None);
    }

    #[test]
    fn computes_clamped_progress_fraction() {
        assert_eq!(progress_fraction(Some(42.0), None, None), Some(0.42));
        assert_eq!(progress_fraction(Some(120.0), None, None), Some(1.0));
        assert_eq!(
            progress_fraction(None, Some(14_000_000_000), Some(28_000_000_000)),
            Some(0.5)
        );
        assert_eq!(
            progress_fraction(Some(0.0), Some(14_000_000_000), Some(28_000_000_000)),
            Some(0.5)
        );
        assert_eq!(progress_fraction(None, Some(0), Some(28_000_000_000)), None);
        assert_eq!(progress_fraction(None, Some(100), Some(0)), None);
        assert_eq!(progress_fraction(None, None, None), None);
    }

    #[test]
    fn maps_click_actions() {
        assert_eq!(
            click_action_for(MediaKind::Series),
            CardClickAction::OpenSeries
        );
        assert_eq!(
            click_action_for(MediaKind::Season),
            CardClickAction::OpenSeries
        );
        assert_eq!(
            click_action_for(MediaKind::Collection),
            CardClickAction::OpenCollection
        );
        assert_eq!(
            click_action_for(MediaKind::Movie),
            CardClickAction::OpenDetail
        );
        assert_eq!(
            click_action_for(MediaKind::Episode),
            CardClickAction::OpenDetail
        );
        assert_eq!(
            click_action_for(MediaKind::Other),
            CardClickAction::OpenDetail
        );
    }

    #[test]
    fn filters_bitrate_options_by_source_and_preserves_active_cap() {
        let opts = |caps: &[Option<u32>]| -> Vec<BitrateOption> {
            caps.iter()
                .map(|&max_bitrate_bps| BitrateOption { max_bitrate_bps })
                .collect()
        };

        assert_eq!(
            bitrate_options_for(Some(15_000_000), None),
            opts(&[
                None,
                Some(10_000_000),
                Some(6_000_000),
                Some(4_000_000),
                Some(3_000_000),
                Some(2_000_000),
                Some(1_000_000),
            ])
        );
        assert_eq!(
            bitrate_options_for(Some(10_000_000), None),
            opts(&[
                None,
                Some(6_000_000),
                Some(4_000_000),
                Some(3_000_000),
                Some(2_000_000),
                Some(1_000_000),
            ])
        );
        assert_eq!(
            bitrate_options_for(Some(15_000_000), Some(8_000_000)),
            opts(&[
                None,
                Some(10_000_000),
                Some(8_000_000),
                Some(6_000_000),
                Some(4_000_000),
                Some(3_000_000),
                Some(2_000_000),
                Some(1_000_000),
            ])
        );
        assert_eq!(
            bitrate_options_for(Some(15_000_000), Some(20_000_000)),
            opts(&[
                None,
                Some(20_000_000),
                Some(10_000_000),
                Some(6_000_000),
                Some(4_000_000),
                Some(3_000_000),
                Some(2_000_000),
                Some(1_000_000),
            ])
        );
        assert_eq!(bitrate_options_for(Some(1_000_000), None), opts(&[None]));
        assert_eq!(
            bitrate_options_for(Some(0), None),
            default_bitrate_options()
        );
        assert_eq!(bitrate_options_for(None, None), default_bitrate_options());
    }

    #[test]
    fn builds_default_bitrate_option_ladder() {
        assert_eq!(
            default_bitrate_options(),
            vec![
                BitrateOption {
                    max_bitrate_bps: None,
                },
                BitrateOption {
                    max_bitrate_bps: Some(20_000_000),
                },
                BitrateOption {
                    max_bitrate_bps: Some(10_000_000),
                },
                BitrateOption {
                    max_bitrate_bps: Some(6_000_000),
                },
                BitrateOption {
                    max_bitrate_bps: Some(4_000_000),
                },
                BitrateOption {
                    max_bitrate_bps: Some(3_000_000),
                },
                BitrateOption {
                    max_bitrate_bps: Some(2_000_000),
                },
                BitrateOption {
                    max_bitrate_bps: Some(1_000_000),
                },
            ]
        );
    }

    #[test]
    fn validates_seek_interval_bounds_and_presets() {
        assert!(!is_valid_seek_interval(0));
        assert!(!is_valid_seek_interval(4));
        assert!(is_valid_seek_interval(5));
        assert!(is_valid_seek_interval(DEFAULT_SEEK_BACK_SECONDS));
        assert!(is_valid_seek_interval(DEFAULT_SEEK_FORWARD_SECONDS));
        assert!(is_valid_seek_interval(120));
        assert!(!is_valid_seek_interval(121));

        let presets = seek_interval_presets();
        assert_eq!(presets, vec![5, 10, 15, 20, 30, 45, 60]);
        assert!(presets.into_iter().all(is_valid_seek_interval));
    }

    #[test]
    fn validates_idle_timeout_bounds_and_presets() {
        assert!(!is_valid_idle_timeout_minutes(0));
        assert!(is_valid_idle_timeout_minutes(1));
        assert!(is_valid_idle_timeout_minutes(DEFAULT_IDLE_TIMEOUT_MINUTES));
        assert!(is_valid_idle_timeout_minutes(60));
        assert!(!is_valid_idle_timeout_minutes(61));

        let presets = idle_timeout_presets();
        assert_eq!(
            presets,
            vec![
                IdleTimeoutOption { minutes: None },
                IdleTimeoutOption { minutes: Some(2) },
                IdleTimeoutOption { minutes: Some(5) },
                IdleTimeoutOption { minutes: Some(10) },
                IdleTimeoutOption { minutes: Some(15) },
            ]
        );
        assert!(
            presets
                .into_iter()
                .filter_map(|opt| opt.minutes)
                .all(is_valid_idle_timeout_minutes)
        );
    }

    #[test]
    fn validates_audio_offset_bounds() {
        assert!(!is_valid_audio_offset_ms(AUDIO_OFFSET_MIN_MS - 1));
        assert!(is_valid_audio_offset_ms(AUDIO_OFFSET_MIN_MS));
        assert!(is_valid_audio_offset_ms(-AUDIO_OFFSET_STEP_MS));
        assert!(is_valid_audio_offset_ms(0));
        assert!(is_valid_audio_offset_ms(13));
        assert!(is_valid_audio_offset_ms(AUDIO_OFFSET_STEP_MS));
        assert!(is_valid_audio_offset_ms(AUDIO_OFFSET_MAX_MS));
        assert!(!is_valid_audio_offset_ms(AUDIO_OFFSET_MAX_MS + 1));
    }

    #[test]
    fn estimates_download_sizes_filters_by_source_bitrate_and_picks_recommended_quality() {
        let one_hour_ms = 3_600_000;
        let remux_size = 20_000_000_000;
        let options = download_quality_options(
            Some(remux_size),
            Some(45_000_000),
            Some(one_hour_ms),
            Some(DownloadCompatibilityWarning::UnsupportedAudio),
        );
        assert_eq!(options.len(), 5);
        assert_eq!(options[0].quality, DownloadQuality::Original);
        assert_eq!(options[0].estimated_bytes, Some(remux_size));
        assert!(options[0].is_exact_size);
        assert_eq!(
            options[0].compatibility_warning,
            Some(DownloadCompatibilityWarning::UnsupportedAudio)
        );
        assert_eq!(options[2].quality, DownloadQuality::Balanced720p);
        assert_eq!(options[2].estimated_bytes, Some(1_886_400_000));
        assert!(!options[2].is_exact_size);
        assert_eq!(options[2].compatibility_warning, None);
        assert_eq!(
            recommended_download_quality(DownloadQuality::Balanced720p, &options),
            DownloadQuality::Balanced720p
        );

        let small_source = download_quality_options(
            Some(1_350_000_000),
            Some(3_000_000),
            Some(one_hour_ms),
            None,
        );
        let tiers: Vec<DownloadQuality> = small_source.iter().map(|opt| opt.quality).collect();
        assert_eq!(
            tiers,
            vec![
                DownloadQuality::Original,
                DownloadQuality::Compact720p,
                DownloadQuality::DataSaver480p,
            ]
        );
        assert_eq!(
            recommended_download_quality(DownloadQuality::Balanced720p, &small_source),
            DownloadQuality::Original
        );
        let warned_small_source = download_quality_options(
            Some(1_350_000_000),
            Some(3_000_000),
            Some(one_hour_ms),
            Some(DownloadCompatibilityWarning::UnsupportedAudio),
        );
        assert_eq!(warned_small_source.len(), 5);
        assert_eq!(
            recommended_download_quality(DownloadQuality::Balanced720p, &warned_small_source),
            DownloadQuality::Balanced720p
        );
        let inflated_header_source =
            download_quality_options(Some(300_000_000), Some(3_000_000), Some(1_156_000), None);
        let inflated_tiers: Vec<DownloadQuality> = inflated_header_source
            .iter()
            .map(|opt| opt.quality)
            .collect();
        assert_eq!(
            inflated_tiers,
            vec![DownloadQuality::Original, DownloadQuality::DataSaver480p]
        );

        let (fallback_bytes, is_exact) = estimate_download_bytes(
            DownloadQuality::Original,
            None,
            Some(8_000_000),
            Some(1_000_000),
        );
        assert_eq!(fallback_bytes, Some(1_000_000_000));
        assert!(!is_exact);
    }
}
