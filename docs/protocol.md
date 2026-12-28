# Bluetooth protocol

A computer running Deskmate is a Bluetooth LE peripheral. A phone running Deskmate listens to it and
decides, on its own, whether it is close enough to lock apps. Nothing else is exchanged, and the
computer never learns what the phone does.

## Advertisement

The computer advertises one 128-bit service UUID, connectable, for as long as Deskmate is on:

```
DE5C3A7E-6B1D-4F0A-9C27-AABBCCDDEEFF
└──────── fixed ───────┘└ address ─┘
```

The last 6 bytes are the computer's own Bluetooth address, most significant byte first. For
`5C:9B:A6:00:11:22` the UUID ends in `5C9BA6001122`. macOS and Windows let an app advertise little
besides a service UUID, which is why the address travels inside it.

- **Android** compares the address with the laptops the user linked. Pairing only decides whether a
  single nearby laptop is linked without asking.
- **iOS** never tells an app a Bluetooth address, so it remembers the whole UUID.

## Service

The advertised UUID is also the primary service, with two characteristics:

| Characteristic | UUID | Properties | Value |
| --- | --- | --- | --- |
| Heartbeat | `DE5C3A7E-6B1D-4F0B-9C27-000000000000` | notify | 1 byte, a counter that wraps |
| Name | `DE5C3A7E-6B1D-4F0C-9C27-000000000000` | read | The computer's name, UTF-8 |

While at least one phone subscribes to Heartbeat, the computer notifies every 2 seconds. iOS suspends
apps in the background and wakes them for a notification, which gives Deskmate the moment it needs to
read the signal strength. Android uses advertisements only for locking and opening. While setup or
the laptop list is searching, it connects briefly to a computer that is not paired to read its Name.

Neither characteristic needs pairing or encryption. The computer keeps advertising while a phone is
connected, so several phones can use one computer.

## Stopping

A computer cannot end a phone's connection to its service; only the phone can disconnect. So when
Deskmate pauses, quits or the computer sleeps, the computer must remove its service. The Mac app stops
advertising and removes all its services before it pauses or sleeps, and its service disappears when
the process exits. A connected phone then sees the service go away and hangs up. A computer that only
stopped advertising while keeping the service would leave the phone connected and believing the
computer is still nearby.

## Privacy

Anyone nearby can read the advertised address, and it does not change. The computer's name is readable
by anyone who connects.
