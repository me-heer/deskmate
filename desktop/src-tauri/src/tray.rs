//! The tray icon. GNOME has no tray, so everything here is also in the window.

use tauri::{
    AppHandle, Manager, Wry,
    menu::{Menu, MenuItem, PredefinedMenuItem},
    tray::{MouseButton, MouseButtonState, TrayIconBuilder, TrayIconEvent},
};

use crate::{show_window, status::Status};

/// The first line of the menu.
struct Title(MenuItem<Wry>);

pub fn add(app: &AppHandle) -> tauri::Result<()> {
    let title = MenuItem::new(app, Status::Starting.describe().menu, false, None::<&str>)?;
    let separator = PredefinedMenuItem::separator(app)?;
    let open = MenuItem::with_id(app, "open", "Open Deskmate", true, None::<&str>)?;
    let quit = MenuItem::with_id(app, "quit", "Quit Deskmate", true, None::<&str>)?;
    let menu = Menu::with_items(app, &[&title, &separator, &open, &quit])?;

    let mut tray = TrayIconBuilder::new()
        .tooltip("Deskmate")
        .menu(&menu)
        .show_menu_on_left_click(false)
        .on_menu_event(|app, event| match event.id().as_ref() {
            "open" => show_window(app),
            "quit" => app.exit(0),
            _ => {}
        })
        .on_tray_icon_event(|tray, event| {
            if let TrayIconEvent::Click {
                button: MouseButton::Left,
                button_state: MouseButtonState::Up,
                ..
            } = event
            {
                show_window(tray.app_handle());
            }
        });
    let icon = tauri::image::Image::from_bytes(include_bytes!("../icons/tray.png"))?;
    tray = tray.icon(icon);
    tray.build(app)?;
    app.manage(Title(title));
    Ok(())
}

pub fn show_status(app: &AppHandle, status: Status) {
    if let Some(title) = app.try_state::<Title>() {
        let _ = title.0.set_text(status.describe().menu);
    }
}
