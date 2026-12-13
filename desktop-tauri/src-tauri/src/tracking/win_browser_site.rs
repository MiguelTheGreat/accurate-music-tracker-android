use serde::{Deserialize, Serialize};
use url::Url;

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ResolvedBrowserSite {
    pub domain: String,
    pub display_name: String,
}

/// Normalizes a raw URL or bare domain into a canonical lowercase host without
/// leading `www.` or `m.` prefixes.
pub fn normalize_site_domain(raw: &str) -> Option<String> {
    let trimmed = raw.trim();
    if trimmed.is_empty() || trimmed.contains(char::is_whitespace) {
        return None;
    }

    let parsed = if trimmed.contains("://") {
        Url::parse(trimmed).ok()?
    } else {
        Url::parse(&format!("https://{trimmed}")).ok()?
    };

    let host = parsed.host_str()?.trim_end_matches('.').to_ascii_lowercase();
    let stripped = host
        .strip_prefix("www.")
        .or_else(|| host.strip_prefix("m."))
        .unwrap_or(&host)
        .to_string();

    if stripped.is_empty() || !stripped.contains('.') {
        return None;
    }

    Some(stripped)
}

/// Strips trailing browser window suffixes (e.g., " - Google Chrome",
/// " and 3 more pages - Work - Microsoft Edge", " — Mozilla Firefox").
fn strip_browser_suffix(raw: &str) -> String {
    let mut s = raw.trim().to_string();
    let lower_suffixes = [
        " - google chrome",
        " - microsoft\u{200b} edge",
        " - microsoft edge",
        " — mozilla firefox",
        " - mozilla firefox",
        " — zen browser",
        " - zen browser",
        " — floorp",
        " - floorp",
        " — waterfox",
        " - waterfox",
        " — librewolf",
        " - librewolf",
        " - brave",
        " - opera",
        " - vivaldi",
        " - arc",
        " - chromium",
        " - audio playing",
        " - playing audio",
        " (audio playing)",
    ];

    loop {
        let lower = s.to_lowercase();
        let mut matched = false;
        for suf in &lower_suffixes {
            if lower.ends_with(suf) {
                let new_len = s.len() - suf.len();
                s.truncate(new_len);
                s = s.trim_end().to_string();
                matched = true;
                break;
            }
        }
        if !matched {
            break;
        }
    }

    // Handle Edge's " and N more pages - Profile" suffix
    if let Some(idx) = s.to_lowercase().rfind(" and ") {
        let tail = &s[idx..].to_lowercase();
        if tail.contains(" more page") {
            s.truncate(idx);
            s = s.trim_end().to_string();
        }
    }

    // Handle Edge/Chrome profile suffix like " - Personal" or " - Work" if preceded by a site separator
    s
}

