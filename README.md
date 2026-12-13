# Four Swords Link

**Play _The Legend of Zelda: Four Swords_ (GBA) online with 1–3 friends. Each player uses their own Android phone, from their own home.**

[Leer en español](README.es.md)

> You need your **own original copy** of the game. This project does **not** include, download or link to any ROM or BIOS.
> Each player dumps their own cartridge (*A Link to the Past & Four Swords*) and loads that file into the app.
> All players must have the same version of the game. The app checks this with a fingerprint (SHA-1).

---

## What is this?

*Four Swords* is the multiplayer adventure that came with *A Link to the Past* on the Game Boy Advance. On real hardware it
needs 2–4 GBAs, 2–4 cartridges and link cables, all in the same room. This app replaces the cables with the internet:

- Each phone runs an emulator with **all four linked GBAs inside it**, joined by an emulated link cable.
- Each player sees and controls **their own** GBA screen, full-screen. You can play with touch controls or a Bluetooth/USB gamepad.
- **Only button presses travel over the network**, a few bytes every two frames. Video and audio never do. That keeps
  data use tiny and the picture perfect, even on mobile data.

Other GBA games that use the link cable for multiplayer may also work, but the app was designed and tested with *Four Swords*.

## How it works

### Emulation
The emulator core is [**mgba-splitscreen**](https://github.com/Spuds0588/mgba-splitscreen), a libretro fork of
[mGBA](https://mgba.io) (MPL-2.0). It runs 2–4 GBAs in one process, joined by an emulated link cable in SIO multiplayer mode.
This repository includes it, unmodified, as a git submodule in `core-src/`.

On top of the core sits a small libretro frontend written in C (`native/fsfront.c`). It does five things:
- loads the core;
- steps it every frame;
- picks which player's screen to show;
- handles the battery saves;
- computes a checksum of the emulator state.

A JNI bridge (`native/jni.c`) draws the frames on an Android `Surface` and passes audio and input to and from the Kotlin app.

### Online play: deterministic input lockstep
The emulation is deterministic. With the same ROM, the same saves and the same inputs, every phone produces exactly the
same game, frame by frame. So instead of streaming the game, the phones only share their inputs:

1. Every frame, your phone reads your buttons and schedules them a few frames ahead. This is the **input delay**, and the host chooses it.
2. It sends them to the other players in packets that cover 2 frames: `[type][player][frame u32][buttons u16][buttons u16]`.
3. A frame is only emulated once the buttons of **every** player for that frame have arrived. If someone's packets are
   late, everyone waits a moment instead of drifting apart.
4. Every 240 frames (4 seconds), each phone sends a checksum of its emulator state. If two checksums ever differ, the app
   warns about a **desync** so the game never drifts apart without anyone noticing.

All four GBAs run on every phone, so nobody acts as the game server. The host only chooses the settings and says "go".

### Rooms server
Players find each other through a tiny relay that runs on **Cloudflare Workers + Durable Objects** (`server/worker.js`).
The host creates a room and gets a 4-letter code, and friends type that code to join. The server:

- assigns seats (seat 0 is the host) and sends everyone the player list;
- turns players away if their ROM fingerprint or app version differs, if their name is already taken, or if the room is full;
- relays input and checksum packets between players over WebSocket;
- tells everyone when somebody leaves.

The server stores nothing. Apart from the button packets, the only game data it passes along are the battery saves the
host sends at the start (see below).

### Starting a game
1. The host taps **Start**. The host's phone sends the settings and each seat's battery save (gzip + base64).
2. Every phone loads the ROM, writes those saves, resets the four GBAs and replies "ready".
3. The host sends "go", and all phones start together from frame 0.

The game always boots from a clean reset, never from a savestate. Loading a savestate in the middle of a link-cable
session breaks the core's link timing, and *Four Swords* drops the connection about a minute later.

### Saves
In-game progress (the cartridge's battery save) is stored **by player name**. After each session, every phone keeps a
copy of everyone's saves. That way anyone in the group can host next time and everyone keeps their own progress.
Use the same name every time you play.

## Requirements

- Android 7.0 (API 24) or newer, on ARM64, ARMv7 or x86_64.
- Your own dump of *The Legend of Zelda: A Link to the Past & Four Swords* (`.gba`). All players need the same region and
  revision. Tested with the European release (game code `AZLP`).
- An internet connection, Wi-Fi or mobile data. Each phone uses only a few KB/s.
- No GBA BIOS needed.

## How to play

1. Build the APK with your own rooms server (see [Setting up your group](#setting-up-your-group)), install it and open it.
2. Tap **Load my ROM** and pick your `.gba` file. The app copies it into its private storage.
3. Type your player name.
4. One player taps **Create room** and shares the 4-letter code. The others tap **Join a room** and enter it.
5. When everyone is in, the host taps **Start**.
6. In *Four Swords*: choose a language → enter a name → pick *Four Swords* → wait at the connection screen → pick a stage.

**Known quirk:** if the game gets stuck on *"Connecting the GBA systems…"*, player 1 presses **B** and then **START**.
This is a known issue in the core, and the lobby reminds you of it.

Under **Controls** you can remap any gamepad and adjust the size and opacity of the touch controls. The rooms server
address can also be changed there.

The app is in **English and Spanish**. By default it follows the system language, and you can switch from the main screen.

## Setting up your group

**There is no ready-made APK and no public server.** Each group of friends sets up its own, for free:

1. **Rooms server.** One person creates a free [Cloudflare](https://dash.cloudflare.com/sign-up) account and deploys
   `server/` with `npx wrangler deploy`. You get an address like `wss://fourswords-rooms.<your-subdomain>.workers.dev`.
2. **Build.** Put that address in `android/local.properties` as `roomsServer=wss://…` and build the APK (below).
3. **Share.** Send that same APK to the other players. Everyone must use the same build.

Using an AI coding agent (Claude Code, Codex, Cursor…)? Open the repo and ask it to *"set this up for me"*:
[`AGENTS.md`](AGENTS.md) has step-by-step instructions for it.

## Building

```bash
git clone --recursive https://github.com/unravelpig/four-swords-link.git
cd four-swords-link/android
NDK=/path/to/ndk ./native-build.sh   # builds the core + JNI library with the Android NDK
./gradlew assembleRelease            # needs JDK 17 and roomsServer in local.properties → app/build/outputs/apk/release/
```

The release build is signed with a local debug keystore (`~/.config/.android/debug.keystore`). Change `signingConfigs`
in `android/app/build.gradle.kts` to use your own key.

`native/test_desktop.c` and `native/script_desktop.c` are Linux test benches used to check determinism. They run the
four GBAs from different players' points of view and compare state checksums over thousands of frames.

The build reads the rooms server address from `roomsServer` in `android/local.properties` and stops if it is missing.
Players can still change it later in the app under **Controls**.
`node server/test_rooms.mjs wss://…` simulates four clients against your server.

## Project layout

| Path | What it is |
|---|---|
| `android/` | The Android app (Kotlin, AppCompat). `native-build.sh` builds the native part. |
| `native/` | libretro frontend, JNI bridge and desktop test benches (C) |
| `core-src/` | mgba-splitscreen core (git submodule, MPL-2.0) |
| `server/` | Cloudflare Worker for the rooms + test script |
| `art/` | Icon and artwork sources |
| `docs/` | Development notes (Spanish) |

## Tests done

- **Determinism:** with four linked GBAs, the views of players 1, 3 and 4 gave identical state checksums for
  24,540 frames of real *Four Swords* gameplay.
- **Performance:** four GBAs take about 0.7 ms per frame on a desktop CPU.
- **Network:** two Android devices in the same room through Cloudflare:
  - inputs crossed the network;
  - 35+ consecutive sync checks matched;
  - a player leaving was shown to the others;
  - player-to-player round trip was ~26 ms.
- **Server:** room creation, wrong ROM rejected, full room, duplicate names, leave notifications.
- Played for real on Android phones over the internet.

## Limitations

- Savestates are off on purpose (see *Starting a game*). Progress is kept through the game's own save.
- If one player's connection stalls, everyone pauses until it recovers. That is the price of perfect sync.
- One ROM loaded at a time.

## Legal

This project is not affiliated with or endorsed by Nintendo. *The Legend of Zelda* and *Four Swords* are trademarks of
Nintendo. The app contains no Nintendo code or assets. You must own the game and make your own backup to use it.

The app's own code is released under the [MIT License](LICENSE). The emulator core (mgba-splitscreen / mGBA) is under the
Mozilla Public License 2.0. The fonts (Cinzel, Press Start 2P) are under the SIL Open Font License.
