# Instructions for AI coding agents

You are helping someone build and run **Four Swords Link**, an Android app for playing *The Legend of Zelda: Four Swords*
(GBA) online with 2–4 players. Read `README.md` for how it works. This file tells you what to do, step by step.

## Ground rules

- **Never download, look for or provide ROMs or BIOS files.** The user must supply their own dump of their own cartridge
  (*The Legend of Zelda: A Link to the Past & Four Swords*, `.gba`). The ROM is loaded at runtime from the phone; the build
  does not need it.
- There is **no prebuilt APK** and no public rooms server. Every group of friends deploys **their own** free Cloudflare
  Worker and builds the APK with its address. All players in a group must install the **same** build (same server, same
  app version).
- Don't commit the user's server address, keystores or `local.properties`. They are gitignored.

## 1. Deploy the rooms server (Cloudflare, free plan)

The user needs a Cloudflare account (free). Then, from `server/`:

```bash
cd server
npx wrangler login        # opens the browser; the user signs in themselves
npx wrangler deploy       # uses server/wrangler.toml: Worker "fourswords-rooms" + Durable Object ROOMS (class Room)
```

Wrangler prints the URL, e.g. `https://fourswords-rooms.<subdomain>.workers.dev`. If the account has no workers.dev
subdomain yet, wrangler asks to create one; let the user choose it. The app needs the **WebSocket** form of that URL:
`wss://fourswords-rooms.<subdomain>.workers.dev`.

Optional check (Node 22+): `node server/test_rooms.mjs wss://fourswords-rooms.<subdomain>.workers.dev` simulates
four players. It should print the room code, the seats and round-trip times without errors.

## 2. Put the server address in the build

Add it to `android/local.properties` (create the file if needed; it is gitignored):

```properties
sdk.dir=/path/to/Android/Sdk
roomsServer=wss://fourswords-rooms.<subdomain>.workers.dev
```

The build fails with a clear message if `roomsServer` is missing or still the placeholder. Players can also change the
server later in the app under **Controls**, but baking it in means nobody has to type it.

## 3. Build the native library

Requirements: Android SDK, Android NDK (tested with r29), CMake ≥ 3.22, Ninja. The core is a git submodule; make sure it
is checked out:

```bash
git submodule update --init --recursive
cd android
NDK=/path/to/android-ndk ./native-build.sh                # all ABIs: arm64-v8a armeabi-v7a x86_64
# ABIS=arm64-v8a NDK=... ./native-build.sh                # only the ABI you need (faster)
```

It writes `android/app/src/main/jniLibs/<abi>/libfsjni.so` (core + frontend linked into one library).

## 4. Build the APK

```bash
cd android
export JAVA_HOME=/path/to/jdk-17
./gradlew assembleRelease
```

Output: `android/app/build/outputs/apk/release/app-release.apk`.

Signing: `android/app/build.gradle.kts` has a `signingConfigs { create("sideload") … }` block pointing at a debug
keystore in the original author's home folder. Point it at the user's own keystore (or create one with `keytool`).
**Every player's APK must be signed with the same key** to be able to update over each other's installs. Simplest:
one person builds once and shares the same APK file with the group.

## 5. Install and play

Install the APK on each phone (allow "install unknown apps"). In the app: **Load my ROM** → pick the `.gba` →
type a name → one player **Create room**, the others **Join a room** with the 4-letter code → host taps **Start**.
If *Four Swords* hangs on "Connecting the GBA systems…", player 1 presses B, then START.

## Troubleshooting

| Symptom | Cause / fix |
|---|---|
| "Your ROM is not the same as the host's" | Players have different dumps/regions. All need the identical file (same SHA-1). |
| "Different app version" | Rebuild/reinstall so everyone has the same APK. |
| Can't connect / room not found | Wrong `roomsServer` (must start with `wss://`), Worker not deployed, or the code was mistyped. |
| "Desync" warning | Rare; restart the session. Make sure nobody is using a modified build. |
| `native-build.sh` fails | Check `NDK` path, CMake/Ninja installed, submodule checked out. |

## Repo map

`android/` app (Kotlin) · `native/` C frontend + JNI · `core-src/` mgba-splitscreen (submodule, MPL-2.0) ·
`server/` Cloudflare Worker · `docs/dev-notes.es.md` development log (Spanish).