/// Identifies a known website from a browser window or tab title.
pub fn parse_site_from_tab_title(tab_title: &str) -> Option<ResolvedBrowserSite> {
    let cleaned = strip_browser_suffix(tab_title);
    let trimmed = cleaned.trim();
    if trimmed.is_empty() {
        return None;
    }
    let lower = trimmed.to_lowercase();

    // Order matters: check YouTube Music BEFORE YouTube!
    if lower.ends_with("- youtube music")
        || lower.ends_with("— youtube music")
        || lower.ends_with("| youtube music")
        || lower == "youtube music"
        || lower.contains(" - youtube music")
    {
        return Some(ResolvedBrowserSite {
            domain: "music.youtube.com".to_string(),
            display_name: "YouTube Music".to_string(),
        });
    }

    if lower.ends_with("- youtube")
        || lower.ends_with("— youtube")
        || lower.ends_with("| youtube")
        || lower == "youtube"
        || lower.contains(" - youtube")
    {
        return Some(ResolvedBrowserSite {
            domain: "youtube.com".to_string(),
            display_name: "YouTube".to_string(),
        });
    }

    let suffix_or_contains_rules: &[(&[&str], &str, &str)] = &[
        (
            &["| facebook", "- facebook", "— facebook", "facebook"],
            "facebook.com",
            "Facebook",
        ),
        (
            &[
                "- spotify",
                "— spotify",
                "| spotify",
                "spotify – web player",
                "spotify - web player",
            ],
            "open.spotify.com",
            "Spotify",
        ),
        (
            &[
                "on soundcloud",
                "- soundcloud",
                "— soundcloud",
                "| soundcloud",
            ],
            "soundcloud.com",
            "SoundCloud",
        ),
        (
            &["| bandcamp", "- bandcamp", "— bandcamp"],
            "bandcamp.com",
            "Bandcamp",
        ),
        (
            &[
                "on apple music",
                "- apple music",
                "— apple music",
                "| apple music",
            ],
            "music.apple.com",
            "Apple Music",
        ),
        (
            &["on tidal", "- tidal", "— tidal", "| tidal"],
            "listen.tidal.com",
            "TIDAL",
        ),
        (
            &["on deezer", "- deezer", "— deezer", "| deezer"],
            "deezer.com",
            "Deezer",
        ),
        (
            &["- twitch", "— twitch", "| twitch"],
            "twitch.tv",
            "Twitch",
        ),
        (
            &["on instagram", "• instagram", "- instagram", "| instagram"],
            "instagram.com",
            "Instagram",
        ),
        (
            &["| tiktok", "- tiktok", "— tiktok", "on tiktok"],
            "tiktok.com",
            "TikTok",
        ),
        (
            &["/ x", "- x", "on x:", "/ twitter", "- twitter", "on twitter"],
            "x.com",
            "X",
        ),
        (
            &[": reddit", "- reddit", "— reddit", "| reddit"],
            "reddit.com",
            "Reddit",
        ),
        (
            &["- netflix", "— netflix", "| netflix"],
            "netflix.com",
            "Netflix",
        ),
        (
            &["on vimeo", "- vimeo", "— vimeo", "| vimeo"],
            "vimeo.com",
            "Vimeo",
        ),
        (
            &["- bilibili", "— bilibili", "| bilibili", "_bilibili"],
            "bilibili.com",
            "Bilibili",
        ),
    ];

    for (patterns, domain, display_name) in suffix_or_contains_rules {
        for pat in *patterns {
            if lower == *pat || lower.ends_with(pat) || lower.contains(pat) {
                // Guard against overly broad "facebook" substring inside a song title
                if *pat == "facebook" && lower != "facebook" {
                    continue;
                }
                return Some(ResolvedBrowserSite {
                    domain: (*domain).to_string(),
                    display_name: (*display_name).to_string(),
                });
            }
        }
    }

    // Exact single-word fallbacks for homepages
    match lower.as_str() {
        "spotify" => Some(ResolvedBrowserSite {
            domain: "open.spotify.com".to_string(),
            display_name: "Spotify".to_string(),
        }),
        "soundcloud" => Some(ResolvedBrowserSite {
            domain: "soundcloud.com".to_string(),
            display_name: "SoundCloud".to_string(),
        }),
        "bandcamp" => Some(ResolvedBrowserSite {
            domain: "bandcamp.com".to_string(),
            display_name: "Bandcamp".to_string(),
        }),
        "apple music" => Some(ResolvedBrowserSite {
            domain: "music.apple.com".to_string(),
            display_name: "Apple Music".to_string(),
        }),
        "tidal" => Some(ResolvedBrowserSite {
            domain: "listen.tidal.com".to_string(),
            display_name: "TIDAL".to_string(),
        }),
        "deezer" => Some(ResolvedBrowserSite {
            domain: "deezer.com".to_string(),
            display_name: "Deezer".to_string(),
        }),
        "twitch" => Some(ResolvedBrowserSite {
            domain: "twitch.tv".to_string(),
            display_name: "Twitch".to_string(),
        }),
        "instagram" => Some(ResolvedBrowserSite {
            domain: "instagram.com".to_string(),
            display_name: "Instagram".to_string(),
        }),
        "tiktok" => Some(ResolvedBrowserSite {
            domain: "tiktok.com".to_string(),
            display_name: "TikTok".to_string(),
        }),
        "x" | "twitter" => Some(ResolvedBrowserSite {
            domain: "x.com".to_string(),
            display_name: "X".to_string(),
        }),
        "reddit" => Some(ResolvedBrowserSite {
            domain: "reddit.com".to_string(),
            display_name: "Reddit".to_string(),
        }),
        "netflix" => Some(ResolvedBrowserSite {
            domain: "netflix.com".to_string(),
            display_name: "Netflix".to_string(),
        }),
        "vimeo" => Some(ResolvedBrowserSite {
            domain: "vimeo.com".to_string(),
            display_name: "Vimeo".to_string(),
        }),
        "bilibili" => Some(ResolvedBrowserSite {
            domain: "bilibili.com".to_string(),
            display_name: "Bilibili".to_string(),
        }),
        _ => {
            // Spotify Web Player uses "<Title> • <Artist>" or "<Title> · <Artist>" while playing
            for sep in [" • ", " · "] {
                if let Some((left, right)) = trimmed.split_once(sep) {
                    if !left.trim().is_empty() && !right.trim().is_empty() {
                        return Some(ResolvedBrowserSite {
                            domain: "open.spotify.com".to_string(),
                            display_name: "Spotify".to_string(),
                        });
                    }
                }
            }
            None
        }
    }
}

