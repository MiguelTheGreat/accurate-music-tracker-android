//! Windows auto-start (`HKCU\Software\Microsoft\Windows\CurrentVersion\Run`)
//! and `--minimized` CLI argument handling.

use std::path::Path;

pub const RUN_REGISTRY_KEY: &str = r"HKCU\Software\Microsoft\Windows\CurrentVersion\Run";
pub const RUN_VALUE_NAME: &str = "Collecto";
pub const MINIMIZED_FLAG: &str = "--minimized";

/// Returns `true` if the CLI arguments include `--minimized` (case-insensitive).
pub fn parse_minimized_flag<I, S>(args: I) -> bool
where
    I: IntoIterator<Item = S>,
    S: AsRef<str>,
{
    args.into_iter()
        .any(|arg| arg.as_ref().trim().eq_ignore_ascii_case(MINIMIZED_FLAG))
}

/// Checks `std::env::args()` for `--minimized`.
pub fn is_launched_minimized() -> bool {
    parse_minimized_flag(std::env::args())
}

/// Formats the Windows Registry Run value: `"<exe_path>" --minimized`.
pub fn build_startup_command(exe_path: &Path) -> String {
    let raw = exe_path.to_string_lossy();
    let trimmed = raw.trim().trim_matches('"');
    format!("\"{trimmed}\" {MINIMIZED_FLAG}")
}

/// Enables or disables Collecto auto-start on Windows boot via
/// `HKCU\Software\Microsoft\Windows\CurrentVersion\Run`.
#[cfg(windows)]
pub fn set_start_on_boot(enabled: bool) -> Result<(), String> {
    use std::process::Command;

    if enabled {
        let exe = std::env::current_exe()
            .map_err(|e| format!("Failed to resolve current executable path: {e}"))?;
        let command_value = build_startup_command(&exe);
        let status = Command::new("reg")
            .args([
                "add",
                RUN_REGISTRY_KEY,
                "/v",
                RUN_VALUE_NAME,
                "/t",
                "REG_SZ",
                "/d",
                &command_value,
                "/f",
            ])
            .status()
            .map_err(|e| format!("Failed to invoke reg.exe: {e}"))?;
        if !status.success() {
            return Err(format!("reg add failed with status {status}"));
        }
    } else {
        let _ = Command::new("reg")
            .args(["delete", RUN_REGISTRY_KEY, "/v", RUN_VALUE_NAME, "/f"])
            .status();
    }
    Ok(())
}

/// Non-Windows no-op so portable builds and tests succeed without Windows Registry.
#[cfg(not(windows))]
pub fn set_start_on_boot(_enabled: bool) -> Result<(), String> {
    Ok(())
}

/// Queries whether the Windows Registry Run entry is currently registered.
#[cfg(windows)]
pub fn is_start_on_boot_enabled() -> bool {
    use std::process::Command;
    Command::new("reg")
        .args(["query", RUN_REGISTRY_KEY, "/v", RUN_VALUE_NAME])
        .status()
        .map(|s| s.success())
        .unwrap_or(false)
}

#[cfg(not(windows))]
pub fn is_start_on_boot_enabled() -> bool {
    false
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::path::PathBuf;

    #[test]
    fn parse_minimized_flag_detects_flag_case_insensitively() {
        assert!(parse_minimized_flag(["collecto.exe", "--minimized"]));
        assert!(parse_minimized_flag(["collecto.exe", "--MINIMIZED"]));
        assert!(parse_minimized_flag(["collecto.exe", "  --Minimized  "]));
        assert!(!parse_minimized_flag(["collecto.exe", "--debug"]));
        assert!(!parse_minimized_flag::<[&str; 0], &str>([]));
    }

    #[test]
    fn build_startup_command_quotes_paths_with_spaces() {
        let path = PathBuf::from(r"C:\Program Files\Collecto\Collecto.exe");
        assert_eq!(
            build_startup_command(&path),
            r#""C:\Program Files\Collecto\Collecto.exe" --minimized"#
        );
    }
}
