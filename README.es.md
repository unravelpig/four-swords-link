# Four Swords Link (Cuatro Espadas)

**Juega a _The Legend of Zelda: Four Swords_ (GBA) online con 1–3 amigos. Cada uno juega con su propio móvil Android y desde su casa.**

[Read in English](README.md)

> Necesitas tu **propia copia original** del juego. Este proyecto **no** incluye, descarga ni enlaza ninguna ROM ni BIOS.
> Cada jugador hace el volcado de su propio cartucho (*A Link to the Past & Four Swords*) y carga ese archivo en la app.
> Todos los jugadores deben tener la misma versión del juego. La app lo comprueba con una huella (SHA-1).

---

## ¿Qué es?

*Four Swords* es la aventura multijugador que venía con *A Link to the Past* en Game Boy Advance. En la consola real hacen
falta de 2 a 4 GBA, de 2 a 4 cartuchos y cables link, todo en la misma habitación. Esta app cambia los cables por internet:

- Cada móvil ejecuta un emulador con **las cuatro GBA conectadas dentro**, unidas por un cable link emulado.
- Cada jugador ve y controla **su propia** pantalla de GBA, a pantalla completa. Se puede jugar con controles táctiles o con un mando Bluetooth/USB.
- **Por la red solo viajan los botones pulsados**, unos pocos bytes cada dos fotogramas. Nunca viajan vídeo ni audio. Así
  se gastan poquísimos datos y la imagen sale perfecta, incluso con datos móviles.

Otros juegos de GBA con multijugador por cable link pueden funcionar, pero la app se diseñó y probó con *Four Swords*.

## Cómo funciona