/// Selects the best matching website from candidate browser window/tab titles.
/// Prioritizes titles matching the track `title` over artist-only matches so an
/// unrelated tab mentioning the same artist cannot shadow the actual playing tab.
pub fn select_matching_site_from_titles<S: AsRef<str>>(
    candidate_titles: &[S],
    title: &str,
    artist: &str,
) -> Option<ResolvedBrowserSite> {
    let t = title.trim().to_lowercase();
    let a = artist.trim().to_lowercase();

    if !t.is_empty() {
        for raw in candidate_titles {
            let tab_title = raw.as_ref();
            if tab_title.to_lowercase().contains(&t) {
                if let Some(site) = parse_site_from_tab_title(tab_title) {
                    return Some(site);
                }
            }
        }
    }

    if !a.is_empty() && a.len() >= 3 {
        for raw in candidate_titles {
            let tab_title = raw.as_ref();
            if tab_title.to_lowercase().contains(&a) {
                if let Some(site) = parse_site_from_tab_title(tab_title) {
                    return Some(site);
                }
            }
        }
    }

    None
}

#[cfg(not(windows))]
pub fn resolve_browser_site(
    _aumid: &str,
    _title: &str,
    _artist: &str,
) -> Option<ResolvedBrowserSite> {
    None
}

#[cfg(windows)]
pub fn resolve_browser_site(
    aumid: &str,
    title: &str,
    artist: &str,
) -> Option<ResolvedBrowserSite> {
    use crate::domain::browser_guard::BrowserMediaGuard;
    use std::sync::mpsc;
    use std::time::Duration;
    use windows::core::VARIANT;
    use windows::Win32::Foundation::{CloseHandle, BOOL, HWND, LPARAM};
    use windows::Win32::System::Com::{
        CoCreateInstance, CoInitializeEx, CoUninitialize, CLSCTX_INPROC_SERVER,
        COINIT_APARTMENTTHREADED,
    };
    use windows::Win32::System::Threading::{
        OpenProcess, QueryFullProcessImageNameW, PROCESS_NAME_WIN32,
        PROCESS_QUERY_LIMITED_INFORMATION,
    };
    use windows::Win32::UI::Accessibility::{
        CUIAutomation, IUIAutomation, TreeScope_Descendants, UIA_ControlTypePropertyId,
        UIA_TabItemControlTypeId,
    };
    use windows::Win32::UI::WindowsAndMessaging::{
        EnumWindows, GetWindowTextLengthW, GetWindowTextW, GetWindowThreadProcessId,
        IsWindowVisible,
    };

    fn browser_exe_hints(aumid: &str) -> Option<&'static [&'static str]> {
        if BrowserMediaGuard::is_gecko_hex_aumid(aumid) {
            return Some(&[
                "firefox.exe",
                "zen.exe",
                "floorp.exe",
                "waterfox.exe",
                "librewolf.exe",
            ]);
        }
        let lower = aumid.to_lowercase();
        if lower.contains("msedge") || lower.contains("microsoftedge") {
            Some(&["msedge.exe"])
        } else if lower.contains("brave") {
            Some(&["brave.exe"])
        } else if lower.contains("chrome") {
            Some(&["chrome.exe"])
        } else if lower.contains("chromium") {
            Some(&["chromium.exe"])
        } else if lower.contains("zen") {
            Some(&["zen.exe"])
        } else if lower.contains("floorp") {
            Some(&["floorp.exe"])
        } else if lower.contains("waterfox") {
            Some(&["waterfox.exe"])
        } else if lower.contains("librewolf") {
            Some(&["librewolf.exe"])
        } else if lower.contains("thorium") {
            Some(&["thorium.exe"])
        } else if lower.contains("helium") {
            Some(&["helium.exe"])
        } else if lower.contains("firefox") || lower.contains("mozilla") {
            Some(&["firefox.exe"])
        } else if lower.contains("opera") {
            Some(&["opera.exe"])
        } else if lower.contains("vivaldi") {
            Some(&["vivaldi.exe"])
        } else if lower.contains("arc") {
            Some(&["arc.exe"])
        } else {
            None
        }
    }

    fn process_exe_name(pid: u32) -> Option<String> {
        unsafe {
            let handle = OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, false, pid).ok()?;
            let mut buf = [0u16; 1024];
            let mut size = buf.len() as u32;
            let ok = QueryFullProcessImageNameW(
                handle,
                PROCESS_NAME_WIN32,
                windows::core::PWSTR(buf.as_mut_ptr()),
                &mut size,
            )
            .is_ok();
            let _ = CloseHandle(handle);
            if !ok || size == 0 {
                return None;
            }
            let full = String::from_utf16_lossy(&buf[..size as usize]);
            full.rsplit(['\\', '/']).next().map(|s| s.to_lowercase())
        }
    }

    struct EnumContext {
        exe_hints: Option<&'static [&'static str]>,
        windows: Vec<(HWND, String)>,
    }

    unsafe extern "system" fn enum_proc(hwnd: HWND, lparam: LPARAM) -> BOOL {
        let ctx = &mut *(lparam.0 as *mut EnumContext);
        if !IsWindowVisible(hwnd).as_bool() {
            return BOOL(1);
        }
        let len = GetWindowTextLengthW(hwnd);
        if len <= 0 {
            return BOOL(1);
        }
        let mut pid: u32 = 0;
        GetWindowThreadProcessId(hwnd, Some(&mut pid));
        if pid == 0 {
            return BOOL(1);
        }
        if let Some(hints) = ctx.exe_hints {
            match process_exe_name(pid) {
                Some(exe) if hints.iter().any(|h| *h == exe) => {}
                _ => return BOOL(1),
            }
        }
        let mut buf = vec![0u16; (len as usize) + 1];
        let written = GetWindowTextW(hwnd, &mut buf);
        if written > 0 {
            let text = String::from_utf16_lossy(&buf[..written as usize]);
            ctx.windows.push((hwnd, text));
        }
        BOOL(1)
    }

    let mut ctx = EnumContext {
        exe_hints: browser_exe_hints(aumid),
        windows: Vec::new(),
    };
    unsafe {
        let _ = EnumWindows(Some(enum_proc), LPARAM(&mut ctx as *mut EnumContext as isize));
    }

    // Pass 1: Active tab title in matching browser top-level windows (title match before artist-only)
    let win_titles: Vec<&str> = ctx.windows.iter().map(|(_, t)| t.as_str()).collect();
    if let Some(site) = select_matching_site_from_titles(&win_titles, title, artist) {
        return Some(site);
    }

    if ctx.windows.is_empty() {
        return None;
    }

    // Pass 2: UI Automation scan of background TabItem elements on a dedicated STA thread
    // with a 400ms timeout (never calling UIA directly on the MTA SMTC thread).
    let hwnd_raws: Vec<isize> = ctx.windows.iter().map(|(h, _)| h.0 as isize).collect();
    let title_owned = title.to_string();
    let artist_owned = artist.to_string();
    let (tx, rx) = mpsc::channel::<Option<ResolvedBrowserSite>>();

    let _ = std::thread::Builder::new()
        .name("collecto-uia-sta".to_string())
        .spawn(move || {
            struct StaGuard;
            impl Drop for StaGuard {
                fn drop(&mut self) {
                    unsafe {
                        CoUninitialize();
                    }
                }
            }

            let com_ok = unsafe { CoInitializeEx(None, COINIT_APARTMENTTHREADED).is_ok() };
            let _guard = if com_ok { Some(StaGuard) } else { None };

            let mut tab_names: Vec<String> = Vec::new();
            let uia: Option<IUIAutomation> =
                unsafe { CoCreateInstance(&CUIAutomation, None, CLSCTX_INPROC_SERVER).ok() };
            if let Some(automation) = uia {
                let tab_type_var = VARIANT::from(UIA_TabItemControlTypeId.0);
                if let Ok(cond) = unsafe {
                    automation.CreatePropertyCondition(UIA_ControlTypePropertyId, &tab_type_var)
                } {
                    for raw_hwnd in hwnd_raws {
                        let hwnd = HWND(raw_hwnd as *mut core::ffi::c_void);
                        if let Ok(root) = unsafe { automation.ElementFromHandle(hwnd) } {
                            if let Ok(tabs) = unsafe { root.FindAll(TreeScope_Descendants, &cond) }
                            {
                                let count = unsafe { tabs.Length().unwrap_or(0) };
                                for i in 0..count {
                                    if let Ok(el) = unsafe { tabs.GetElement(i) } {
                                        if let Ok(name) = unsafe { el.CurrentName() } {
                                            tab_names.push(name.to_string());
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            let found = select_matching_site_from_titles(&tab_names, &title_owned, &artist_owned);
            let _ = tx.send(found);
        });

    rx.recv_timeout(Duration::from_millis(400)).ok().flatten()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn normalize_site_domain_handles_urls_and_bare_domains() {
        assert_eq!(
            normalize_site_domain("https://www.YouTube.com/watch?v=123"),
            Some("youtube.com".to_string())
        );
        assert_eq!(
            normalize_site_domain("https://music.youtube.com/watch?v=abc"),
            Some("music.youtube.com".to_string())
        );
        assert_eq!(
            normalize_site_domain("m.facebook.com"),
            Some("facebook.com".to_string())
        );
        assert_eq!(
            normalize_site_domain("WWW.SoundCloud.com/artist/track"),
            Some("soundcloud.com".to_string())
        );
        assert_eq!(
            normalize_site_domain("open.spotify.com"),
            Some("open.spotify.com".to_string())
        );
        assert_eq!(normalize_site_domain(""), None);
        assert_eq!(normalize_site_domain("not a domain"), None);
        assert_eq!(normalize_site_domain("localhost"), None);
    }

    #[test]
    fn parse_site_distinguishes_youtube_music_from_youtube() {
        let ytm = parse_site_from_tab_title("Bohemian Rhapsody - YouTube Music - Google Chrome")
            .expect("should parse YouTube Music");
        assert_eq!(ytm.domain, "music.youtube.com");
        assert_eq!(ytm.display_name, "YouTube Music");

        let yt = parse_site_from_tab_title("Rust Tutorial - YouTube - Microsoft Edge")
            .expect("should parse YouTube");
        assert_eq!(yt.domain, "youtube.com");
        assert_eq!(yt.display_name, "YouTube");
    }

    #[test]
    fn parse_site_handles_major_music_and_social_sites() {
        let cases = [
            ("Funny Reel | Facebook - Google Chrome", "facebook.com"),
            (
                "Blinding Lights - The Weeknd - Spotify - Microsoft Edge",
                "open.spotify.com",
            ),
            (
                "Track Name by Artist | Free Listening on SoundCloud — Mozilla Firefox",
                "soundcloud.com",
            ),
            ("Album Title | Artist | Bandcamp - Brave", "bandcamp.com"),
            ("Song - Apple Music - Google Chrome", "music.apple.com"),
            ("Track - TIDAL - Vivaldi", "listen.tidal.com"),
            ("Track - Deezer - Opera", "deezer.com"),
            ("StreamerName - Twitch - Google Chrome", "twitch.tv"),
            ("Reel on Instagram - Google Chrome", "instagram.com"),
            ("Viral Video | TikTok - Microsoft Edge", "tiktok.com"),
            ("User on X: \"hello\" / X - Google Chrome", "x.com"),
            ("r/rust - Reddit - Google Chrome", "reddit.com"),
            ("Stranger Things - Netflix - Microsoft Edge", "netflix.com"),
            ("Short Film on Vimeo - Google Chrome", "vimeo.com"),
            ("Anime OP - Bilibili - Google Chrome", "bilibili.com"),
        ];

        for (title, expected_domain) in cases {
            let parsed = parse_site_from_tab_title(title)
                .unwrap_or_else(|| panic!("expected site for '{title}'"));
            assert_eq!(
                parsed.domain, expected_domain,
                "mismatch for title '{title}'"
            );
        }
    }

    #[test]
    fn parse_site_returns_none_for_unknown_pages() {
        assert_eq!(
            parse_site_from_tab_title("Local News Article - Google Chrome"),
            None
        );
        assert_eq!(parse_site_from_tab_title(""), None);
    }

    #[test]
    fn parse_site_strips_audio_playing_and_zen_browser_suffixes_and_handles_spotify_web() {
        let brave_ytm = parse_site_from_tab_title("Song - YouTube Music - Audio playing - Brave")
            .expect("should parse Brave audio-playing YouTube Music tab");
        assert_eq!(brave_ytm.domain, "music.youtube.com");

        let zen_fb = parse_site_from_tab_title("Watch | Facebook — Zen Browser")
            .expect("should parse Zen Browser Facebook tab");
        assert_eq!(zen_fb.domain, "facebook.com");

        let spotify_web = parse_site_from_tab_title("Blinding Lights • The Weeknd - Google Chrome")
            .expect("should parse Spotify Web playing tab");
        assert_eq!(spotify_web.domain, "open.spotify.com");
    }

    #[test]
    fn select_matching_site_prioritizes_title_over_artist_only() {
        let tabs = [
            "Queen Interview - YouTube - Google Chrome",
            "Bohemian Rhapsody - YouTube Music - Google Chrome",
        ];
        let matched = select_matching_site_from_titles(&tabs, "Bohemian Rhapsody", "Queen")
            .expect("should prefer title match over earlier artist-only tab");
        assert_eq!(matched.domain, "music.youtube.com");
        assert_eq!(matched.display_name, "YouTube Music");
    }
}
