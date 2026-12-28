#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

mod beacon;
mod status;
mod tray;
mod ui;

use tauri::{AppHandle, Manager, Theme, WindowEvent, window::Color};

/// Passed when the computer opens Deskmate at login.
const HIDDEN: &str = "--hidden";

fn main() {
    tauri::Builder::default()
        // First, so a second launch exits before it does anything else.
        .plugin(tauri_plugin_single_instance::init(|app, arguments, _| {
            show_window_unless_hidden(app, arguments);
        }))
        .plugin(tauri_plugin_autostart::Builder::new().arg(HIDDEN).build())
        .invoke_handler(tauri::generate_handler![
            ui::get_state,
            ui::set_enabled,
            ui::set_open_at_login,
            ui::window_visible,
            ui::quit,
        ])
        .setup(|app| {
            let app = app.handle();
            app.manage(ui::Model::load(app));
            if let Some(window) = app.get_webview_window("main") {
                set_background(&window, window.theme().unwrap_or(Theme::Light));
            }
            if let Err(error) = tray::add(app) {
                eprintln!("Tray: {error}");
            }

            let handle = app.clone();
            let enabled = app.state::<ui::Model>().enabled();
            tauri::async_runtime::spawn(beacon::run(enabled, move |status| {
                ui::set_status(&handle, status);
            }));

            show_window_unless_hidden(app, std::env::args().collect());
            Ok(())
        })
        .on_window_event(|window, event| match event {
            WindowEvent::CloseRequested { api, .. } => {
                api.prevent_close();
                let _ = window.hide();
                ui::set_window_visible(window.app_handle(), false);
            }
            WindowEvent::ThemeChanged(theme) => {
                if let Some(webview) = window.app_handle().get_webview_window(window.label()) {
                    set_background(&webview, *theme);
                }
            }
            _ => {}
        })
        .run(tauri::generate_context!())
        .expect("Deskmate could not start");
}

fn show_window_unless_hidden(app: &AppHandle, arguments: Vec<String>) {
    if !arguments.iter().any(|argument| argument == HIDDEN) {
        show_window(app);
    }
}

fn show_window(app: &AppHandle) {
    if let Some(window) = app.get_webview_window("main") {
        let _ = window.show();
        let _ = window.unminimize();
        let _ = window.set_focus();
        ui::set_window_visible(app, true);
    }
}

fn set_background(window: &tauri::WebviewWindow, theme: Theme) {
    let color = match theme {
        Theme::Dark => Color(0, 0, 0, 255),
        _ => Color(255, 255, 255, 255),
    };
    let _ = window.set_background_color(Some(color));
}