### Emulación
El núcleo del emulador es [**mgba-splitscreen**](https://github.com/Spuds0588/mgba-splitscreen), un fork libretro de
[mGBA](https://mgba.io) (MPL-2.0). Ejecuta de 2 a 4 GBA en un solo proceso, unidas por un cable link emulado en modo multijugador SIO.
Este repositorio lo incluye sin modificar como submódulo de git en `core-src/`.

Encima del núcleo hay un pequeño frontend libretro en C (`native/fsfront.c`). Hace cinco cosas:
- carga el núcleo;
- lo avanza cada fotograma;
- elige qué pantalla de jugador mostrar;
- gestiona las partidas guardadas;
- calcula una suma de comprobación del estado del emulador.

Un puente JNI (`native/jni.c`) pinta los fotogramas en una `Surface` de Android y conecta audio y controles con la app en Kotlin.

### Juego online: lockstep determinista por entradas
La emulación es determinista. Con la misma ROM, las mismas partidas guardadas y los mismos botones, todos los móviles
producen exactamente la misma partida, fotograma a fotograma. Por eso, en lugar de retransmitir el juego, los móviles
solo comparten los botones:

1. Cada fotograma, tu móvil lee tus botones y los programa unos fotogramas por delante. Es el **retraso de entrada**, y lo elige el anfitrión.
2. Los envía a los demás en paquetes que cubren 2 fotogramas: `[tipo][jugador][fotograma u32][botones u16][botones u16]`.
3. Un fotograma solo se emula cuando han llegado los botones de **todos** los jugadores para ese fotograma. Si a alguien
   le llegan tarde los paquetes, todos esperan un momento en vez de desincronizarse.
4. Cada 240 fotogramas (4 segundos), cada móvil envía una suma de comprobación de su estado. Si alguna vez no coinciden,
   la app avisa de una **desincronización**, así la partida nunca se separa sin que nadie se entere.

Las cuatro GBA corren en todos los móviles, así que ninguno hace de servidor del juego. El anfitrión solo elige
los ajustes y da la salida.

### Servidor de salas
Los jugadores se encuentran a través de un pequeño repetidor en **Cloudflare Workers + Durable Objects** (`server/worker.js`).
El anfitrión crea una sala y recibe un código de 4 letras, y los demás lo escriben para unirse. El servidor:

- reparte los asientos (el 0 es el anfitrión) y envía a todos la lista de jugadores;
- no deja entrar a quien tenga otra huella de ROM u otra versión de la app, a quien repita un nombre ya usado ni a nadie si la sala está llena;
- reenvía entre jugadores los paquetes de botones y de comprobación, por WebSocket;
- avisa a todos cuando alguien se va.

El servidor no guarda nada. Aparte de los paquetes de botones, los únicos datos de juego que pasan por él son las partidas
guardadas que el anfitrión envía al empezar (ver abajo).

### Empezar una partida
1. El anfitrión pulsa **Empezar**. Su móvil envía los ajustes y la partida guardada de cada asiento (gzip + base64).
2. Todos los móviles cargan la ROM, escriben esas partidas, reinician las cuatro GBA y responden "listo".
3. El anfitrión da la salida y todos empiezan juntos desde el fotograma 0.

La partida siempre arranca desde un reinicio limpio, nunca desde un estado guardado (savestate). Cargar un savestate
en mitad de una sesión con cable link estropea los tiempos del enlace en el núcleo, y *Four Swords* corta la conexión
más o menos un minuto después.

### Partidas guardadas
El progreso del juego (la partida guardada del cartucho) se guarda **por nombre de jugador**. Al acabar cada sesión,
todos los móviles se quedan con una copia de las partidas de todos. Así cualquiera del grupo puede ser anfitrión la
próxima vez y cada uno recupera la suya. Usad siempre el mismo nombre.

## Requisitos

- Android 7.0 (API 24) o superior, en ARM64, ARMv7 o x86_64.
- Tu propio volcado de *The Legend of Zelda: A Link to the Past & Four Swords* (`.gba`). Todos necesitáis la misma región
  y revisión. Probado con la versión europea (código `AZLP`).
- Conexión a internet, wifi o datos móviles. Cada móvil gasta solo unos pocos KB/s.
- No hace falta BIOS de GBA.

## Cómo se juega

1. Compila el APK con tu propio servidor de salas (ver [Preparar vuestro grupo](#preparar-vuestro-grupo)), instálalo y ábrelo.
2. Pulsa **Cargar mi ROM** y elige tu archivo `.gba`. La app lo copia en su almacenamiento privado.
3. Escribe tu nombre.
4. Un jugador pulsa **Crear sala** y comparte el código de 4 letras. Los demás pulsan **Unirme a una sala** y lo escriben.
5. Cuando estéis todos, el anfitrión pulsa **Empezar**.
6. En *Four Swords*: elige idioma → escribe un nombre → elige *Four Swords* → espera en la pantalla de conexión → elige fase.

**Fallo conocido:** si el juego se queda en *«Conectando las consolas GBA…»*, el jugador 1 pulsa **B** y luego **START**.
Es un fallo conocido del núcleo, y la sala lo recuerda.

En **Controles** puedes reasignar los botones de cualquier mando y ajustar el tamaño y la opacidad de los controles
táctiles. Ahí también se puede cambiar la dirección del servidor de salas.

La app está en **inglés y español**. Por defecto sigue el idioma del sistema, y se puede cambiar desde la pantalla principal.

## Preparar vuestro grupo

**No hay APK ya hecho ni servidor público.** Cada grupo de amigos monta el suyo, gratis:

1. **Servidor de salas.** Una persona crea una cuenta gratuita de [Cloudflare](https://dash.cloudflare.com/sign-up) y
   despliega `server/` con `npx wrangler deploy`. Obtendrás una dirección como `wss://fourswords-rooms.<tu-subdominio>.workers.dev`.
2. **Compilar.** Pon esa dirección en `android/local.properties` como `roomsServer=wss://…` y compila el APK (abajo).
3. **Compartir.** Pasa ese mismo APK al resto de jugadores. Todos tienen que usar la misma compilación.

¿Usas un agente de IA para programar (Claude Code, Codex, Cursor…)? Abre el repositorio y pídele *«móntamelo»*:
[`AGENTS.md`](AGENTS.md) tiene las instrucciones paso a paso para él.

## Compilar

```bash
git clone --recursive https://github.com/unravelpig/four-swords-link.git
cd four-swords-link/android
NDK=/ruta/al/ndk ./native-build.sh   # compila el núcleo + la librería JNI con el NDK de Android
./gradlew assembleRelease            # necesita JDK 17 y roomsServer en local.properties → app/build/outputs/apk/release/
```

La versión release se firma con un keystore de depuración local (`~/.config/.android/debug.keystore`). Cambia
`signingConfigs` en `android/app/build.gradle.kts` para usar tu propia clave.

`native/test_desktop.c` y `native/script_desktop.c` son bancos de pruebas para Linux que comprueban el determinismo.
Ejecutan las cuatro GBA desde el punto de vista de distintos jugadores y comparan las sumas de comprobación durante miles de fotogramas.

La compilación lee la dirección del servidor de salas de `roomsServer` en `android/local.properties` y se detiene si falta.
Los jugadores pueden cambiarla después en la app, en **Controles**.
`node server/test_rooms.mjs wss://…` simula cuatro clientes contra tu servidor.

## Estructura

| Ruta | Qué es |
|---|---|
| `android/` | La app Android (Kotlin, AppCompat). `native-build.sh` compila la parte nativa. |
| `native/` | Frontend libretro, puente JNI y bancos de prueba de escritorio (C) |
| `core-src/` | Núcleo mgba-splitscreen (submódulo de git, MPL-2.0) |
| `server/` | Worker de Cloudflare para las salas + script de pruebas |
| `art/` | Fuentes del icono y los gráficos |
| `docs/` | Notas de desarrollo |

## Pruebas realizadas

- **Determinismo:** con cuatro GBA enlazadas, las vistas de los jugadores 1, 3 y 4 dieron sumas de comprobación
  idénticas durante 24 540 fotogramas de partida real de *Four Swords*.
- **Rendimiento:** las cuatro GBA tardan unos 0,7 ms por fotograma en un procesador de escritorio.
- **Red:** dos dispositivos Android en la misma sala a través de Cloudflare:
  - los botones cruzaron la red;
  - más de 35 comprobaciones de sincronía seguidas coincidieron;
  - la salida de un jugador se mostró a los demás;
  - el tiempo de ida y vuelta entre jugadores fue de unos 26 ms.
- **Servidor:** creación de salas, ROM distinta rechazada, sala llena, nombres repetidos, avisos de salida.
- Probado jugando de verdad en móviles Android por internet.

## Limitaciones

- Los savestates están desactivados a propósito (ver *Empezar una partida*). El progreso se guarda con la partida del propio juego.
- Si la conexión de un jugador se atasca, todos se pausan hasta que se recupera. Es el precio de la sincronía perfecta.
- Solo se carga una ROM a la vez.

## Aviso legal

Este proyecto no está afiliado a Nintendo ni cuenta con su aprobación. *The Legend of Zelda* y *Four Swords* son marcas
de Nintendo. La app no contiene código ni recursos de Nintendo. Para usarla tienes que tener el juego y hacer tu propia copia de seguridad.

El código propio de la app se publica con [licencia MIT](LICENSE). El núcleo del emulador (mgba-splitscreen / mGBA) usa
la Mozilla Public License 2.0. Las fuentes (Cinzel, Press Start 2P) usan la SIL Open Font License.
