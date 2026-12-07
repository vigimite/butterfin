use crate::domain::{BitrateOption, CardClickAction, IdleTimeoutOption, MediaKind};

const TICKS_PER_MS: u64 = 10_000;
const TICKS_PER_MINUTE: u64 = 600_000_000;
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
        MediaKind::Movie | MediaKind::Episode | MediaKind::Other => CardClickAction::Play,
    }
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
        assert_eq!(click_action_for(MediaKind::Movie), CardClickAction::Play);
        assert_eq!(click_action_for(MediaKind::Episode), CardClickAction::Play);
        assert_eq!(click_action_for(MediaKind::Other), CardClickAction::Play);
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
}
