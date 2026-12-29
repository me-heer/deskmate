# Field

Deskmate locks distracting apps while the phone is near the laptop. In Field, hundreds of needles
behave like iron filings round a magnet. Near the laptop they line up, black on white. Away from it
they let go and turn into color. The needles show the state, so the rest of the screen stays quiet.

Units are dp, pt or CSS px.

## Color

| | Light | Dark |
| --- | --- | --- |
| Background | `#FFFFFF` | `#000000` |
| Ink: text, dots, held needles, buttons | `#000000` | `#FFFFFF` |
| Loose needles | `#2440F0` `#FF4D3D` `#F2AB00` `#0A9A62` | `#5B74FF` `#FF4D3D` `#F2AB00` `#0A9A62` |

Only loose needles and the dot in the icon have color. There is no gray. Secondary text uses ink and
is set apart by size. A disabled control is ink at 40% opacity. Follow the system light or dark
setting.

Buttons, sheets and checkboxes have square corners. Switches, dots and app icons are rounded. A main
button is ink with background-colored text. A second button is background-colored with a 2-unit ink
border. Text buttons are plain ink. There are no shadows or gradients.

## Type

Funnel Display is under the SIL Open Font License 1.1. The variable font and its
[license](../design/fonts/FunnelDisplay-OFL.txt) live in `design/fonts/`.

| Use | Size | Weight | Leading | Tracking |
| --- | --- | --- | --- | --- |
| Phone headline | 88 | 300 | 0.9 | -0.04em |
| Computer headline | 64 | 300 | 0.9 | -0.04em |
| Distance and sheet titles | 29 | 400 | | -0.025em |
| Setting rows | 18 | 400, value 500 | | |
| Everything else | 17 | 400 | | |

The phone headline is one word. Never use text below 15. Shrink the headline to fit the screen width
so long words and large system font sizes do not clip or overlap. Let the rest of the screen scroll.

## Needles

- Grid: 19 apart in a row, rows 16.7 apart. Every second row is shifted by half a cell.
- Held needle: 14.5 long, 1.7 thick, ink. Loose needle: 13 long, 2.4 thick, colored in slow drifting
  patches. Ends are round.
- A change of state spreads out from the laptop dot at 620 units per second. Each needle turns on its
  own spring: stiffness 130 when held, 26 when loose, damping ratio 0.62.
- Needles tremble as the phone nears the edge of the reach. They turn around a finger. They shrink to
  nothing around text, dots and buttons so words always sit on a clean background.
- Reduced motion: needles stand still and states crossfade over 0.3 s.
- Stop the animation whenever the screen is not visible.
- Idle: when there is no field, every needle lies flat, horizontal, ink, held size, and still. Use
  idle when Bluetooth is off and during setup before a laptop is found.

## Screens and words

Use these words exactly.

### Home

Dots: "Laptop" is filled and "You" is a ring. The distance between them follows the live signal.
"You" leaves the screen when the laptop is out of range.

| State | Headline | Text |
| --- | --- | --- |
| Locked | Near | Your apps are locked. Step away and they let go. |
| Open | Away | Your apps are open. Come back and they lock. |

Rows:

- "Apps" with the count, or "Choose".
- "Reach" with "At the desk", "In the room" or "Anywhere". After a room measurement, Reach says
  "In the room" even at a stronger edge, until the ring is dragged or the desk is measured.
- "Laptop" with its name, or "2 laptops".

When no apps are picked, keep "Near" or "Away", use "Choose the apps that pull you away from your
work." and a main button "Choose apps". After the first-day phase, when locked with no apps picked,
use "Step away from your desk to choose apps." and show no "Choose apps" button.

When Bluetooth is off, use idle needles and "Off". While locked, the text is "Turn on Bluetooth so
your phone knows when you leave." Otherwise it is "Turn on Bluetooth so your phone notices your
desk." The main button is "Turn on Bluetooth".

After setup, the first time Home shows, its text is "All set. You can close Deskmate now." After that,
use the normal text.

When the Android accessibility service is off, Home says "Off" with "Android turned Deskmate off. Turn
it on again under Accessibility." and the button "Open Accessibility".

### Cover over a locked app

The app's icon sits in the middle. It is gray while locked and in color once open.

| State | Headline | Text | Button |
| --- | --- | --- | --- |
| Locked | Locked | Step away from your desk and Instagram lets go. | Close Instagram |
| Open | Open | You left your desk, so Instagram is yours. | Open Instagram |

When the lock lets go while the cover is showing, the needles let go for about 1.2 s and the app then
opens by itself. The button stays for a quick exit.

### Distance

Distance is a full screen, not a sheet. A ring surrounds the laptop dot, with a round ink handle on
top. Inside the ring is held and outside is loose. "You" sits at the live signal.

- "How far does it hold?"
- "Drag the ring. Past it, your apps open."
- "You’re at −55. Apps open past −66." Use the live numbers.
- Buttons: "Measure my desk" and "Done".
- Note: "Sit where you work first, then tap."
- Below the row and note: "Want your apps locked in the whole room? Walk around it once." and a
  second-style button "Measure my room", full width.

While measuring the desk, the held area sweeps round once in 10 s. The button reads "9 seconds left"
and the note reads "Stay as you are." When it finishes, the note is "Set from where you are now." If
it fails, show "Your phone couldn’t hear your laptop. Check that Deskmate is open on it."

