//! The tray icon. GNOME has no tray, so everything here is also in the window.

use tauri::{
    AppHandle, Manager, Wry,
    image::Image,
    menu::{Menu, MenuItem, PredefinedMenuItem},
    tray::{MouseButton, MouseButtonState, TrayIcon, TrayIconBuilder, TrayIconEvent},
};

use crate::{show_window, status::Status};

const TRAY_ON: &[u8] = include_bytes!("../icons/tray.png");
const TRAY_OFF: &[u8] = include_bytes!("../icons/tray-off.png");

/// The tray's first line and its icon and tooltip.
struct Tray {
    title: MenuItem<Wry>,
    icon: TrayIcon<Wry>,
}

fn tray_image(on: bool) -> tauri::Result<Image<'static>> {
    Image::from_bytes(if on { TRAY_ON } else { TRAY_OFF })
}

pub fn add(app: &AppHandle) -> tauri::Result<()> {
    let starting = Status::Starting.describe();
    let title = MenuItem::new(app, starting.menu, false, None::<&str>)?;
    let separator = PredefinedMenuItem::separator(app)?;
    let open = MenuItem::with_id(app, "open", "Open Deskmate", true, None::<&str>)?;
    let quit = MenuItem::with_id(app, "quit", "Quit Deskmate", true, None::<&str>)?;
    let menu = Menu::with_items(app, &[&title, &separator, &open, &quit])?;

    let tray = TrayIconBuilder::new()
        .tooltip(starting.menu)
        .icon(tray_image(false)?)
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
        })
        .build(app)?;
    app.manage(Tray { title, icon: tray });
    Ok(())
}

pub fn show_status(app: &AppHandle, status: Status) {
    if let Some(tray) = app.try_state::<Tray>() {
        let description = status.describe();
        let _ = tray.title.set_text(description.menu);
        let _ = tray.icon.set_tooltip(Some(description.menu));
        if let Ok(icon) = tray_image(status == Status::Broadcasting) {
            let _ = tray.icon.set_icon(Some(icon));
        }
    }
}
