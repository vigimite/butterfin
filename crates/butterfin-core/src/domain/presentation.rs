use crate::domain::{CardClickAction, MediaKind, PlayMethod};

const TICKS_PER_MS: u64 = 10_000;
const TICKS_PER_MINUTE: u64 = 600_000_000;

pub(crate) fn ticks_to_ms(ticks: u64) -> u64 {
    ticks / TICKS_PER_MS
}

pub(crate) fn ms_to_ticks(ms: u64) -> u64 {
    ms.saturating_mul(TICKS_PER_MS)
}

pub(crate) fn format_duration_minutes(ticks: Option<u64>) -> Option<u32> {
    let ticks = ticks.filter(|&t| t > 0)?;
    let minutes = (ticks.saturating_add(TICKS_PER_MINUTE / 2)) / TICKS_PER_MINUTE;
    let minutes = minutes.max(1);
    Some(u32::try_from(minutes).unwrap_or(u32::MAX))
}

pub(crate) fn format_meta_line(
    year: Option<u32>,
    runtime_min: Option<u32>,
    community_rating: Option<f32>,
    official_rating: Option<&str>,
) -> Option<String> {
    let mut parts = Vec::with_capacity(4);

    if let Some(y) = year.filter(|&y| y > 0) {
        parts.push(y.to_string());
    }
    if let Some(m) = runtime_min.filter(|&m| m > 0) {
        parts.push(format_minutes_human(m));
    }
    if let Some(r) = community_rating.filter(|r| r.is_finite() && *r > 0.0) {
        parts.push(format!("★ {r:.1}"));
    }
    if let Some(rating) = official_rating.map(str::trim).filter(|s| !s.is_empty()) {
        parts.push(rating.to_string());
    }

    if parts.is_empty() {
        None
    } else {
        Some(parts.join(" · "))
    }
}

pub(crate) fn format_remaining_badge(
    position_ticks: Option<u64>,
    runtime_ticks: Option<u64>,
) -> Option<String> {
    let position = position_ticks?;
    let runtime = runtime_ticks?;
    if position == 0 || runtime == 0 || position >= runtime {
        return None;
    }

    let remaining_min = format_duration_minutes(Some(runtime - position))?;
    Some(format!("{} left", format_minutes_human(remaining_min)))
}

pub(crate) fn format_resume_action(resume_position_ms: u64) -> String {
    if resume_position_ms == 0 {
        return "Play".into();
    }

    let total_secs = resume_position_ms / 1_000;
    let hours = total_secs / 3_600;
    let minutes = (total_secs % 3_600) / 60;
    let seconds = total_secs % 60;

    if hours > 0 {
        format!("Resume {hours}:{minutes:02}:{seconds:02}")
    } else {
        format!("Resume {minutes}:{seconds:02}")
    }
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
        MediaKind::Series => CardClickAction::OpenSeries,
        MediaKind::Movie | MediaKind::Episode | MediaKind::Other => CardClickAction::Play,
    }
}

pub(crate) fn play_method_label(method: PlayMethod) -> String {
    match method {
        PlayMethod::DirectPlay => "Direct Play".into(),
        PlayMethod::Transcode => "Transcode (HLS)".into(),
    }
}

pub(crate) fn format_episode_label(season: Option<u32>, episode: Option<u32>) -> String {
    match (season, episode) {
        (Some(s), Some(e)) => format!("S{s} E{e}"),
        (None, Some(e)) => format!("E{e}"),
        (Some(s), None) => format!("S{s}"),
        (None, None) => "Episode".into(),
    }
}

fn format_minutes_human(minutes: u32) -> String {
    if minutes >= 60 {
        let hours = minutes / 60;
        let rem = minutes % 60;
        if rem == 0 {
            format!("{hours}h")
        } else {
            format!("{hours}h {rem}m")
        }
    } else {
        format!("{minutes}m")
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
    fn formats_duration_minutes_with_rounding() {
        assert_eq!(format_duration_minutes(None), None);
        assert_eq!(format_duration_minutes(Some(0)), None);
        assert_eq!(format_duration_minutes(Some(100_000_000)), Some(1));
        assert_eq!(
            format_duration_minutes(Some(155 * TICKS_PER_MINUTE)),
            Some(155)
        );
        assert_eq!(
            format_duration_minutes(Some(28_000_000_000)),
            Some(47)
        );
    }

    #[test]
    fn formats_meta_line_for_full_and_partial_fields() {
        assert_eq!(
            format_meta_line(Some(2021), Some(155), Some(8.0), Some("PG-13")).as_deref(),
            Some("2021 · 2h 35m · ★ 8.0 · PG-13")
        );
        assert_eq!(
            format_meta_line(Some(2024), Some(120), None, Some("  ")).as_deref(),
            Some("2024 · 2h")
        );
        assert_eq!(
            format_meta_line(None, Some(45), Some(7.46), None).as_deref(),
            Some("45m · ★ 7.5")
        );
        assert_eq!(format_meta_line(None, None, None, None), None);
        assert_eq!(format_meta_line(Some(0), Some(0), Some(0.0), Some("")), None);
    }

    #[test]
    fn formats_remaining_badge_only_when_partially_watched() {
        let one_hour = 60 * TICKS_PER_MINUTE;
        let eighteen_min = 18 * TICKS_PER_MINUTE;
        assert_eq!(
            format_remaining_badge(Some(eighteen_min), Some(one_hour)).as_deref(),
            Some("42m left")
        );
        assert_eq!(
            format_remaining_badge(Some(10 * TICKS_PER_MINUTE), Some(135 * TICKS_PER_MINUTE))
                .as_deref(),
            Some("2h 5m left")
        );
        assert_eq!(format_remaining_badge(Some(0), Some(one_hour)), None);
        assert_eq!(format_remaining_badge(Some(one_hour), Some(one_hour)), None);
        assert_eq!(
            format_remaining_badge(Some(one_hour + 1), Some(one_hour)),
            None
        );
        assert_eq!(format_remaining_badge(None, Some(one_hour)), None);
    }

    #[test]
    fn formats_resume_action_for_zero_minutes_and_hours() {
        assert_eq!(format_resume_action(0), "Play");
        assert_eq!(format_resume_action((42 * 60 + 15) * 1_000), "Resume 42:15");
        assert_eq!(
            format_resume_action((3_600 + 5 * 60 + 12) * 1_000),
            "Resume 1:05:12"
        );
        assert_eq!(format_resume_action(5_000), "Resume 0:05");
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
        assert_eq!(
            progress_fraction(None, Some(0), Some(28_000_000_000)),
            None
        );
        assert_eq!(progress_fraction(None, Some(100), Some(0)), None);
        assert_eq!(progress_fraction(None, None, None), None);
    }

    #[test]
    fn maps_click_action_and_play_method_labels() {
        assert_eq!(click_action_for(MediaKind::Series), CardClickAction::OpenSeries);
        assert_eq!(click_action_for(MediaKind::Movie), CardClickAction::Play);
        assert_eq!(click_action_for(MediaKind::Episode), CardClickAction::Play);
        assert_eq!(click_action_for(MediaKind::Other), CardClickAction::Play);

        assert_eq!(play_method_label(PlayMethod::DirectPlay), "Direct Play");
        assert_eq!(play_method_label(PlayMethod::Transcode), "Transcode (HLS)");
    }
}