While measuring the room, the held area sweeps round once in 30 s. The tapped button counts down
("29 seconds left"), the other measuring button is disabled, and the note reads "Walk along the walls
and pause in the corners." Each second takes a median over the last 3 seconds, needing at least 3
readings where the laptop sends that often and at least 1 otherwise; at least 15 of the 30 medians
are needed. Success sets the reach to the weaker of the weakest median and the strongest median minus
6 dB, limited to -90..-51, and says "Set for the whole room." Failure uses the same failure words.
Leaving the screen stops the measurement and changes nothing.

When the reach is fully out, show "Apps open when Bluetooth loses you."

When the laptop app is not running and there is no measured signal, use idle needles and no ring.
Show "Right now your phone only knows whether your laptop is in Bluetooth range, and that can include
the next room. With Deskmate open on your laptop, it can tell your desk from the sofa." and the button
"Get Deskmate for your laptop".

### Sheets

App sheet title: "Which apps?". The app list can only be changed away from the desk. During the
testing phase of 24 hours after the first laptop is linked in setup, it can be changed anywhere and
the sheet says "For the first day, you can change this list at your desk. After that, only when you
step away." While locked after that phase it is read-only and says "Step away from your desk to
change this list." Away after the phase there is no extra text. The phase starts once in setup and
never restarts; a clock earlier than the start or an updated install with no start means it is over.
If the lock comes or the phase ends while the sheet is open, it becomes read-only at that moment.
Laptop sheet title: "Which laptop?". Rows have a square checkbox, ink when on.

### Setup

Setup uses idle needles until a laptop is found, then the needles turn toward its dot.

1. "Hello" / "At your desk, your phone locks the apps that distract you. Walk away and they open." /
   "It needs Bluetooth to notice your laptop." On Android, add: "Android calls this “Nearby devices”."
   Button: "Allow Bluetooth".
2. The permission that locks apps. Button: "Allow". On Android: "Turn on Deskmate under Accessibility.
   It then sees which app you open. It can’t read your screen." Button: "Open Accessibility". On
   iPhone: "Screen Time lets Deskmate lock apps. It can’t see what you do in them." Button: "Allow
   Screen Time".
3. "Laptop", only when the phone could not settle it alone.
   - Nothing found yet: "Open Deskmate on your laptop. Your phone finds it by itself." Button: "Get
     Deskmate for your laptop". Android also has the text button "Use a paired laptop".
   - Found: "Is this the one on your desk?", the laptop's name already picked, and the button "This is
     my desk". If several are found, show a list with the strongest signal first, picked.

### Computer window

Needles surround one dot at the top. They are held while on, loose while off, and idle when something
is wrong.

| State | Headline | Text |
| --- | --- | --- |
| On | On | Your phone locks its apps near this computer. You can close this window. |
| Off | Off | Your phone stays open near this computer. |
| Problem | Waiting | The plain-word explanation for the problem, such as Bluetooth being off. |

Below the text are switches "Lock my phone here" and "Open at login", then a text button "Quit
Deskmate". Quit is always reachable, including a three-line explanation, because GNOME may have no
tray.

The text button "Get the phone app" replaces the needles with a black QR code of
https://github.com/me-heer/deskmate/releases/latest, drawn from a static file. A second click brings
the needles back.

The computer keeps broadcasting with its window closed, and again after sleep and after Bluetooth was
off.

## Setup and defaults

- The computer app needs no setup. It is on from the first launch and turns on "Open at login" itself
  on the first launch only, so turning it off later sticks. At login it starts without a window.
  Closing the window keeps it running.
- The phone finds the computer by its broadcast. There is no pairing, typing or code.
- One nearby computer that is also paired with the phone is linked without asking. Any other computer
  takes one tap, so a colleague's laptop is never linked by accident.
- Common social apps that are installed are already picked. On iPhone, Apple makes the user choose, so
  show its picker once.
- After a permission is granted in system settings, bring the user straight back into the app where
  the system allows it. Skip every step that is already done.
- Right after the first laptop is linked, the phone measures the desk by itself in the background for
  10 s, with no screen for it. Measuring by hand stays under Reach. The first-day app-list phase
  starts once when that first laptop is linked in setup; stores the wall-clock start and never
  restarts.
- There are no tips, tours, accounts or badges. There are no notifications except the service check
  below.

## Reliability

- The system may end the app's process at any time. The app must come back by itself with the lock,
  the laptops and the reach it had, and cover a locked app that is already open. It stays locked until
  it has proof that the user left.
- Swiping the app away from recent apps, a restart and an app update must not stop it.
- While a locked app is open, listen for the laptop as fast as the radio allows. Otherwise listen at
  the normal pace to save battery.
- Android: ask once during setup to be left out of battery optimization, using the system's own dialog
  right after the service is turned on. It gets no screen of its own, and a refusal does not block
  setup.
- Never fail in silence. When the service is off, Home shows the off words above. A check about every
  15 minutes, which survives a restart, posts one notification with the same words if the service has
  stopped. It never posts twice for the same stop, and the notification disappears once the service
  runs. There is no permanent notification.

## Accessibility

Touch targets are at least 48 dp or 44 pt. Needles are decoration and are hidden from screen readers.
The ring is a slider with a label, a spoken value such as "At the desk", and keyboard or screen reader
steps. The headline announces changes.

## Icon

[icon.svg](../design/icon.svg) is the icon. [icon-rounded.svg](../design/icon-rounded.svg) is the
rounded version for places that mask it. Only the dot in the icon has color.
