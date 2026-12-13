# GBA Link Online (Four Swords online en Android)

App Android para jugar a **The Legend of Zelda: Four Swords** (y otros juegos GBA con cable link)
de 2 a 4 jugadores, cada uno en su móvil y en su casa.

- Emulación: núcleo libretro **mgba-splitscreen** (fork de mGBA, MPL-2.0) → `core-src/`
  (https://github.com/Spuds0588/mgba-splitscreen). Ejecuta 2–4 GBA enlazadas por cable link emulado.
- Online: **lockstep por retraso de botones**. Cada móvil emula las 4 GBA y solo viajan los botones
  (10 bytes cada 2 fotogramas). Cada jugador necesita **su propia ROM** (la misma versión: se comprueba la huella SHA-1).
- Servidor de salas: Cloudflare Worker + Durable Object `fourswords-rooms`
  → `wss://<tu-worker>.<tu-subdominio>.workers.dev` (código en `server/worker.js`).

## Estructura
| Ruta | Qué es |
|---|---|
| `native/fsfront.c/.h` | Frontend libretro mínimo (carga, fotogramas, vista por jugador, guardados, CRC de estado) |
| `native/jni.c` | Puente JNI (pinta en `ANativeWindow`, audio, etc.) |
| `native/test_desktop.c` | Banco de pruebas de determinismo en Linux |
| `android/` | App (Kotlin, sin Compose). `native-build.sh` compila el núcleo + JNI con el NDK |
| `server/` | Worker de Cloudflare + `test_rooms.mjs` (prueba con 4 clientes simulados) |
| `testroms/` | ROMs libres de prueba (jsmolka/gba-tests, afska/gba-link-connection, MIT) |

## Compilar
```bash
cd android
./native-build.sh                      # NDK en ~/Data/android-sdk-extra/ndk/29.0.14206865
export JAVA_HOME=$(mise where java@temurin-17)
./gradlew assembleRelease              # → app/build/outputs/apk/release/app-release.apk
```

## Protocolo
- `wss://…/room/CODE?v=1&name=…&sha=…[&create=1]` → el servidor asigna asiento (0 = anfitrión) y manda `roster`.
- Anfitrión: `{t:"start", slots, names, delay, fsAssist, saves:[gzip base64 por asiento]}`.
- Todos: cargan la ROM, escriben las partidas guardadas, *reset* → `{t:"ready"}`; el anfitrión manda `{t:"go"}`.
  (No se envía un savestate: cargar un estado a mitad rompe el estado del cable link; arrancar desde cero es determinista.)
- Binario `[1][jugador][fotograma u32][botones u16][botones u16]` = botones para 2 fotogramas.
- Binario `[3][jugador][fotograma u32][crc u32]` cada 240 fotogramas → detección de desincronización.

## Pruebas hechas
- Determinismo: 3 vistas distintas (P1/P3/P4) dan el mismo CRC de estado durante 3600 fotogramas
  con `LinkCable_basic` y `LinkCable_stress` (4 GBA enlazadas, "Players: 4").
- Rendimiento: 4 GBA = ~0,7 ms/fotograma en el PC.
- Servidor: salas, ROM distinta rechazada, sala llena, aviso de salida; RTT jugador→jugador ~26 ms.
- Android (2 emuladores x86_64, misma sala vía Cloudflare): las entradas cruzan la red, 35+ comprobaciones
  de sincronía (CRC cada 240 fotogramas) iguales en ambos, y si el anfitrión sale el otro ve "X se ha desconectado".
- APK listo: `GBALinkOnline.apk` (arm64, armv7, x86_64; ~7 MB).
- Four Swords real (EUR, AZLP), 4 GBA en el PC con `native/script_desktop.c` + `native/fs_walkthrough.txt`:
  idioma → nombre → Four Swords → intro → **conexión** → elegir fase → los 4 Links jugando, cada uno con su mando.
  Estado idéntico viendo la pantalla de P1, P3 o P4 durante 24 540 fotogramas.
  **Truco necesario**: si se queda en «Conectando las consolas GBA…», P1 pulsa B y luego START (fallo conocido del
  core, ver `core-src/to-do.md`). La app lo explica en la sala. La «ayuda FS» del core no hace nada útil → casilla oculta.

## v1.1 (2026-12-13)
- Diseño nuevo «Cuatro Espadas» (Cinzel/Press Start 2P, OFL; icono propio en `art/`). Pantallas respetan barra de estado/notch.
- Partidas guardadas por **nombre de jugador** (`RomStore.storePlayer`): todos los móviles guardan las de todos → cualquiera puede ser anfitrión. El servidor rechaza nombres repetidos en una sala.
- Audio: `AudioOut` (remuestreo a la frecuencia nativa + control dinámico ±0,5 %, colchón 60 ms). Vídeo en hilo aparte + mezcla de fotogramas (quita el parpadeo de sombras).
- Estados guardados (savestates) descartados: al recargar, el core no restaura bien los tiempos del SIO/sonido y FS da «error de conexión» ~1 min después (probado con `script_desktop` LOAD/SAVE).
