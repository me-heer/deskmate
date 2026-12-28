//! Everything the frontend can see and do.
//!
//! The backend emits the event `state` with a [`State`] whenever anything in it changes:
//!
//! ```json
//! {
//!   "status": "broadcasting",
//!   "title": "On",
//!   "detail": "Your phone locks its apps near this computer. You can close this window.",
//!   "enabled": true,
//!   "openAtLogin": false
//! }
//! ```
//!
//! `status` is `starting`, `broadcasting`, `paused`, `bluetooth-off`, `not-allowed` or
//! `cant-broadcast`, and never changes with the wording. `title` and `detail` are ready to show.
//!
//! The backend also emits `window-visible` with `true` when the window is shown and `false` when
//! it is hidden, including when Deskmate starts at login without showing the window. The
//! `window_visible` command returns the current value for a page that has just loaded. Keep
//! `visibilitychange` for minimizing the window.
//!
//! | Command             | Arguments         | Returns   |
//! | ------------------- | ----------------- | --------- |
//! | `get_state`         |                   | `State`   |
//! | `window_visible`    |                   | `boolean` |
//! | `set_enabled`       | `{ on: boolean }` |           |
//! | `set_open_at_login` | `{ on: boolean }` |           |
//! | `quit`              |                   |           |
//!
//! Listen to `state` first, then call `get_state` once. A setter always emits `state`, even when
//! it fails, so a switch that follows `state` is always right.

use std::{
    fs, io,
    path::PathBuf,
    sync::{
        Mutex,
        atomic::{AtomicBool, Ordering},
    },
};

use serde::{Deserialize, Serialize};
use tauri::{AppHandle, Emitter, Manager};
use tauri_plugin_autostart::ManagerExt;
use tokio::sync::watch;

use crate::{status::Status, tray};

#[derive(Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct State {
    status: &'static str,
    title: &'static str,
    detail: &'static str,
    enabled: bool,
    open_at_login: bool,
}

/// What the app remembers between launches.
#[derive(Deserialize, Serialize)]
struct Settings {
    enabled: bool,
}

/// What the app knows while it runs.
pub struct Model {
    status: Mutex<Status>,
    enabled: watch::Sender<bool>,
    visible: AtomicBool,
}

impl Model {
    pub fn load(app: &AppHandle) -> Self {
        // A missing or damaged file means a first launch.
        let stored = settings_path(app)
            .and_then(fs::read)
            .and_then(|json| Ok(serde_json::from_slice(&json)?))
            .ok();
        let settings = match stored {
            Some(settings) => settings,
            None => {
                let settings = Settings { enabled: true };
                // Turn on Open at login once, on the first launch. Writing the settings file records
                // that it happened, so turning it off later sticks.
                let _ = app.autolaunch().enable();
                let _ = save_settings(app, &settings);
                settings
            }
        };
        Self {
            status: Mutex::new(Status::Starting),
            enabled: watch::Sender::new(settings.enabled),
            visible: AtomicBool::new(false),
        }
    }

    pub fn enabled(&self) -> watch::Receiver<bool> {
        self.enabled.subscribe()
    }
}

fn settings_path(app: &AppHandle) -> io::Result<PathBuf> {
    let directory = app.path().app_config_dir().map_err(io::Error::other)?;
    fs::create_dir_all(&directory)?;
    Ok(directory.join("settings.json"))
}

fn save_settings(app: &AppHandle, settings: &Settings) -> io::Result<()> {
    let path = settings_path(app)?;
    let json = serde_json::to_string(settings).map_err(io::Error::other)?;
    fs::write(path, json)
}

pub fn set_status(app: &AppHandle, status: Status) {
    let model = app.state::<Model>();
    let previous = std::mem::replace(&mut *model.status.lock().unwrap(), status);
    if previous != status {
        tray::show_status(app, status);
        publish(app);
    }
}

fn publish(app: &AppHandle) {
    let _ = app.emit("state", get_state(app.clone()));
}

/// Tells the page whether the window is shown, and keeps the answer for [`window_visible`].
pub fn set_window_visible(app: &AppHandle, visible: bool) {
    if let Some(model) = app.try_state::<Model>() {
        model.visible.store(visible, Ordering::Relaxed);
    }
    let _ = app.emit("window-visible", visible);
}

#[tauri::command]
pub fn get_state(app: AppHandle) -> State {
    let model = app.state::<Model>();
    let description = model.status.lock().unwrap().describe();
    State {
        status: description.id,
        title: description.title,
        detail: description.detail,
        enabled: *model.enabled.borrow(),
        open_at_login: app.autolaunch().is_enabled().unwrap_or(false),
    }
}

#[tauri::command]
pub fn window_visible(app: AppHandle) -> bool {
    app.state::<Model>().visible.load(Ordering::Relaxed)
}

#[tauri::command]
pub fn set_enabled(app: AppHandle, on: bool) -> Result<(), String> {
    app.state::<Model>().enabled.send_replace(on);
    publish(&app);
    save_settings(&app, &Settings { enabled: on }).map_err(|error| error.to_string())
}

#[tauri::command]
pub fn set_open_at_login(app: AppHandle, on: bool) -> Result<(), String> {
    let autolaunch = app.autolaunch();
    let result = if on {
        autolaunch.enable()
    } else {
        autolaunch.disable()
    };
    publish(&app);
    result.map_err(|error| error.to_string())
}

#[tauri::command]
pub fn quit(app: AppHandle) {
    app.exit(0);
}
