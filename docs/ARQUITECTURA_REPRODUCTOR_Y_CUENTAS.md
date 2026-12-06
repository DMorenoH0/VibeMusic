# Arquitectura real de reproducción y cuentas: OpenTune → VibeMusic

Estudio realizado el **6 de diciembre de 2026** sobre dos bases de código
reales:

- **OpenTune** (`justshivv/Opentune`), clonado en
  `C:\Users\david\AppData\Local\Temp\opencode\opentune`, commit **`0eff07f`**,
  `versionName = "1.1.0"`, `versionCode = 47`. Se usa **solo como referencia**:
  el proyecto es **GPL-3.0** y no se copia código.
- **VibeMusic 3.2.0**, repositorio
  `C:\Users\david\Downloads\VibeMusic\VibeMusic`, commit base **`abaa556`**.

El objetivo no es describir «cómo debería funcionar» una app de música, sino
**qué hace exactamente OpenTune**, con nombres de archivo y función, y **qué
tiene y qué le falta a VibeMusic** para llegar al mismo modelo sin romper sus
reglas: Audius como única fuente de audio completo, YouTube y Spotify solo como
metadatos, importación y reproducción oficial, y ninguna extracción no
autorizada.

## Convenciones de evidencia

Cada afirmación importante lleva una etiqueta:

- **[VERIFICADO EN CÓDIGO]** confirmado leyendo el archivo indicado del clon de
  OpenTune o del repositorio de VibeMusic.
- **[DOCUMENTADO POR OPENTUNE]** aparece en comentarios, README o docs del
  proyecto, pero no se pudo comprobar su comportamiento en ejecución.
- **[INFERIDO]** deducido del flujo de código, sin una prueba de extremo a
  extremo.
- **[SIN VERIFICAR]** requiere credenciales, dispositivo físico, hardware
  Bluetooth/Cast o servicios externos que no estaban disponibles.

> **Límite legal de este documento.** No se extraen credenciales, no se
> interceptan contraseñas, no se reutilizan sesiones de terceros, no se
> saltan protecciones de DRM y no se describe cómo descargar audio de YouTube
> o Spotify. Los endpoints internos de Spotify que usa OpenTune se documentan
> **como lo que son**, no como API oficial recomendada.

---

## 0. Resumen ejecutivo

1. **OpenTune separa identidad, catálogo, biblioteca, recomendación, fuente de
   audio y motor de reproducción.** La cola guarda `videoId` + metadatos, no
   una URL de audio. La URL se resuelve al reproducir y se cachea por id.
   **[VERIFICADO EN CÓDIGO]**
2. **La pieza central es `PlaybackService`**, un `MediaLibraryService` con un
   `ExoPlayer` principal, una `MediaLibrarySession` y un `MediaController`
   expuesto por `PlayerConnection`. **[VERIFICADO EN CÓDIGO]**
3. **La continuidad al cambiar de canción o de calidad no depende de un solo
   truco**: combina precarga de ExoPlayer, `warmNeighbours`, `AudioCache`,
   crossfade de dos reproductores y un «puente» de audio para cambiar de
   stream sin silencio. **[VERIFICADO EN CÓDIGO]**
4. **La cola se persiste en `filesDir/queue.json`**, máximo 200 canciones, con
   índice, posición, shuffle, repeat y «nivel» de cada canción (lista, añadida
   a mano, autoplay). Se restaura **pausada** y sin preparar. **[VERIFICADO EN
   CÓDIGO]**
5. **La cuenta de YouTube Music de OpenTune es una cookie de Google capturada
   por un WebView**, no OAuth. `AccountStore` guarda varias cuentas y
   `Innertube` firma cada petición con `SAPISIDHASH`. **[VERIFICADO EN
   CÓDIGO]**
6. **La cookie no identifica por sí sola al canal**: `Innertube` lee el
   `SessionScope` (quién actúa, `pageId`, `dataSyncId`, `authUser`, versión de
   cliente) y lo aplica a las peticiones. **[VERIFICADO EN CÓDIGO]**
7. **Sin cuenta, OpenTune reproduce y busca como invitado**, pero la
   biblioteca personal, los «me gusta», el historial de la cuenta y las listas
   privadas no están disponibles. **[VERIFICADO EN CÓDIGO] + [INFERIDO]**
8. **Spotify en OpenTune no reproduce audio de Spotify.** Se usa para leer
   listas públicas (embed), la biblioteca del usuario (GraphQL interno del web
   player), recomendaciones y likes; después cada canción se busca en YouTube
   Music. **[VERIFICADO EN CÓDIGO]**
9. **VibeMusic ya tiene una base sólida**: Media3 + `MediaSessionService`,
   `PlayerController` único, sesión persistida, Room v4, Audius como proveedor
   completo y un motor de coincidencias razonable. **Lo que falta es la capa
   intermedia**: `PlaybackProvider`/resolución, cola con identidad de
   proveedor, recuperación, precarga, caché y una integración de cuenta
   oficial. **[VERIFICADO EN CÓDIGO]**
10. **La evolución segura es aditiva**: primero consolidar el motor, después
    separar proveedores, luego cola/sesión, resolución/recuperación,
    coincidencias, YouTube Music, Spotify autorizado y sincronización. Cada
    paso con pruebas y build Debug/Release. **[INFERIDO]**

---

## 1. Método y mapa de código

### 1.1 Módulos de OpenTune

`settings.gradle.kts` incluye `:app`, `:core`, `:tv`, `:wear` y `:desktop`
**[VERIFICADO EN CÓDIGO]**. La reproducción y los datos viven en `:core`; la UI
de teléfono, el login WebView y la actividad de conexión de Spotify viven en
`:app`.

| Ruta | Papel |
|---|---|
| `core/src/main/java/com/opentune/playback/PlaybackService.kt` | Servicio, `ExoPlayer`, sesión, cola, errores, calidad, crossfade, historial, notificación. |
| `core/src/main/java/com/opentune/playback/PlayerConnection.kt` | Puente `MediaController` ↔ UI; estado, buffering, comandos. |
| `core/src/main/java/com/opentune/playback/SongSources.kt` | `DataSource` de la sesión: resuelve `opentune://track/<id>`, cachea y sirve ficheros. |
| `core/src/main/java/com/opentune/playback/MediaItems.kt` | `Song` ↔ `MediaItem`, URIs `opentune://`, rangos, tiers de cola. |
| `core/src/main/java/com/opentune/playback/QueueStore.kt` | Persistencia JSON de la cola. |
| `core/src/main/java/com/opentune/playback/QueueTimeline.kt` | Orden reproducible, repetición y cola manual. |
| `core/src/main/java/com/opentune/playback/Autoplay.kt` | Cuándo y cómo ampliar la cola con radio. |
| `core/src/main/java/com/opentune/playback/SmartShuffle.kt` | Mezcla ponderada por gusto/artista. |
| `core/src/main/java/com/opentune/playback/Crossfade.kt` | Segundo reproductor para mezclar canciones. |
| `core/src/main/java/com/opentune/playback/AudioCache.kt` | `SimpleCache` LRU de Media3. |
| `core/src/main/java/com/opentune/playback/CarLibrary.kt` | Árbol navegable para Android Auto. |
| `core/src/main/java/com/opentune/data/innertube/Innertube.kt` | Cliente YouTube Music/YouTube, firma, sesión, browse, rate, playlists. |
| `core/src/main/java/com/opentune/data/innertube/StreamResolver.kt` | `videoId` → URL reproducible, motores y probe. |
| `core/src/main/java/com/opentune/data/account/AccountStore.kt` | Cuentas, cookies, perfil, cambio y cierre. |
| `core/src/main/java/com/opentune/data/history/History.kt` | Historial local y fusión con el de la cuenta. |
| `core/src/main/java/com/opentune/data/history/AccountHistory.kt` | Lectura periódica del historial de la cuenta. |
| `core/src/main/java/com/opentune/data/spotify/Spotify.kt` | Enlaces y embed público de Spotify. |
| `core/src/main/java/com/opentune/data/spotify/SpotifyWebPlayer.kt` | Tokens y GraphQL interno del web player. |
| `core/src/main/java/com/opentune/data/spotify/SpotifyLibrary.kt` | Listas, mixes y likes vía web player. |
| `core/src/main/java/com/opentune/data/spotify/SpotifySync.kt` | Sincronización de listas de Spotify a la biblioteca local. |
| `core/src/main/java/com/opentune/data/spotify/SpotifyLikes.kt` | «Me gusta» de OpenTune → Spotify. |
| `core/src/main/java/com/opentune/data/reco/SpotifyRadio.kt` | Radio/recomendaciones de Spotify. |
| `core/src/main/java/com/opentune/data/spotify/PlaylistImport.kt` | Coincidencia Spotify → YouTube Music. |
| `app/src/main/java/com/opentune/ui/account/LoginScreen.kt` | WebView de login de Google/YouTube Music. |
| `app/src/main/java/com/opentune/ui/spotify/SpotifyConnectActivity.kt` | WebView de login de Spotify. |
| `app/src/main/java/com/opentune/ui/spotify/SpotifyConnection.kt` | Estado de conexión y orquestación de sync. |
| `app/src/main/java/com/opentune/ui/account/PairingDialogs.kt` | Emparejamiento de sesión entre dispositivos. |
| `core/src/main/java/com/opentune/data/account/SessionPairing.kt` | Cifrado AES-GCM del payload de emparejamiento. |

### 1.2 Mapa de VibeMusic 3.2.0

| Ruta | Papel actual |
|---|---|
| `app/src/main/java/com/vibemusic/app/playback/PlayerController.kt` | Conexión única al servicio, estado, cola, persistencia y restauración. |
| `app/src/main/java/com/vibemusic/app/playback/MusicPlaybackService.kt` | `MediaSessionService` + `ExoPlayer` + notificación por defecto. |
| `app/src/main/java/com/vibemusic/app/playback/PlaybackSessionStore.kt` | Snapshot JSON de cola/posición/velocidad/shuffle/repeat. |
| `app/src/main/java/com/vibemusic/app/data/MusicRepository.kt` | Catálogo local, descargas, listas, favoritos, historial. |
| `app/src/main/java/com/vibemusic/app/data/provider/MusicProvider.kt` | Interfaz de catálogo (búsqueda, artista, colección, relacionadas). |
| `app/src/main/java/com/vibemusic/app/data/provider/AudiusProvider.kt` | Implementación Audius. |
| `app/src/main/java/com/vibemusic/app/data/model/Track.kt` | Modelo de reproducción; `uri` ya viene resuelta. |
| `app/src/main/java/com/vibemusic/app/data/playlistimport/TrackMatchEngine.kt` | Coincidencia por título/artista/álbum/duración/versión. |
| `app/src/main/java/com/vibemusic/app/data/playlistimport/SpotifyPlaylistImporter.kt` | Importación con Web API oficial y `client_credentials`. |
| `app/src/main/java/com/vibemusic/app/data/playlistimport/YouTubePlaylistImporter.kt` | Importación con YouTube Data API v3. |
| `app/src/main/java/com/vibemusic/app/data/auth/GoogleAuthManager.kt` | Login Google con Credential Manager; solo perfil. |
| `app/src/main/java/com/vibemusic/app/data/youtube/YouTubeService.kt` | Búsqueda de YouTube por Data API o proxy. |
| `app/src/main/java/com/vibemusic/app/ui/screens/YouTubePlayerScreen.kt` | IFrame Player oficial en WebView, fuera de la cola. |
| `app/src/main/java/com/vibemusic/app/data/download/SongDownloadResolver.kt` | Reglas de descarga autorizada. |
| `app/src/main/java/com/vibemusic/app/data/db/VibeMusicDatabase.kt` | Room v4 y migraciones 1→2→3→4. |
| `app/src/main/java/com/vibemusic/app/viewmodel/VibeViewModel.kt` | Une catálogo, búsqueda online, reproducción y UI. |

---

## 2. Reproducción de OpenTune

### 2.1 Componentes y responsabilidades

| Componente | Responsabilidad real | Evidencia |
|---|---|---|
| `PlaybackService` | Posee el `ExoPlayer` principal, la `MediaLibrarySession`, la cola, el foco de audio, la notificación, el historial, el crossfade, la precarga y la recuperación. | `PlaybackService.kt` **[VERIFICADO EN CÓDIGO]** |
| `PlayerConnection` | `MediaController` de la UI; publica `StateFlow` de canción, cola, estado, buffering y mensajes; envía comandos. | `PlayerConnection.kt` **[VERIFICADO EN CÓDIGO]** |
| `SongSources` | `ResolvingDataSource` que convierte `opentune://track/<id>` en URL real y la envuelve en `CacheDataSource`. | `SongSources.kt` **[VERIFICADO EN CÓDIGO]** |
| `MediaItems` | Convierte `Song` en `MediaItem` con `mediaId = videoId`, URI lógica, metadatos y extras de descarga/cola. | `MediaItems.kt` **[VERIFICADO EN CÓDIGO]** |
| `StreamResolver` | `videoId` → URL de audio; elige motor, prueba bytes, cachea y permite «upgrade». | `StreamResolver.kt` **[VERIFICADO EN CÓDIGO]** |
| `QueueStore` | Guarda/restaura la cola en JSON. | `QueueStore.kt` **[VERIFICADO EN CÓDIGO]** |
| `QueueTimeline` | Calcula el orden real con repetición y elementos manuales. | `QueueTimeline.kt` **[VERIFICADO EN CÓDIGO]** |
| `Autoplay` | Decide cuándo pedir radio y con qué semilla. | `Autoplay.kt` **[VERIFICADO EN CÓDIGO]** |
| `SmartShuffle` | Ordena la mezcla con pesos y evita repeticiones. | `SmartShuffle.kt` **[VERIFICADO EN CÓDIGO]** |
| `Crossfade` | Segundo `ExoPlayer` que solapa el final de una canción con el inicio de la siguiente. | `Crossfade.kt` **[VERIFICADO EN CÓDIGO]** |
| `AudioCache` | `SimpleCache` con límite de espacio; clave por `videoId` y calidad. | `AudioCache.kt` **[VERIFICADO EN CÓDIGO]** |
| `CarLibrary` | Árbol de biblioteca para Android Auto sobre `MediaLibrarySession`. | `CarLibrary.kt` **[VERIFICADO EN CÓDIGO]** |

### 2.2 Diagrama de componentes

```mermaid
flowchart TB
    UI["UI Compose<br/>teléfono / TV / Auto"] --> PC["PlayerConnection<br/>MediaController"]
    PC --> PS["PlaybackService<br/>MediaLibraryService"]
    PS --> EX["ExoPlayer principal"]
    PS --> XF["ExoPlayer secundario<br/>Crossfade / bridge"]
    PS --> QS["QueueStore<br/>queue.json"]
    PS --> HIS["History<br/>history.json"]
    PS --> CAR["CarLibrary<br/>MediaLibrarySession"]
    PS --> SR["StreamResolver<br/>videoId → URL"]
    EX --> SRC["SongSources<br/>ResolvingDataSource"]
    SRC --> CACHE["AudioCache<br/>SimpleCache"]
    SRC --> SR
    SRC --> NET["OkHttp / googlevideo"]
    PS --> LIB["LibraryStore<br/>likes, listas, descargas"]
    PS --> ACC["AccountStore / Innertube<br/>cuenta y catálogo"]
    ACC --> YTM["YouTube Music"]
    SR --> YTM
```

**[VERIFICADO EN CÓDIGO]** para las relaciones; el detalle exacto de qué clase
crea cada objeto está en `PlaybackService.onCreate`, `SongSources` y
`PlayerConnection`.

### 2.3 Flujo completo: del toque a la restauración

1. **Toque en la UI.** La pantalla llama a `PlayerConnection` (o a un helper de
   reproducción) con una `Song` o una lista. **[VERIFICADO EN CÓDIGO]**
2. **Metadatos.** La `Song` ya contiene `videoId`, título, artista, álbum,
   duración, portada y, si procede, `artistId`/`albumName`. No contiene una URL
   de audio. **[VERIFICADO EN CÓDIGO]**
3. **Identidad de reproducción.** `Song.toMediaItem()` pone
   `mediaId = videoId` y `uri = opentune://track/<videoId>`; además guarda
   `queueTier` y extras de descarga. **[VERIFICADO EN CÓDIGO]**
4. **Cola.** El servicio inserta el `MediaItem` en el `ExoPlayer`; la cola real
   se calcula con `QueueTimeline` y los `QueueTier` (contexto, manual,
   autoplay). **[VERIFICADO EN CÓDIGO]**
5. **Selección de fuente.** `SongSources.resolveTrack(DataSpec)` detecta el
   esquema `opentune://track/`, obtiene el `videoId` y pide a `StreamResolver`
   una URL reproducible. Para `file://`, `content://` o `http(s)` directo no
   resuelve: los sirve tal cual. **[VERIFICADO EN CÓDIGO]**
6. **Caché.** `CacheDataSource` consulta `AudioCache` antes de la red; la clave
   incluye el `videoId` y el tipo de stream. **[VERIFICADO EN CÓDIGO]**
7. **Resolución real.** `StreamResolver.resolve(videoId)`:
   - reutiliza una URL reciente si no ha caducado;
   - prueba motores (`InnerTubeX` y el motor propio) y, como último recurso,
     extracción NewPipe;
   - verifica que la URL sirva bytes;
   - recuerda el motor y el bitrate que funcionaron.
   **[VERIFICADO EN CÓDIGO]**
8. **Audio.** El `DataSource` devuelve la URL y las cabeceras del cliente que
   la emitió; ExoPlayer decodifica. **[VERIFICADO EN CÓDIGO]**
9. **Estado.** `PlaybackService` escucha `onEvents`, `onMediaItemTransition`,
   `onIsPlayingChanged`, `onPlaybackStateChanged`, `onTracksChanged`,
   `onAudioSessionIdChanged`, `onMetadata` y `onPlayerError`; actualiza
   `PlayerConnection`, la notificación, el historial y la caché.
   **[VERIFICADO EN CÓDIGO]**
10. **Cambio de pista.** `onMediaItemTransition` guarda la anterior, prepara la
    siguiente, actualiza la radio/autoplay y ejecuta el crossfade si procede.
    **[VERIFICADO EN CÓDIGO]**
11. **Persistencia.** `keepQueueSaved` guarda cada pocos segundos si la cola o
    la posición cambiaron; `onDestroy` guarda una última vez.
    **[VERIFICADO EN CÓDIGO]**
12. **Restauración.** Al arrancar, `restoreQueue` carga `queue.json`, reconstruye
    los `MediaItem` y fija índice/posición/shuffle/repeat **sin preparar**;
    nada se descarga hasta que el usuario pulsa play. **[VERIFICADO EN
    CÓDIGO]**
13. **Reanudación del sistema.** `onPlaybackResumption` devuelve la cola
    guardada al botón de play del sistema, Bluetooth o Android Auto.
    **[VERIFICADO EN CÓDIGO]**

### 2.4 Diagrama de secuencia

```mermaid
sequenceDiagram
    participant U as Usuario
    participant UI as UI
    participant PC as PlayerConnection
    participant PS as PlaybackService
    participant EX as ExoPlayer
    participant SS as SongSources
    participant SR as StreamResolver
    participant C as AudioCache

    U->>UI: toca canción
    UI->>PC: play(song, cola)
    PC->>PS: setMediaItems + prepare + play
    PS->>EX: MediaItem(opentune://track/id)
    EX->>SS: open(DataSpec)
    SS->>C: ¿caché?
    alt cache hit
        C-->>SS: bytes
    else cache miss
        SS->>SR: resolve(videoId)
        SR->>SR: elegir motor + probe
        SR-->>SS: URL + cabeceras
        SS->>C: leer y escribir caché
    end
    SS-->>EX: audio
    EX-->>PS: onPlaybackStateChanged / onIsPlayingChanged
    PS-->>PC: estado + posición
    PC-->>UI: StateFlow
```

**[VERIFICADO EN CÓDIGO]** en cuanto a llamadas y orden; los nombres de los
métodos exactos pueden variar entre versiones.

### 2.5 Cola, sesión y persistencia

- **Modelo guardado** (`QueueStore.Saved`): `songs: List<SongRef>`, `index`,
  `positionMs`, `source`, `tiers`, `shuffle`, `repeat`.
  **[VERIFICADO EN CÓDIGO]**
- **Límite**: 200 canciones (`MAX_SONGS`). **[VERIFICADO EN CÓDIGO]**
- **Escritura atómica**: escribe `queue.json.tmp` y renombra.
  **[VERIFICADO EN CÓDIGO]**
- **Frecuencia**: `QUEUE_SAVE_MS` en `keepQueueSaved`; además guarda al
  destruir el servicio. **[VERIFICADO EN CÓDIGO]**
- **Restauración**: `restoreQueue` no llama a `prepare()`. El primer play
  resuelve la fuente. **[VERIFICADO EN CÓDIGO]**
- **Niveles de cola**: `QueueTier.CONTEXT`, manual y autoplay permiten que una
  canción añadida a mano no se repita para siempre con «repetir todo».
  **[VERIFICADO EN CÓDIGO]**
- **Sesión**: `MediaLibrarySession` permite que notificación, Android Auto,
  Bluetooth y el sistema operativo manden comandos y lean la cola.
  **[VERIFICADO EN CÓDIGO]**

### 2.6 Cómo evita interrupciones al cambiar de canción

OpenTune combina varias capas, no una sola:

1. **Precarga de ExoPlayer.** `preloadUpcoming` activa
   `ExoPlayer.PreloadConfiguration`. **[VERIFICADO EN CÓDIGO]**
2. **Precalentado de vecinos.** `warmNeighbours()` resuelve y calienta la
   canción siguiente y anterior, de modo que un salto solo tenga que leer
   audio. **[VERIFICADO EN CÓDIGO]**
3. **Precarga de la siguiente.** `prefetchAhead()` busca fuentes externas y
   deja lista la siguiente antes de que termine la actual.
   **[VERIFICADO EN CÓDIGO]**
4. **Caché de bytes.** `AudioCache` conserva lo ya descargado; un rebuffer
   corto no vuelve a pedir todo. **[VERIFICADO EN CÓDIGO]**
5. **Crossfade de dos reproductores.** `Crossfade` crea un segundo
   `ExoPlayer`, analiza el final de la canción actual y el inicio de la
   siguiente, y mezcla volúmenes. `blending` bloquea otras operaciones de
   volumen mientras dura. **[VERIFICADO EN CÓDIGO]**
6. **Salto de silencio.** Si detecta un final silencioso, puede acortar la
   espera (`SILENCE_SKIP_MS`, `SILENCE_WINDOW_MS`). **[VERIFICADO EN CÓDIGO]**
7. **Transición de cola.** `onMediaItemTransition` decide si hubo crossfade o
   si debe preparar la siguiente; no reinicia la sesión.
   **[VERIFICADO EN CÓDIGO]**

> **Matiz.** El crossfade no está activo si hay USB bit-perfect, si
> `repeatMode == REPEAT_MODE_ONE`, si la canción es demasiado corta o si el
> análisis musical no está disponible. En esos casos la continuidad depende
> de la precarga y la caché. **[VERIFICADO EN CÓDIGO]**

### 2.7 Cambio de calidad en caliente sin cortar el audio

El flujo real de `switchStream` / `replaceUpgrade` es:

1. Se elige una URL de mejor calidad permitida por el ajuste.
   **[VERIFICADO EN CÓDIGO]**
2. **`prebuffer()`** carga la nueva URL en un reproductor silencioso
   («audition») desde un poco antes de la posición actual y espera a que haya
   buffer suficiente. **[VERIFICADO EN CÓDIGO]**
3. Si el reproductor principal está sonando y no es USB bit-perfect, se usa
   **`bridgedSwap`**: un segundo reproductor («bridge») empieza en paralelo,
   alineado, y toma el sonido con un crossfade corto. **[VERIFICADO EN
   CÓDIGO]**
4. Si no se puede usar el puente, se baja el volumen del principal
   (`SWAP_DIP_MS`), se reemplaza el `MediaItem` por la nueva URL, se busca la
   misma posición y se espera a que el nuevo stream esté `READY`
   (`awaitUpgradeReady`). **[VERIFICADO EN CÓDIGO]**
5. Si el nuevo stream falla, `restoreFailedUpgrade` vuelve al `MediaItem`
   original en la misma posición. **[VERIFICADO EN CÓDIGO]**
6. Solo cuando el nuevo stream está decodificando se actualiza la etiqueta de
   calidad. **[VERIFICADO EN CÓDIGO]**
7. `PlaybackRequests.switchingStream` evita que el spinner de buffering
   parpadee durante el cambio. **[VERIFICADO EN CÓDIGO]**

### 2.8 Errores, reconexión y recuperación

`recover(error)` tiene ramas explícitas **[VERIFICADO EN CÓDIGO]**:

| Situación | Respuesta |
|---|---|
| Falta el archivo descargado que estaba en cola | Reemplaza el `file://` por el stream del mismo `videoId`, sin recrear la descarga. |
| Descarga corrupta o contenedor inválido | Marca la descarga como rota, la vuelve a encolar y reproduce el stream mientras tanto. |
| Falla el stream y existe descarga | Reproduce el archivo local en la misma posición. |
| Sin conexión y error de E/S | Mantiene cola, fuente y posición; espera a que vuelva la red y reintenta si el usuario sigue queriendo reproducir. |
| Falla una URL «upgrade» o una fuente externa | Descarta esa URL, vuelve a la anterior y programa otro intento. |
| Error permanente de resolución | No reintenta indefinidamente; informa. |
| Error transitorio | Reintenta una vez el mismo `mediaId`. |

También hay un **watchdog de buffering** en `PlayerConnection` que distingue
un rebuffer momentáneo de un atasco real y muestra el mensaje solo cuando
corresponde. **[VERIFICADO EN CÓDIGO]**

### 2.9 Autoplay, shuffle, repeat e historial

- **Autoplay**: `Autoplay.TRACKS_BEFORE_END = 3`; pide radio cuando quedan tres
  canciones, con esperas 0/10/20/30 s y luego 60 s. Si la radio no trae nada,
  recurre a las más escuchadas que no estén en la cola. **[VERIFICADO EN
  CÓDIGO]**
- **SmartShuffle**: pondera por gusto, artista y evita repeticiones; se apoya
  en el historial y la biblioteca. **[VERIFICADO EN CÓDIGO]**
- **Repeat**: el modo `REPEAT_MODE_ONE` desactiva el crossfade; con
  `REPEAT_MODE_ALL` las canciones manuales se limpian al volver a la lista
  (`dropPlayedHandQueued`). **[VERIFICADO EN CÓDIGO]**
- **Historial**: `History.record` guarda `PlayRecord` con `videoId`, metadatos,
  `playedAt` y `listenedMs`; `History.updateListened` actualiza el tiempo
  escuchado. Se guarda en `history.json` con debounce de 1,5 s y máximo 10.000
  registros. **[VERIFICADO EN CÓDIGO]**
- **Historial de la cuenta**: `AccountHistory.syncSoon` lee
  `FEmusic_history` cada 5 minutos si `importAccountHistory` está activo y
  fusiona con `History.mergeAccount`. **[VERIFICADO EN CÓDIGO]**

### 2.10 Segundo plano, notificación, pantalla bloqueada, auriculares y Auto

- **Servicio en primer plano**: `MediaSessionService` mantiene la sesión y la
  notificación. **[VERIFICADO EN CÓDIGO]**
- **Foco de audio**: el `ExoPlayer` principal se crea con
  `setAudioAttributes(..., true)`, es decir, gestiona el foco.
  **[VERIFICADO EN CÓDIGO]**
- **Auriculares**: `setHandleAudioBecomingNoisy(true)` pausa al desconectar.
  **[VERIFICADO EN CÓDIGO]**
- **Reloj**: en Wear, el player espera a tener auriculares Bluetooth antes de
  sonar. **[VERIFICADO EN CÓDIGO]**
- **Botones**: la sesión añade «Me gusta» y «Shuffle» como comandos y
  `CommandButton`s; se refrescan al cambiar la canción. **[VERIFICADO EN
  CÓDIGO]**
- **Android Auto**: `CarLibrary` implementa raíz, inicio, biblioteca,
  búsqueda, artistas, listas y resolución de elementos; `onGetLibraryRoot`,
  `onGetChildren`, `onSearch` y `onAddMediaItems` están en el callback de la
  sesión. **[VERIFICADO EN CÓDIGO]**
- **Pantalla bloqueada**: heredada de `MediaSession`/notificación; la
  actividad de sesión se configura con `setSessionActivity`.
  **[VERIFICADO EN CÓDIGO]**

### 2.11 Caché y descargas

- `AudioCache` usa `SimpleCache` con una carpeta propia y un tamaño máximo;
  `holds`, `remove`, `clear` y `usedBytes` son la API pública.
  **[VERIFICADO EN CÓDIGO]**
- La caché se usa tanto para reproducción como para precarga; no es una
  descarga permanente. **[VERIFICADO EN CÓDIGO]**
- Las descargas reales usan WorkManager (`Downloads`) y se sirven como
  `file://`; si el archivo falta o está roto, `recover` vuelve al stream.
  **[VERIFICADO EN CÓDIGO]**

### 2.12 Cierre de la app y reanudación

- Si la reproducción sigue (`playWhenReady`), `onTaskRemoved` **no** detiene el
  servicio. **[VERIFICADO EN CÓDIGO]**
- `onDestroy` guarda la cola completa y la posición. **[VERIFICADO EN
  CÓDIGO]**
- Al abrir de nuevo, `restoreQueue` deja la cola **pausada** y sin preparar.
  **[VERIFICADO EN CÓDIGO]**
- El botón «play» del sistema puede reanudar con `onPlaybackResumption`,
  incluso si la app no estaba en primer plano. **[VERIFICADO EN CÓDIGO]**

### 2.13 Evidencia y límites de la reproducción de OpenTune

| Afirmación | Etiqueta |
|---|---|
| `PlaybackService` es `MediaLibraryService` y posee el `ExoPlayer`. | **[VERIFICADO EN CÓDIGO]** |
| La cola se guarda en JSON y se restaura pausada. | **[VERIFICADO EN CÓDIGO]** |
| La URL de audio se resuelve al reproducir, no al encolar. | **[VERIFICADO EN CÓDIGO]** |
| El cambio de calidad usa prebuffer + puente + fallback. | **[VERIFICADO EN CÓDIGO]** |
| El crossfade usa un segundo `ExoPlayer`. | **[VERIFICADO EN CÓDIGO]** |
| El comportamiento exacto en un coche o con auriculares concretos. | **[SIN VERIFICAR]** |
| La latencia real de resolución en una red móvil. | **[SIN VERIFICAR]** |

---

## 3. Cuentas de YouTube Music en OpenTune

### 3.1 Componentes

| Componente | Papel | Evidencia |
|---|---|---|
| `LoginScreen.kt` | WebView a Google `ServiceLogin?ltmpl=music&service=youtube`; lee cookies de `music.youtube.com`; valida y llama a `AccountStore.signIn`. | **[VERIFICADO EN CÓDIGO]** |
| `AccountStore.kt` | Guarda varias cuentas, cookie, perfil, foto, `pageId`, `dataSyncId`, `channelName`; migra la cuenta única antigua; cambia y cierra sesión. | **[VERIFICADO EN CÓDIGO]** |
| `Innertube.kt` | Cliente de `music.youtube.com/youtubei/v1` y `www.youtube.com/youtubei/v1`; firma `SAPISIDHASH`; lee el `SessionScope`; browse, search, player, rate, playlists. | **[VERIFICADO EN CÓDIGO]** |
| `InnertubeParser.kt` | Convierte respuestas de YouTube Music en canciones, listas, historial, artistas y canales. | **[VERIFICADO EN CÓDIGO]** |
| `MusicRepository.kt` | `libraryPlaylists`, `accountLikedSongs`, `accountHistory`, búsqueda, home, artistas. | **[VERIFICADO EN CÓDIGO]** |
| `History.kt` / `AccountHistory.kt` | Historial local y fusión del historial de la cuenta. | **[VERIFICADO EN CÓDIGO]** |
| `SessionPairing.kt` | Transferencia cifrada de una cookie a otro dispositivo. | **[VERIFICADO EN CÓDIGO]** |

### 3.2 Flujo de autenticación

```mermaid
sequenceDiagram
    participant U as Usuario
    participant L as LoginScreen (WebView)
    participant G as Google
    participant CM as CookieManager
    participant AS as AccountStore
    participant I as Innertube

    U->>L: abre login
    L->>G: ServiceLogin?ltmpl=music&service=youtube
    U->>G: credenciales + 2FA
    G-->>L: redirección a music.youtube.com
    L->>CM: getCookie("https://music.youtube.com")
    CM-->>L: cookie (SAPISID / __Secure-*)
    L->>AS: hasSession(cookie)?
    alt cookie válida
        AS->>AS: signIn(cookie) → id aleatorio
        AS->>I: Innertube.cookie = cookie
        AS->>I: refreshProfile / accountMenu
        I-->>AS: nombre, email, foto
        AS-->>L: sesión activa
    else sin SAPISID
        L-->>U: error, no se guarda
    end
```

**[VERIFICADO EN CÓDIGO]** para los pasos y llamadas; el diálogo exacto de
Google y la apariencia del WebView dependen de la versión de Android System
WebView. **[SIN VERIFICAR]** en un dispositivo físico.

### 3.3 Qué es realmente la sesión

- **No hay OAuth ni token de larga duración.** `Innertube` firma cada petición
  autenticada con `SAPISIDHASH`, derivado de la cookie `SAPISID` y del origen.
  **[VERIFICADO EN CÓDIGO]**
- **Una cookie no es una cuenta.** Un login de Google puede contener varias
  cuentas y canales de marca. `Innertube` lee el `SessionScope` para saber
  quién actúa, qué `pageId`/`dataSyncId` usar y qué `authUser` tomar.
  **[VERIFICADO EN CÓDIGO]**
- **`AccountStore.hasSession`** exige una de `SAPISID`, `__Secure-3PAPISID` o
  `__Secure-1PAPISID`; una cookie sin ellas no se considera sesión.
  **[VERIFICADO EN CÓDIGO]**
- **Cambio de canal**: `listenAs(channel, own)` guarda o limpia
  `pageId`/`dataSyncId`/`channelName` y refresca el perfil.
  **[VERIFICADO EN CÓDIGO]**
- **Migración**: las claves antiguas de una sola cuenta se convierten en una
  entrada de `accounts_v2`. **[VERIFICADO EN CÓDIGO]**

### 3.4 Separación de capas

| Capa | Qué usa | Qué no hace |
|---|---|---|
| **Autenticación** | WebView de Google + cookie + `SAPISIDHASH`. | No crea tokens OAuth ni pide contraseña a la app. |
| **Identificación** | `AccountStore` (id local, nombre, email, foto) + `SessionScope` (`pageId`, `dataSyncId`, `authUser`). | No deduce la cuenta solo por la cookie. |
| **Catálogo** | `Innertube.search`, `browse`, `next`, `player`. | No necesita cuenta para buscar o reproducir como invitado. |
| **Biblioteca personal** | `libraryPlaylists`, `accountLikedSongs`, listas propias, `FEmusic_liked_*`. | No está disponible sin sesión. |
| **Sincronización** | `AccountHistory` (historial), `LibraryStore` (listas locales), `Innertube.rate`/`ratePlaylist`/`subscribe`. | No sincroniza archivos locales a Google. |
| **Reproducción** | `StreamResolver` + `SongSources`; la cookie solo se usa si hace falta para un stream autenticado. | No usa la cookie como URL de audio. |

**[VERIFICADO EN CÓDIGO]** para las funciones citadas; la separación es una
síntesis de responsabilidades, no una clase única llamada «Session».

### 3.5 Multi-cuenta, perfiles y persistencia

- `AccountStore` guarda una lista `accounts_v2` y un `active_id` en
  `SharedPreferences("account")`. **[VERIFICADO EN CÓDIGO]**
- Cada cuenta guarda cookie, nombre, email, foto y, opcionalmente, canal
  (`pageId`, `dataSyncId`, `channelName`). **[VERIFICADO EN CÓDIGO]**
- `switchTo(id)` cambia la activa, apunta `Innertube.cookie` a la nueva y
  refresca el perfil. **[VERIFICADO EN CÓDIGO]**
- `signOut()` elimina la activa y, si hay otra, la promueve.
  **[VERIFICADO EN CÓDIGO]**
- `remove(id)` elimina una cuenta no activa. **[VERIFICADO EN CÓDIGO]**
- `profiles()` lee el selector de canales de Google (`accountSwitcher`) y
  `listenAs` elige el canal. **[VERIFICADO EN CÓDIGO]**
- `refreshProfile()` reintenta con esperas 0/3/10/30 s.
  **[VERIFICADO EN CÓDIGO]**
- Las cookies se guardan en almacenamiento privado y se excluyen de las copias
  de seguridad de Android (reglas de backup del proyecto).
  **[VERIFICADO EN CÓDIGO]**

### 3.6 Qué se sincroniza y qué no

| Dato | Dirección | Implementación | Evidencia |
|---|---|---|---|
| Historial de la cuenta → app | Google → local | `AccountHistory` lee `FEmusic_history` y `History.mergeAccount`. | **[VERIFICADO EN CÓDIGO]** |
| Historial local → Google | app → Google | `YouTubeHistorySession` envía `playback`, `atr` y `watchtime` si el ajuste lo permite. | **[VERIFICADO EN CÓDIGO]** |
| «Me gusta» de una canción | app ↔ Google | `Innertube.rate(videoId, LikeStatus)`. | **[VERIFICADO EN CÓDIGO]** |
| Lista guardada | app ↔ Google | `Innertube.ratePlaylist(playlistId, saved)`. | **[VERIFICADO EN CÓDIGO]** |
| Suscripción a artista | app → Google | `Innertube.setSubscribed(channelId, subscribed)`. | **[VERIFICADO EN CÓDIGO]** |
| Listas de la cuenta | Google → app | `MusicRepository.libraryPlaylists()`. | **[VERIFICADO EN CÓDIGO]** |
| Canciones que gustan | Google → app | `MusicRepository.accountLikedSongs()`. | **[VERIFICADO EN CÓDIGO]** |
| Historial de la cuenta | Google → app | `MusicRepository.accountHistory()` + `AccountHistory`. | **[VERIFICADO EN CÓDIGO]** |
| Recomendaciones | Google → app | `MusicRepository.home()` y radios. | **[VERIFICADO EN CÓDIGO]** |
| Archivos locales | nunca | No se suben a Google. | **[VERIFICADO EN CÓDIGO]** |

### 3.7 Qué funciona sin cuenta

- Búsqueda, browse, artistas, álbumes, listas públicas y radios públicas.
  **[VERIFICADO EN CÓDIGO]**
- Reproducción como invitado mediante resolución de streams.
  **[VERIFICADO EN CÓDIGO]**
- Historial local, likes locales, listas locales y descargas.
  **[VERIFICADO EN CÓDIGO]**
- **No** funciona la biblioteca personal, el historial de la cuenta, los
  «me gusta» de la cuenta, las listas privadas ni el perfil.
  **[VERIFICADO EN CÓDIGO] + [INFERIDO]**

### 3.8 Estabilidad, seguridad y límites

- **Estabilidad de la interfaz**: depende de endpoints internos de YouTube
  Music (`youtubei/v1`), del `clientVersion` y de los parámetros que el cliente
  web envía. OpenTune los centraliza en `Innertube`, pero **no hay contrato
  público de estabilidad**. **[VERIFICADO EN CÓDIGO] + [INFERIDO]**
- **Seguridad**: la cookie es equivalente a una sesión; se guarda en almacenamiento
  privado, se excluye de backups y no se registra en logs.
  **[VERIFICADO EN CÓDIGO]**
- **Emparejamiento**: `SessionPairing` cifra el payload con AES-GCM y lo pasa
  por un enlace `opentune://pair/#payload`; no se transmite por un servidor
  propio. **[VERIFICADO EN CÓDIGO]**
- **Límite**: si Google invalida la cookie o cambia el flujo de login, la
  sesión deja de funcionar y hay que volver a entrar. **[INFERIDO]**
- **Límite**: la app no puede garantizar que el usuario sea el titular de la
  cuenta; el WebView es el que valida las credenciales.
  **[VERIFICADO EN CÓDIGO]**

### 3.9 Evidencia de cuentas

| Afirmación | Etiqueta |
|---|---|
| El login es un WebView de Google, no OAuth. | **[VERIFICADO EN CÓDIGO]** |
| La cookie se valida por `SAPISID`/`__Secure-*`. | **[VERIFICADO EN CÓDIGO]** |
| `Innertube` firma con `SAPISIDHASH`. | **[VERIFICADO EN CÓDIGO]** |
| La cookie no basta para saber el canal; se lee `SessionScope`. | **[VERIFICADO EN CÓDIGO]** |
| Varias cuentas y canales están soportados. | **[VERIFICADO EN CÓDIGO]** |
| El historial de la cuenta se importa cada 5 min. | **[VERIFICADO EN CÓDIGO]** |
| El login real en un dispositivo con WebView actualizado. | **[SIN VERIFICAR]** |
| La estabilidad a largo plazo de los endpoints. | **[SIN VERIFICAR]** |
---

## 4. Spotify en OpenTune

### 4.1 Componentes y rutas

| Ruta | Papel | Evidencia |
|---|---|---|
| `app/src/main/java/com/opentune/ui/spotify/SpotifyConnectActivity.kt` | WebView a `accounts.spotify.com/login?continue=https://open.spotify.com/`; captura la cookie de `open.spotify.com`. | **[VERIFICADO EN CÓDIGO]** |
| `app/src/main/java/com/opentune/ui/spotify/SpotifyConnection.kt` | Estado `connected`/`problem`; `syncPlaylists`, `checkPlaylists`, `retryFailedSync`, `lost`, `disconnect`, `keepingSpotify`. | **[VERIFICADO EN CÓDIGO]** |
| `core/src/main/java/com/opentune/data/spotify/Spotify.kt` | Parsea enlaces y carga el embed público; no reproduce audio de Spotify. | **[VERIFICADO EN CÓDIGO]** |
| `core/src/main/java/com/opentune/data/spotify/SpotifyWebPlayer.kt` | Obtiene access token, client token y ejecuta GraphQL del web player; hashes y secreto TOTP. | **[VERIFICADO EN CÓDIGO]** |
| `core/src/main/java/com/opentune/data/spotify/SpotifyLibrary.kt` | `libraryV3`, `fetchPlaylist`, `fetchLibraryTracks`, `home`; 10.000 elementos; revisiones. | **[VERIFICADO EN CÓDIGO]** |
| `core/src/main/java/com/opentune/data/spotify/SpotifySync.kt` | Sincroniza listas y mixes a la biblioteca local; cachea coincidencias por URI. | **[VERIFICADO EN CÓDIGO]** |
| `core/src/main/java/com/opentune/data/spotify/SpotifyLikes.kt` | Envía «me gusta» de OpenTune a Spotify si `spotifySaveLikes` está activo. | **[VERIFICADO EN CÓDIGO]** |
| `core/src/main/java/com/opentune/data/reco/SpotifyRadio.kt` | Radio: ListenBrainz para obtener un id, página pública de Spotify para recomendaciones; o radio personal con sesión. | **[VERIFICADO EN CÓDIGO]** |
| `core/src/main/java/com/opentune/data/spotify/PlaylistImport.kt` | Convierte cada pista de Spotify en una canción de YouTube Music. | **[VERIFICADO EN CÓDIGO]** |

### 4.2 Tres mecanismos distintos que no hay que confundir

1. **Importación pública sin cuenta.** `Spotify.load(link)` descarga
   `https://open.spotify.com/embed/{playlist|album|track}/{id}` y lee
   `__NEXT_DATA__`. Funciona con listas públicas y **corta en 100 canciones**
   (`EMBED_LIMIT`). **[VERIFICADO EN CÓDIGO]**
2. **Cuenta conectada por cookie.** `SpotifyConnectActivity` inicia sesión en
   el web player; `SpotifyConnection` lee la cookie; `SpotifyWebPlayer` la usa
   para obtener tokens y consultar GraphQL. **[VERIFICADO EN CÓDIGO]**
3. **Reproducción de audio.** **No existe.** Spotify solo aporta metadatos,
   listas, likes y recomendaciones; el audio se busca en YouTube Music.
   **[VERIFICADO EN CÓDIGO]**

> **Aviso técnico.** El punto 2 usa el **GraphQL interno del web player**
> (`api-partner.spotify.com/pathfinder/v2/query`), hashes de operaciones,
> un secreto TOTP y el token de cliente. **No es la Web API oficial de
> Spotify** y puede cambiar sin aviso. **[VERIFICADO EN CÓDIGO]**

### 4.3 Flujo de conexión

```mermaid
sequenceDiagram
    participant U as Usuario
    participant A as SpotifyConnectActivity
    participant S as accounts.spotify.com
    participant CM as CookieManager
    participant C as SpotifyConnection
    participant W as SpotifyWebPlayer
    participant L as SpotifyLibrary
    participant M as PlaylistImport

    U->>A: Conectar Spotify
    A->>S: login?continue=open.spotify.com
    U->>S: credenciales
    S-->>A: redirección + cookie
    A->>CM: getCookie("https://open.spotify.com")
    CM-->>A: cookie
    A-->>C: connected(cookie)
    C->>W: account() / query(...)
    W->>W: access token + client token
    W->>L: libraryV3 / fetchPlaylist
    L-->>C: listas, canciones, revisiones
    C->>M: matchAll(items)
    M-->>C: canciones de YouTube Music
    C->>C: LibraryStore.putSpotifyPlaylist(...)
```

**[VERIFICADO EN CÓDIGO]** para las llamadas; el login real y la validez de la
cookie no se pudieron probar sin credenciales. **[SIN VERIFICAR]**

### 4.4 Las diez preguntas solicitadas

#### 1. ¿Cómo se conecta Spotify?

Con un WebView a `accounts.spotify.com/login?continue=https://open.spotify.com/`.
Al terminar, `SpotifyConnectActivity` lee la cookie de `open.spotify.com` y la
entrega a `SpotifyConnection`. No hay OAuth con redirect URI ni PKCE.
**[VERIFICADO EN CÓDIGO]**

#### 2. ¿Qué credenciales usa y dónde las guarda?

- La **cookie** del web player, en el almacenamiento de la app.
- `SpotifyWebPlayer` obtiene un **access token** a partir de la cookie y un
  **client token** con `clienttoken.spotify.com`; mantiene ambos en memoria con
  caducidad. **[VERIFICADO EN CÓDIGO]**
- Los hashes de operaciones y el secreto TOTP se leen del script del web
  player y se cachean; hay una tabla de respaldo con valores conocidos.
  **[VERIFICADO EN CÓDIGO]**
- No se guarda la contraseña de Spotify. **[VERIFICADO EN CÓDIGO]**

#### 3. ¿Qué puede importar sin cuenta?

Listas, álbumes y canciones **públicas** mediante el embed. Límite: 100
canciones por lista. No puede leer listas privadas, la biblioteca del usuario
ni los likes. **[VERIFICADO EN CÓDIGO]**

#### 4. ¿Qué obtiene con cuenta conectada?

- Todas las listas de la biblioteca, incluida **Liked Songs**.
- Canciones de cada lista con paginación (hasta 10.000).
- Revisiones para no releer listas sin cambios.
- **Mixes personales** (`madeForYou`) filtrados por formatos personales.
- Likes bidireccionales si el ajuste está activo.
- Radio personal y radio de una canción.
  **[VERIFICADO EN CÓDIGO]**

#### 5. ¿Sincroniza automáticamente y con qué frecuencia?

`SpotifySync` corre con un intervalo de **6 horas** (`EVERY_MS`), un mínimo de
**60 s** entre intentos (`MIN_GAP_MS`) y 4 descargas/coincidencias en paralelo.
Primero consulta la **revisión** de cada lista; solo lee las que cambiaron.
**[VERIFICADO EN CÓDIGO]**

#### 6. ¿Sincroniza los «me gusta» en ambos sentidos?

- **Spotify → OpenTune**: las canciones de Liked Songs se importan como una
  lista más y se convierten a YouTube Music. **[VERIFICADO EN CÓDIGO]**
- **OpenTune → Spotify**: `SpotifyLikes.liked(song, liked)` busca la canción en
  Spotify y llama a `addToLibrary` o `removeFromLibrary`, si
  `spotifySaveLikes` está activo. **[VERIFICADO EN CÓDIGO]**
- **No** es una sincronización en tiempo real ni garantiza coincidencia; si no
  encuentra la canción con seguridad, no la guarda. **[VERIFICADO EN CÓDIGO]**

#### 7. ¿Reproduce audio de Spotify?

**No.** `Spotify.Track` solo tiene metadatos; no hay URL de audio, ni
`playback` de Spotify, ni DRM. La reproducción ocurre en YouTube Music.
**[VERIFICADO EN CÓDIGO]**

#### 8. ¿Cómo empareja una canción de Spotify con YouTube Music?

`PlaylistImport.match(track)`:

1. Busca en YouTube Music con `"${título} ${primerArtista}"`.
2. Recoge candidatos de tipo canción.
3. `best()` puntúa:
   - título exacto: +4; título contenido: +2; si no hay título, descarta;
   - mismo artista (contiene o está contenido): +3;
   - duración a ≤7 s: +2;
   - exige al menos 5 puntos.
4. Si el artista es un marcador («Various Artists», «VA», «Unknown Artist»),
   conserva la canción pero muestra el artista original de Spotify.
5. Con `exactLength`, exige ≤3,5 s de diferencia para evitar directos, covers
   o versiones aceleradas.
   **[VERIFICADO EN CÓDIGO]**

#### 9. ¿Qué pasa con canciones faltantes, ambiguas o versiones distintas?

- **No encontrada**: se omite de la lista importada y se cuenta como
  `missed`; no se inventa una canción. **[VERIFICADO EN CÓDIGO]**
- **Ambigua**: gana la de mayor puntuación; el título y el artista pesan más
  que la duración. **[VERIFICADO EN CÓDIGO]**
- **Versión distinta**: la duración y el perfil de versión reducen el riesgo,
  pero no lo eliminan. `exactLength` es la opción estricta.
  **[VERIFICADO EN CÓDIGO] + [INFERIDO]**
- **Lista larga**: el embed corta a 100; con cuenta se pagina hasta 10.000.
  **[VERIFICADO EN CÓDIGO]**
- **Caché de coincidencias**: `SpotifySync.found` guarda `uri de Spotify →
  SongRef` en `spotify-sync.json`; una lista que solo añade canciones no
  vuelve a resolver las antiguas. **[VERIFICADO EN CÓDIGO]**

#### 10. ¿Usa API oficial o interna? ¿Qué se puede reutilizar en VibeMusic?

| Uso | ¿Oficial? | Reutilizable en VibeMusic |
|---|---|---|
| Embed público de listas/álbumes/canciones | Página pública, no API documentada | **Sí, con cautela**, solo metadatos y enlaces públicos. |
| Web API `api.spotify.com` | **Oficial** | **Sí**, con OAuth y credenciales propias; VibeMusic ya usa `client_credentials` para listas públicas. |
| GraphQL del web player | **Interno/no documentado** | **No** como base de producto; solo referencia conceptual. |
| `clienttoken.spotify.com` + TOTP | **Interno** | **No**. |
| Reproducción de audio | DRM | **No**. |
| ListenBrainz para id de Spotify | Servicio público externo | **Sí, condicionado** a sus términos. |
| Emparejamiento título/artista/duración | Lógica propia | **Sí, reimplementable**. |

**[VERIFICADO EN CÓDIGO]** para el uso; la clasificación oficial/interna es
una evaluación técnica, no una autorización legal.

### 4.5 Importación pública frente a cuenta conectada

| Capacidad | Sin cuenta (embed) | Con cuenta (cookie web) |
|---|---|---|
| Lista pública | Sí, hasta 100 | Sí, paginada hasta 10.000 |
| Álbum público | Sí | Sí |
| Canción suelta | Sí | Sí |
| Lista privada | No | Sí, si la cuenta tiene acceso |
| Liked Songs | No | Sí |
| Biblioteca completa | No | Sí |
| Mixes personales | No | Sí |
| Likes de ida | No | Sí, si el ajuste está activo |
| Sincronización periódica | No | Sí, cada 6 h |
| Reproducción de audio | No | **No** |

**[VERIFICADO EN CÓDIGO]** para las filas implementadas; **[INFERIDO]** para
los límites que dependen de la cuenta.

### 4.6 Coincidencias: identidad, no nombre

OpenTune no guarda «una canción de Spotify» como si fuera reproducible. Guarda:

- el **id/URI de Spotify** como identidad de origen;
- los metadatos (título, artistas, álbum, duración, portada);
- la **canción de YouTube Music** encontrada, si existe;
- la **revisión** de la lista para saber si cambió.

La lista local resultante es una lista de **canciones de YouTube Music** con
procedencia Spotify. Si más adelante se cambia el motor de audio, la identidad
de Spotify sigue sirviendo para volver a emparejar. **[VERIFICADO EN CÓDIGO] +
[INFERIDO]**

### 4.7 Endpoints internos: qué son y qué implican

`SpotifyWebPlayer` usa:

- `https://open.spotify.com` para descubrir el web player;
- `https://open.spotifycdn.com/cdn/build/web-player/` para leer el script;
- `https://api-partner.spotify.com/pathfinder/v2/query` para GraphQL;
- `https://clienttoken.spotify.com/v1/clienttoken` para el token de cliente;
- `https://spclient.wg.spotify.com` para operaciones auxiliares.
  **[VERIFICADO EN CÓDIGO]**

Estos endpoints **no son la API pública de Spotify**, no tienen contrato de
estabilidad y pueden requerir cambios en hashes, secreto o cabeceras.
**[VERIFICADO EN CÓDIGO] + [INFERIDO]** No deben presentarse como «API oficial»
ni usarse para saltarse límites, DRM o condiciones de uso.

### 4.8 Evidencia de Spotify

| Afirmación | Etiqueta |
|---|---|
| El login es un WebView y una cookie. | **[VERIFICADO EN CÓDIGO]** |
| La importación pública usa el embed y corta a 100. | **[VERIFICADO EN CÓDIGO]** |
| La biblioteca con cuenta usa GraphQL interno. | **[VERIFICADO EN CÓDIGO]** |
| No se reproduce audio de Spotify. | **[VERIFICADO EN CÓDIGO]** |
| La sincronización es cada 6 h y por revisiones. | **[VERIFICADO EN CÓDIGO]** |
| Los likes de ida dependen de `spotifySaveLikes`. | **[VERIFICADO EN CÓDIGO]** |
| La coincidencia es por título/artista/duración. | **[VERIFICADO EN CÓDIGO]** |
| La cuenta real, listas privadas y mixes en vivo. | **[SIN VERIFICAR]** |
| La estabilidad futura de los endpoints internos. | **[SIN VERIFICAR]** |

---

## 5. Cómo separa OpenTune cada concepto

### 5.1 Tabla de responsabilidades

| Concepto | Representación en OpenTune | Dónde vive | Evidencia |
|---|---|---|---|
| **Metadatos** | `Song` (título, artista, álbum, duración, portada, ids) | `data/model` | **[VERIFICADO EN CÓDIGO]** |
| **Biblioteca** | `LibraryStore` (likes, listas, descargas) + listas de la cuenta | `data/library`, `MusicRepository` | **[VERIFICADO EN CÓDIGO]** |
| **Recomendaciones** | `Recommender`, `Autoplay`, `SmartShuffle`, radios | `data/reco`, `playback` | **[VERIFICADO EN CÓDIGO]** |
| **Fuente de audio** | `StreamResolver` (URL caducable) + `SongSources` (DataSource) | `data/innertube`, `playback` | **[VERIFICADO EN CÓDIGO]** |
| **ID de canción** | `videoId` de YouTube, `spotify:track:<id>` como origen | `Song`/`MediaItem` | **[VERIFICADO EN CÓDIGO]** |
| **ID de lista** | `browseId`/playlistId de YouTube, `spotify:playlist:<id>` | `LibraryStore`, `Playlist` | **[VERIFICADO EN CÓDIGO]** |
| **Proveedor de reproducción** | `PlaybackService` + `ExoPlayer` | `playback` | **[VERIFICADO EN CÓDIGO]** |
| **Proveedor de catálogo** | `Innertube`, `Spotify`, `Subsonic`, addons | `data/*` | **[VERIFICADO EN CÓDIGO]** |

La clave es que **una canción puede tener varias identidades** (origen Spotify,
destino YouTube) y **una sola identidad de reproducción** en la cola. La URL de
audio nunca es la identidad. **[VERIFICADO EN CÓDIGO] + [INFERIDO]**

### 5.2 Ejemplo completo A: lista de Spotify → reproducción

1. El usuario pega `https://open.spotify.com/playlist/<id>`.
2. `Spotify.parse` reconoce el enlace; `Spotify.load` descarga el embed y
   `parseEmbed` extrae nombre, propietario, portada y hasta 100 pistas.
   **[VERIFICADO EN CÓDIGO]**
3. Si hay cuenta, `SpotifyLibrary.tracks(cookie, id)` pagina y devuelve todas
   las pistas con su URI y revisión. **[VERIFICADO EN CÓDIGO]**
4. `PlaylistImport.match` busca cada pista en YouTube Music y devuelve una
   `Song` o `null`. **[VERIFICADO EN CÓDIGO]**
5. `LibraryStore.createPlaylist` + `addAllToPlaylist` guardan la lista local con
   las canciones encontradas. **[VERIFICADO EN CÓDIGO]**
6. Al pulsar play, `Song.toMediaItem()` crea `MediaItem(mediaId=videoId,
   uri=opentune://track/<videoId>)`. **[VERIFICADO EN CÓDIGO]**
7. `SongSources` resuelve el `videoId` con `StreamResolver`, lee de caché o de
   red y ExoPlayer reproduce. **[VERIFICADO EN CÓDIGO]**
8. La cola guarda el `videoId`, no la URL; si la URL caduca, se vuelve a
   resolver. **[VERIFICADO EN CÓDIGO]**

### 5.3 Ejemplo completo B: canción de YouTube Music → reproducción

1. `Innertube.search` o `MusicRepository.home` devuelve un `Song` con
   `videoId`. **[VERIFICADO EN CÓDIGO]**
2. La UI lo añade a la cola; `MediaItems` crea la URI lógica.
   **[VERIFICADO EN CÓDIGO]**
3. `StreamResolver.resolve(videoId)` elige motor y prueba la URL.
   **[VERIFICADO EN CÓDIGO]**
4. `AudioCache` guarda los bytes; el siguiente play puede ser local.
   **[VERIFICADO EN CÓDIGO]**
5. Si el usuario cambia de calidad, `switchStream` precarga y cambia sin
   detener la sesión. **[VERIFICADO EN CÓDIGO]**
6. Si la red falla, `recover` usa la descarga si existe o espera la
   reconexión. **[VERIFICADO EN CÓDIGO]**

### 5.4 Ejemplo completo C: biblioteca de la cuenta → cola

1. `MusicRepository.libraryPlaylists()` lee `FEmusic_library_playlists` con la
   cookie. **[VERIFICADO EN CÓDIGO]**
2. `InnertubeParser` convierte la respuesta en listas y canciones.
   **[VERIFICADO EN CÓDIGO]**
3. La UI muestra la lista; al reproducir, se crean `Song` con `videoId`.
   **[VERIFICADO EN CÓDIGO]**
4. La cola y la reproducción no saben si la canción vino de una lista local,
   de la cuenta o de Spotify: solo ven `videoId` y metadatos.
   **[VERIFICADO EN CÓDIGO] + [INFERIDO]**

### 5.5 Lección para VibeMusic

VibeMusic debe copiar **el principio**, no el código:

- una `Track` de UI puede tener metadatos e identidad de origen;
- la cola debe guardar **identidad + metadatos**, no una URL caducable;
- el motor debe pedir una **fuente reproducible** a un `PlaybackProvider`;
- la biblioteca debe guardar **procedencia** y **coincidencia**, no duplicar
  canciones;
- la autenticación debe ser una capa aparte de la reproducción.
---

## 6. Auditoría de VibeMusic 3.2.0

### 6.1 Qué existe hoy

| Sistema | Estado real | Evidencia |
|---|---|---|
| Motor de reproducción | `MusicPlaybackService` (`MediaSessionService`) + `ExoPlayer` + `MediaSession`; notificación por defecto. | `MusicPlaybackService.kt` **[VERIFICADO EN CÓDIGO]** |
| Estado y cola | `PlayerController` único, `StateFlow`, cola basada en `MediaItem`. | `PlayerController.kt` **[VERIFICADO EN CÓDIGO]** |
| Persistencia de sesión | Snapshot JSON en `SharedPreferences("vibe_playback_session")`; 200 pistas; pausada al restaurar. | `PlaybackSessionStore.kt` **[VERIFICADO EN CÓDIGO]** |
| Catálogo local | Escaneo MediaStore, demo, descargas, importados. | `MusicRepository.kt` **[VERIFICADO EN CÓDIGO]** |
| Catálogo online | Audius completo + Deezer previews. | `AudiusProvider.kt`, `DeezerService.kt` **[VERIFICADO EN CÓDIGO]** |
| Proveedor abstracto | `MusicProvider` con búsqueda, artistas, colecciones, relacionadas. | `MusicProvider.kt` **[VERIFICADO EN CÓDIGO]** |
| Descargas | `SongDownloadResolver` + `DownloadService`; solo URL autorizada. | `SongDownloadResolver.kt` **[VERIFICADO EN CÓDIGO]** |
| YouTube | Búsqueda/importación con Data API; reproducción con IFrame oficial en WebView. | `YouTubeService.kt`, `YouTubePlayerScreen.kt` **[VERIFICADO EN CÓDIGO]** |
| Spotify | Importación de listas públicas con Web API oficial (`client_credentials`). | `SpotifyPlaylistImporter.kt` **[VERIFICADO EN CÓDIGO]** |
| Coincidencias | `TrackMatchEngine` con normalización, versión, duración y deduplicación. | `TrackMatchEngine.kt` **[VERIFICADO EN CÓDIGO]** |
| Recomendaciones | `RecommendationEngine` local, sin red. | `RecommendationEngine.kt` **[VERIFICADO EN CÓDIGO]** |
| Historial | Room `listening_events`, `recent`; observación desde el ViewModel. | `VibeViewModel.observeListening` **[VERIFICADO EN CÓDIGO]** |
| Room | v4, migraciones 1→2→3→4; `fallbackToDestructiveMigration`. | `VibeMusicDatabase.kt` **[VERIFICADO EN CÓDIGO]** |
| Pruebas | 186 unitarias en 26 suites + 2 instrumentadas. | `app/src/test`, `app/src/androidTest` **[VERIFICADO EN CÓDIGO]** |

### 6.2 Qué está incompleto

1. **La resolución de fuente ya está integrada en el motor.** `PlayerController`
   usa `SourceResolver` y `PlaybackProviderRegistry` para obtener la fuente de
   la canción que va a sonar; ya no construye el `MediaItem` directamente desde
   `track.uri` en el camino de reproducción. La resolución es perezosa, se
   cachea con caducidad y tiene reintentos acotados. **[VERIFICADO EN CÓDIGO]**
2. **No hay caché de audio.** Media3 no tiene `CacheDataSource` ni
   `SimpleCache`; cada reproducción vuelve a pedir el stream.
   **[VERIFICADO EN CÓDIGO]**
3. **No hay precarga ni crossfade.** No hay `PreloadConfiguration`, ni
   `warmNeighbours`, ni segundo `ExoPlayer`. **[VERIFICADO EN CÓDIGO]**
4. **No hay recuperación automática.** `onPlayerError` solo pinta un mensaje;
   no reintenta, no cambia de fuente, no usa una descarga como respaldo.
   **[VERIFICADO EN CÓDIGO]**
5. **No hay Android Auto ni árbol de biblioteca.** `MediaSession` no expone
   `MediaLibrarySession`. **[VERIFICADO EN CÓDIGO]**
6. **La notificación es la genérica.** No hay botones propios, ni «me gusta»,
   ni «shuffle», ni carátula enriquecida. **[VERIFICADO EN CÓDIGO]**
7. **El temporizador de sueño vive en el ViewModel.** Si el proceso muere, se
   pierde; no está en el servicio. **[VERIFICADO EN CÓDIGO]**
8. **YouTube no forma parte de la cola.** Se reproduce en una pantalla
   WebView aparte; no hay `Track` reproducible en el motor.
   **[VERIFICADO EN CÓDIGO]**
9. **Spotify no tiene cuenta ni sincronización.** Solo importa listas públicas
   con credenciales de app. **[VERIFICADO EN CÓDIGO]**
10. **Google Auth solo identifica.** `GoogleAuthManager` obtiene un ID token y
    un perfil; no hay sesión de YouTube Music, ni biblioteca, ni sync.
    **[VERIFICADO EN CÓDIGO]**

### 6.3 Qué está duplicado

| Duplicación | Detalle | Riesgo |
|---|---|---|
| `TrackSource` + `MusicProvider` | El origen se modela a la vez como enum en `Track` y como proveedor en el registro. | Añadir un proveedor obliga a tocar el enum y los `when`. |
| `Track` como modelo de UI, cola, Room y descarga | El mismo tipo se usa para local, Audius, preview, YouTube y descarga. | Campos opcionales y reglas `isPersistable`/`previewOnly` dispersas. |
| `PlayerUiState` + `QueueItem` + `Track` | Tres representaciones de la misma canción. | Riesgo de perder campos al persistir/restaurar. |
| Búsqueda local + online | `searchResults` y `onlineSearch` son flujos separados. | La UI debe combinar dos modelos. |
| `allTracks` + `onlineCache` + `currentTrack` | La canción actual se reconstruye desde tres fuentes. | Metadatos incompletos al restaurar. |
| Descargas + importados | Ambos son `DownloadEntity` con `source` distinto. | Consultas y filtros repetidos. |

**[VERIFICADO EN CÓDIGO]** para las estructuras; la valoración de riesgo es
**[INFERIDO]**.

### 6.4 Qué está mal acoplado

1. **`Track.uri` es a la vez identidad y fuente.** Para Audius es una URL de
   API; para local es un archivo; para YouTube es una URL de watch. El motor no
   distingue «qué canción es» de «de dónde se obtiene ahora».
   **[VERIFICADO EN CÓDIGO]**
2. **La restauración excluye `ONLINE` y `YOUTUBE`.** `restoreSession` filtra
   esos orígenes, así que una cola de previews o de YouTube no se restaura.
   **[VERIFICADO EN CÓDIGO]**
3. **La cola no guarda proveedor ni identidad de origen.** Solo guarda el
   `Track` serializado; si cambia el proveedor, no hay a quién volver a pedir.
   **[VERIFICADO EN CÓDIGO]**
4. **El ViewModel conoce demasiados detalles.** `cacheOnline` filtra por
   `TrackSource`; `currentTrack` deduce la fuente por prefijo de id/URI;
   `play` llama a `cacheOnline` y a `PlayerController` a la vez.
   **[VERIFICADO EN CÓDIGO]**
5. **El servicio no tiene lógica de negocio.** No decide fuente, calidad,
   recuperación ni autoplay; todo eso queda en la UI o no existe.
   **[VERIFICADO EN CÓDIGO]**
6. **La descarga y la reproducción usan reglas distintas.** La descarga mira
   `downloadUrl`/`isDownloadable`; la reproducción usa `uri` sin comprobar
   autorización. **[VERIFICADO EN CÓDIGO]**
7. **`GoogleAuthManager` no está conectado a YouTube.** El usuario puede
   iniciar sesión con Google y la app sigue sin biblioteca de YouTube Music.
   **[VERIFICADO EN CÓDIGO]**

### 6.5 Riesgos concretos antes de refactorizar

| Riesgo | Por qué | Mitigación |
|---|---|---|
| Romper la restauración de 3.2.0 | El snapshot guarda `Track` completo y filtra orígenes. | Mantener el codec y una migración de lectura; no borrar claves. |
| Perder favoritos/listas | Room v4 con `fallbackToDestructiveMigration`. | Cualquier cambio de esquema debe ser aditivo y probado con migración. |
| Duplicar canciones | Ids distintos para la misma canción. | Tabla de enlaces por proveedor + dedupe por identidad. |
| Reproducir contenido no autorizado | Un `PlaybackProvider` mal implementado podría devolver URLs no permitidas. | Capacidades declaradas y `DownloadGrant` explícito. |
| Cambiar el comportamiento de Audius | La URL actual funciona. | Empezar con un adaptador que devuelva exactamente la URL actual. |
| Notificación/sesión inestable | Media3 requiere configuración cuidadosa. | Pruebas instrumentadas y verificación en emulador. |

### 6.6 Lo que no se debe romper

- Firma estable y `applicationId com.vibemusic.app`.
- Room v4 y datos existentes.
- Reproducción local, descargas, importados y Audius.
- Restauración de sesión de 3.2.0.
- Letras LRCLIB, velocidad, historial, temporizador y ecualizador.
- Descarga solo cuando el proveedor autoriza.
- Nada de extracción de audio de YouTube/Spotify.

---

## 7. Arquitectura objetivo para VibeMusic

### 7.1 Principios

1. **Una cola, un motor, varios proveedores.** La cola guarda identidad y
   metadatos; el motor pide la fuente al proveedor.
2. **La reproducción no conoce marcas.** No hay `if (audius)` en el motor.
3. **La resolución es perezosa y reintentable.** La URL se obtiene al
   reproducir, se cachea y se puede volver a pedir.
4. **La autenticación es una capa, no un requisito del motor.** Un proveedor
   puede ser anónimo (Audius) o autorizado (Spotify/YouTube con OAuth).
5. **Las capacidades se declaran.** `FULL_TRACKS`, `PREVIEWS`,
   `AUTHORIZED_DOWNLOADS`, `ACCOUNT_SYNC`, `OFFICIAL_PLAYBACK`.
6. **Todo cambio es aditivo.** Room, sesión y datos de 3.2.0 siguen legibles.
7. **La coincidencia no inventa.** Si no hay match suficiente, se omite y se
   informa.

### 7.2 Interfaces propuestas (Kotlin)

> Los nombres son orientativos; lo importante es la separación.

```kotlin
/** Identidad estable de una canción dentro de un proveedor. */
data class TrackKey(
    val providerId: String,
    val trackId: String
)

/** Metadatos neutros; no contienen una URL de audio. */
data class TrackMeta(
    val key: TrackKey,
    val title: String,
    val artists: List<String>,
    val album: String?,
    val durationMs: Long,
    val artworkUrl: String?,
    val isrc: String? = null,
    val explicit: Boolean? = null
)

/** Una opción de calidad que el proveedor puede servir. */
data class QualityOption(
    val id: String,
    val label: String,
    val bitrateKbps: Int? = null,
    val codec: String? = null,
    val lossless: Boolean = false
)

/** Fuente resuelta, con caducidad y cabeceras. */
data class PlaybackSource(
    val uri: String,
    val mimeType: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val expiresAtMs: Long? = null,
    val quality: QualityOption? = null,
    val isLocal: Boolean = false
)

/** Permiso explícito de descarga; nunca se infiere del proveedor. */
data class DownloadGrant(
    val url: String,
    val mimeType: String? = null,
    val headers: Map<String, String> = emptyMap()
)

/** Catálogo, biblioteca y recomendaciones. */
interface MusicProvider {
    val info: ProviderInfo

    suspend fun searchTracks(query: String, limit: Int = 30): List<TrackMeta>
    suspend fun searchArtists(query: String, limit: Int = 12): List<ProviderArtist>
    suspend fun searchCollections(query: String, limit: Int = 30): List<ProviderCollection>

    suspend fun getTrack(key: TrackKey): TrackMeta?
    suspend fun getArtist(id: String): ProviderArtistDetail
    suspend fun getAlbum(id: String): ProviderCollectionDetail
    suspend fun getPlaylist(id: String): ProviderCollectionDetail

    suspend fun getLibrary(): ProviderLibrary
    suspend fun getRecommendations(seed: TrackKey?, limit: Int = 30): List<TrackMeta>

    /** null si el proveedor no usa cuenta. */
    suspend fun authenticate(): AuthSession?
    suspend fun sync(session: AuthSession): SyncResult
}

/** Resolución de audio y descarga autorizada. */
interface PlaybackProvider {
    val providerId: String
    val capabilities: Set<PlaybackCapability>

    suspend fun qualityOptions(track: TrackMeta): List<QualityOption>
    suspend fun resolve(track: TrackMeta, quality: QualityOption? = null): PlaybackSource
    suspend fun authorizeDownload(track: TrackMeta): DownloadGrant?
}

/** Motor único; la UI solo habla con esta interfaz. */
interface PlaybackEngine {
    val state: StateFlow<EngineState>
    val queue: StateFlow<List<QueueEntry>>

    suspend fun setQueue(items: List<QueueEntry>, startIndex: Int, positionMs: Long = 0)
    fun play()
    fun pause()
    fun seekTo(positionMs: Long)
    fun next()
    fun previous()
    fun setShuffle(enabled: Boolean)
    fun setRepeat(mode: RepeatMode)
    fun setSpeed(speed: Float)

    suspend fun persistSession()
    suspend fun restoreSession(): Boolean
}
```

**Regla de oro:** `PlaybackEngine` no importa `AudiusProvider` ni
`SpotifyProvider`. Solo conoce `PlaybackProvider` registrados por id.

### 7.3 Diagrama objetivo

```mermaid
flowchart TB
    UI["Compose UI"] --> VM["VibeViewModel"]
    VM --> ENG["PlaybackEngine"]
    VM --> CAT["MusicProviderRegistry"]
    ENG --> Q["QueueStore / SessionStore"]
    ENG --> RES["SourceResolver"]
    RES --> PP1["AudiusPlaybackProvider"]
    RES --> PP2["LocalPlaybackProvider"]
    RES --> PP3["DownloadPlaybackProvider"]
    RES --> PP4["YouTubeOfficialPlaybackProvider"]
    RES --> PP5["SpotifyOfficialPlaybackProvider"]
    CAT --> MP1["AudiusProvider"]
    CAT --> MP2["YouTubeMusicProvider"]
    CAT --> MP3["SpotifyProvider"]
    ENG --> EX["ExoPlayer / MediaSession"]
    EX --> CACHE["AudioCache"]
    ENG --> MATCH["MatchService"]
    MATCH --> CAT
```

**[INFERIDO]** como diseño. La parte izquierda ya existe como contrato
(`PlaybackEngine`, `Media3PlaybackEngine`) y la parte de proveedores de audio
como base (`PlaybackProvider`, `AudiusPlaybackProvider`,
`LocalPlaybackProvider`, `PlaybackProviderRegistry`); el cableado del
`SourceResolver` al motor es la fase siguiente.

### 7.4 Modelo de cola y sesión

```kotlin
data class QueueEntry(
    val entryId: String,          // id de esta entrada en la cola
    val key: TrackKey,            // identidad estable
    val meta: TrackMeta,          // metadatos para UI/notificación
    val requestedBy: String? = null,
    val tier: QueueTier = QueueTier.CONTEXT,
    val addedAt: Long = 0
)
```

- `entryId` permite la misma canción dos veces en la cola.
- `key` permite volver a resolver aunque cambie la URL.
- `meta` evita consultar la red para pintar la notificación.
- `tier` conserva la semántica de OpenTune (contexto/manual/autoplay).

**Migración desde 3.2.0:** el `PlaybackSessionStore` actual guarda `Track`.
Se mantiene el decodificador antiguo y se convierte a `QueueEntry`:

- `providerId`: se deduce de `Track.source` (`AUDIUS`, `LOCAL`, `DOWNLOAD`,
  `IMPORTED`, `YOUTUBE`, `ONLINE`).
- `trackId`: se deduce del id actual (`audius:track:<id>`, `youtube:<id>`,
  `download:<uuid>`, etc.).
- `meta`: los campos actuales.
- Si no se puede deducir, se usa `providerId = "legacy"` y la URI actual como
  fuente de último recurso.

Así una sesión de 3.2.0 se restaura sin pérdida y se reescribe en el formato
nuevo en el siguiente guardado. **[INFERIDO]** como plan; requiere pruebas.

### 7.5 Resolución y recuperación

```mermaid
stateDiagram-v2
    [*] --> Idle
    Idle --> Resolving: play(entry)
    Resolving --> Ready: PlaybackSource válida
    Resolving --> Fallback: proveedor falla
    Fallback --> Resolving: siguiente proveedor
    Fallback --> Failed: sin opciones
    Ready --> Playing: ExoPlayer READY
    Playing --> Buffering: sin datos
    Buffering --> Playing: datos
    Buffering --> Recovering: timeout
    Recovering --> Resolving: reintento
    Recovering --> Ready: caché/descarga
    Playing --> Ended: fin
    Ended --> Resolving: siguiente
    Failed --> Idle: usuario decide
```

Reglas:

1. **Timeout de resolución** corto (p. ej. 8 s) y reintento con otro proveedor.
2. **Degradación**: full → preview → descarga local; nunca al revés.
3. **Errores permanentes** (404, no autorizado, DRM) no se reintentan en bucle.
4. **Errores transitorios** (timeout, 5xx, red) se reintentan con backoff.
5. **Cambio de calidad** con prebuffer y fallback, sin perder la posición.
6. **La cola no se borra** por un fallo de fuente.

### 7.6 Coincidencias

VibeMusic ya tiene `TrackMatchEngine`; el diseño objetivo lo convierte en un
servicio reutilizable:

- **Entrada**: título, artistas, álbum, duración, ISRC, versión.
- **Candidatos**: proveedor de destino.
- **Puntuación**: título > artista > duración > álbum > versión.
- **Umbral**: configurable (`Exacta`, `Equilibrada`, `Tolerante`).
- **Resultado**: `Matched(key, confidence)`, `Ambiguous(candidates)`,
  `Missing`.
- **Caché**: por huella normalizada + proveedor de destino + versión.
- **Nunca** guardar un match dudoso como si fuera exacto.

### 7.7 Cuentas y sincronización

| Proveedor | Autenticación propuesta | Sync |
|---|---|---|
| Audius | Ninguna (API pública). | No aplica. |
| YouTube Music | **OAuth oficial de Google** si se habilita; nunca cookie capturada en VibeMusic. | Biblioteca, listas, likes, historial, suscripciones, solo con permisos concedidos. |
| Spotify | **OAuth oficial con PKCE** y scopes mínimos (`playlist-read-private`, `user-library-read`, etc.). | Listas, liked songs, perfil; escritura solo si el usuario lo autoriza. |
| YouTube (vídeo) | IFrame oficial; sin cookies. | No aplica. |

**Decisión:** VibeMusic no debe reutilizar el login por cookie de OpenTune. Es
frágil, difícil de revocar y mezcla sesión web con app. La vía correcta es
OAuth oficial y un almacén cifrado de tokens con refresh. **[INFERIDO]**

### 7.8 Seguridad

- Tokens en `EncryptedSharedPreferences`/Keystore, nunca en logs.
- Sin cookies de terceros en backups.
- Sin `WebView` que inyecte credenciales en la app.
- Sin endpoints internos como base de producto.
- Sin descarga de audio no autorizado.
- Los `PlaybackProvider` declaran capacidades y no pueden devolver una URL que
  no hayan autorizado.
- Auditoría de dependencias y de permisos.

### 7.9 Compatibilidad con 3.2.0

- `Track` se mantiene como modelo de UI durante la transición.
- `PlaybackSessionStore` sigue leyendo el formato antiguo.
- `PlayerController` se envuelve, no se elimina de golpe.
- `MusicProvider` actual se conserva; se amplía con valores por defecto.
- Room: nueva tabla aditiva, sin tocar columnas existentes.
- Los `TrackSource` actuales se mapean a `providerId`; no se borran.

---

## 8. Orden de implementación

Cada paso debe terminar con: pruebas unitarias, build **Debug**, build
**Release**, pruebas de integración posibles y verificación en emulador. No se
declara «conectado» por ver una pantalla de login ni «reproduce» por ver
metadatos.

### Paso 1 — Consolidar el motor de reproducción

**Objetivo:** una sola interfaz `PlaybackEngine` y un solo estado, sin cambiar
el comportamiento de 3.2.0.

- Crear `playback/PlaybackEngine.kt` con `EngineState`, `QueueEntry`,
  `RepeatMode`.
- Crear `playback/Media3PlaybackEngine.kt` que delegue en `PlayerController`.
- Migrar el ViewModel a `PlaybackEngine` en las llamadas de reproducción.
- Mantener `PlayerController` como implementación interna.
- Pruebas: codec de sesión, mapeo `Track` ↔ `QueueEntry`, estados.
- Criterio: la app se comporta igual; los 158 tests siguen pasando.

**Archivos:** `PlayerController.kt`, `PlaybackSessionStore.kt`,
`VibeViewModel.kt`, `PlaybackEngine.kt`, `Media3PlaybackEngine.kt`,
`PlaybackSessionCodecTest.kt`.

### Paso 2 — Separar proveedores de música y audio

**Objetivo:** `MusicProvider` (catálogo) y `PlaybackProvider` (audio) con
Audius como primera implementación.

- Ampliar `MusicProvider` con `getTrack`, `getAlbum`, `getPlaylist`,
  `getLibrary`, `getRecommendations` y valores por defecto.
- Crear `PlaybackProvider`, `PlaybackSource`, `QualityOption`,
  `DownloadGrant`.
- Implementar `AudiusPlaybackProvider` devolviendo la URL actual de Audius.
- Implementar `LocalPlaybackProvider` y `DownloadPlaybackProvider`.
- Crear `SourceResolver` con registro por `providerId`.
- Pruebas: resolución, capacidades, denegación de descarga, selección de
  calidad.
- Criterio: Audius suena exactamente igual; local y descargas siguen igual.

**Archivos:** `data/provider/*`, `data/model/Track.kt`, `playback/SourceResolver.kt`,
tests nuevos.

### Paso 3 — Mejorar cola y sesión

**Objetivo:** cola con identidad, niveles y restauración completa.

- Añadir `QueueEntry` y `QueueTier`.
- Guardar `entryId`, `TrackKey`, `meta`, `tier`, `shuffle`, `repeat`, índice y
  posición.
- Restaurar también previews/YouTube cuando su proveedor pueda resolverlos.
- Conservar lectura del formato 3.2.0.
- Pruebas: ida/vuelta, migración, mismo tema dos veces, cola vacía, índice
  fuera de rango.
- Criterio: cerrar y abrir la app devuelve la misma cola, pausada, en el mismo
  segundo.

### Paso 4 — Resolución y recuperación

**Objetivo:** reproducción tolerante a fallos.

- `SourceResolver` con timeouts, reintentos y fallback.
- Caché de fuentes con caducidad.
- Recuperación: descarga local → otro proveedor → reintento.
- Errores permanentes vs transitorios.
- Cambio de calidad con prebuffer (si se implementa).
- Pruebas: timeout, 404, 403, URL caducada, sin red, descarga corrupta.
- Criterio: un fallo de red no borra la cola ni deja el player bloqueado.

### Paso 5 — Mejorar coincidencias

**Objetivo:** importar con confianza y sin duplicados.

- Extraer `MatchService` de `TrackMatchEngine`.
- Añadir ISRC cuando exista.
- Añadir caché de matches y estados `Matched`/`Ambiguous`/`Missing`.
- Integrar en importación de Spotify/YouTube/CSV.
- Pruebas: covers, directos, remaster, feat., duración, artista placeholder.
- Criterio: misma lista importada dos veces no duplica; los no encontrados se
  listan.

### Paso 6 — Consolidar YouTube Music

**Objetivo:** una integración oficial, no una cookie.

- Evaluar OAuth de Google con scopes de YouTube.
- `YouTubeMusicProvider` con `getLibrary`, `getPlaylist`, `getRecommendations`,
  `sync`.
- Almacén cifrado de tokens y refresh.
- Sin WebView de cookies.
- Pruebas: tokens caducados, refresh, revocación, sin conexión.
- Criterio: la biblioteca se lee con permisos oficiales; el usuario puede
  revocar el acceso.

### Paso 7 — Consolidar Spotify por vías autorizadas

**Objetivo:** cuenta y sync con Web API oficial.

- OAuth PKCE con scopes mínimos.
- `SpotifyProvider` con listas, liked songs, perfil.
- Importación de listas propias y públicas.
- Sin GraphQL interno, sin TOTP, sin cookies.
- Pruebas: PKCE, refresh, paginación, 429, listas privadas.
- Criterio: el usuario conecta Spotify, ve sus listas y puede revocar.

### Paso 8 — Mejorar la sincronización de biblioteca

**Objetivo:** una biblioteca coherente con varios proveedores.

- Tabla de enlaces `track_links` (identidad local ↔ proveedor).
- Sincronización incremental por revisión/fecha.
- Resolución de conflictos y duplicados.
- Estado visible: sincronizado, pendiente, error, sin conexión.
- Pruebas: migración, merge, borrado remoto, cambio de cuenta.
- Criterio: no se pierden favoritos/listas y no se duplican canciones.

### 8.1 Matriz de pruebas mínima

| Área | Unitarias | Instrumentadas |
|---|---|---|
| Codec de sesión | ida/vuelta, versión, límites | — |
| Cola | orden, tier, shuffle, repeat, índice | restauración real |
| Resolución | timeouts, fallback, caducidad | ExoPlayer con URL falsa |
| Descarga | autorización, denegación, reanudación | servicio en emulador |
| Coincidencias | título/artista/duración/versión | — |
| Migración Room | 1→4 y 4→5 | `MigrationTestHelper` |
| Cuenta | token caducado, refresh, revocación | flujo OAuth simulado |
| Sync | incremental, borrado, conflicto | — |

### 8.2 Puertas de calidad

1. `.\gradlew.bat --no-daemon testDebugUnitTest` en verde.
2. `.\gradlew.bat --no-daemon assembleDebug` en verde.
3. `.\gradlew.bat --no-daemon assembleRelease` en verde.
4. Instalación en emulador y reproducción real de una pista Audius.
5. Restauración tras cerrar y abrir.
6. Verificación de que no se borran datos de 3.2.0.

---

## 9. Dependencias, límites y lo que no se puede verificar

### 9.1 Dependencias de OpenTune

- Media3 `exoplayer`, `session`, `datasource`, `ui`; `@UnstableApi` en el
  pipeline de audio. **[VERIFICADO EN CÓDIGO]**
- `NewPipeExtractor` para el último recurso de resolución.
  **[VERIFICADO EN CÓDIGO]**
- OkHttp, kotlinx.serialization, WorkManager, Coil.
  **[VERIFICADO EN CÓDIGO]**
- `androidx.media3.cast` y DLNA propio. **[VERIFICADO EN CÓDIGO]**

### 9.2 Dependencias de VibeMusic

- Media3 `exoplayer` + `session`. **[VERIFICADO EN CÓDIGO]**
- Room + KSP. **[VERIFICADO EN CÓDIGO]**
- Compose Material3. **[VERIFICADO EN CÓDIGO]**
- Credential Manager + Google ID. **[VERIFICADO EN CÓDIGO]**
- Sin WorkManager para descargas (servicio propio). **[VERIFICADO EN CÓDIGO]**

### 9.3 Límites de la auditoría

| Límite | Consecuencia |
|---|---|
| Sin credenciales de Spotify/YouTube | No se probó login real, listas privadas, likes ni sync. |
| Sin dispositivo físico | Bluetooth, auriculares, Android Auto y pantalla bloqueada no se probaron. |
| Sin hardware Cast | Cast/DLNA no se probó. |
| Endpoints internos | Su comportamiento futuro no está garantizado. |
| GPL-3.0 | No se copia código de OpenTune. |

### 9.4 Decisiones legales y de producto

- **Audius** sigue siendo la única fuente de audio completo en VibeMusic.
- **YouTube** se usa para metadatos/importación y reproducción **oficial**
  embebida; no se extrae audio.
- **Spotify** se usa para metadatos/importación y, si se implementa, Web API
  oficial con OAuth; no se reproduce audio ni se usan endpoints internos.
- **OpenTune** se usa como referencia de patrones, no como base de código.

### 9.5 Qué no se debe presentar como verificado

- Que el login de YouTube Music «funciona» solo porque el WebView carga.
- Que una conexión Spotify «funciona» solo porque hay cookie.
- Que la reproducción «funciona» solo porque hay metadatos o una URL.
- Que el sync «funciona» sin probar listas privadas, cambios y borrados.
- Que Android Auto «funciona» sin un coche o emulador de Auto.

---

## 10. Índice de archivos citados

### 10.1 OpenTune

| Archivo | Para qué |
|---|---|
| `core/src/main/java/com/opentune/playback/PlaybackService.kt` | Servicio, cola, errores, calidad, crossfade, historial, notificación. |
| `core/src/main/java/com/opentune/playback/PlayerConnection.kt` | Puente UI ↔ `MediaController`; buffering y estado. |
| `core/src/main/java/com/opentune/playback/SongSources.kt` | `ResolvingDataSource` + `CacheDataSource`. |
| `core/src/main/java/com/opentune/playback/MediaItems.kt` | `Song` ↔ `MediaItem`, URI lógica, tiers. |
| `core/src/main/java/com/opentune/playback/QueueStore.kt` | Persistencia de cola. |
| `core/src/main/java/com/opentune/playback/QueueTimeline.kt` | Orden y repetición. |
| `core/src/main/java/com/opentune/playback/Autoplay.kt` | Radio automática. |
| `core/src/main/java/com/opentune/playback/SmartShuffle.kt` | Mezcla ponderada. |
| `core/src/main/java/com/opentune/playback/Crossfade.kt` | Mezcla de dos reproductores. |
| `core/src/main/java/com/opentune/playback/AudioCache.kt` | Caché LRU. |
| `core/src/main/java/com/opentune/playback/CarLibrary.kt` | Android Auto. |
| `core/src/main/java/com/opentune/data/innertube/Innertube.kt` | Cliente, firma, sesión, browse, rate. |
| `core/src/main/java/com/opentune/data/innertube/StreamResolver.kt` | Resolución de streams y calidad. |
| `core/src/main/java/com/opentune/data/account/AccountStore.kt` | Cuentas y cookies. |
| `core/src/main/java/com/opentune/data/account/SessionPairing.kt` | Emparejamiento cifrado. |
| `core/src/main/java/com/opentune/data/history/History.kt` | Historial local. |
| `core/src/main/java/com/opentune/data/history/AccountHistory.kt` | Historial de la cuenta. |
| `core/src/main/java/com/opentune/data/spotify/Spotify.kt` | Enlaces y embed público. |
| `core/src/main/java/com/opentune/data/spotify/SpotifyWebPlayer.kt` | GraphQL interno, tokens, TOTP. |
| `core/src/main/java/com/opentune/data/spotify/SpotifyLibrary.kt` | Listas, mixes y likes. |
| `core/src/main/java/com/opentune/data/spotify/SpotifySync.kt` | Sync de listas. |
| `core/src/main/java/com/opentune/data/spotify/SpotifyLikes.kt` | Likes hacia Spotify. |
| `core/src/main/java/com/opentune/data/reco/SpotifyRadio.kt` | Radio/recomendaciones. |
| `core/src/main/java/com/opentune/data/spotify/PlaylistImport.kt` | Match Spotify → YouTube Music. |
| `app/src/main/java/com/opentune/ui/account/LoginScreen.kt` | Login WebView de Google. |
| `app/src/main/java/com/opentune/ui/spotify/SpotifyConnectActivity.kt` | Login WebView de Spotify. |
| `app/src/main/java/com/opentune/ui/spotify/SpotifyConnection.kt` | Estado y sync. |

### 10.2 VibeMusic

| Archivo | Para qué |
|---|---|
| `app/src/main/java/com/vibemusic/app/playback/PlayerController.kt` | Motor y cola actuales. |
| `app/src/main/java/com/vibemusic/app/playback/PlaybackEngine.kt` | Contrato único de reproducción. |
| `app/src/main/java/com/vibemusic/app/playback/Media3PlaybackEngine.kt` | Adaptador Media3 del contrato. |
| `app/src/main/java/com/vibemusic/app/playback/SourceResolver.kt` | Resolución perezosa, caché, caducidad y recuperación controlada. |
| `app/src/main/java/com/vibemusic/app/data/provider/PlaybackProvider.kt` | Contrato de audio y modelos de fuente. |
| `app/src/main/java/com/vibemusic/app/data/provider/AudiusPlaybackProvider.kt` | Resolución y descarga autorizada de Audius. |
| `app/src/main/java/com/vibemusic/app/data/provider/LocalPlaybackProvider.kt` | Archivos locales, descargas e importados. |
| `app/src/main/java/com/vibemusic/app/data/provider/PlaybackProviderRegistry.kt` | Registro y selección de proveedor de audio. |
| `app/src/main/java/com/vibemusic/app/playback/MusicPlaybackService.kt` | Servicio y sesión. |
| `app/src/main/java/com/vibemusic/app/playback/PlaybackSessionStore.kt` | Snapshot de sesión. |
| `app/src/main/java/com/vibemusic/app/data/MusicRepository.kt` | Biblioteca, descargas, historial. |
| `app/src/main/java/com/vibemusic/app/data/provider/MusicProvider.kt` | Interfaz de catálogo. |
| `app/src/main/java/com/vibemusic/app/data/provider/AudiusProvider.kt` | Proveedor Audius. |
| `app/src/main/java/com/vibemusic/app/data/audius/AudiusModels.kt` | Modelo y URIs de Audius. |
| `app/src/main/java/com/vibemusic/app/data/model/Track.kt` | Modelo de reproducción. |
| `app/src/main/java/com/vibemusic/app/data/playlistimport/TrackMatchEngine.kt` | Coincidencias. |
| `app/src/main/java/com/vibemusic/app/data/playlistimport/SpotifyPlaylistImporter.kt` | Importación Spotify. |
| `app/src/main/java/com/vibemusic/app/data/playlistimport/YouTubePlaylistImporter.kt` | Importación YouTube. |
| `app/src/main/java/com/vibemusic/app/data/auth/GoogleAuthManager.kt` | Login Google (perfil). |
| `app/src/main/java/com/vibemusic/app/data/youtube/YouTubeService.kt` | Búsqueda YouTube. |
| `app/src/main/java/com/vibemusic/app/ui/screens/YouTubePlayerScreen.kt` | IFrame oficial. |
| `app/src/main/java/com/vibemusic/app/data/download/SongDownloadResolver.kt` | Reglas de descarga. |
| `app/src/main/java/com/vibemusic/app/data/db/VibeMusicDatabase.kt` | Room v4. |
| `app/src/main/java/com/vibemusic/app/data/db/Entities.kt` | Entidades. |
| `app/src/main/java/com/vibemusic/app/viewmodel/VibeViewModel.kt` | Orquestación de UI. |
| `app/src/test/java/com/vibemusic/app/playback/PlaybackSessionCodecTest.kt` | Pruebas de sesión. |
| `app/src/test/java/com/vibemusic/app/playback/SourceResolverTest.kt` | Pruebas de resolución, caché, caducidad y circuito. |
| `app/src/test/java/com/vibemusic/app/data/provider/PlaybackProvidersTest.kt` | Pruebas de proveedores de audio. |
| `app/src/test/java/com/vibemusic/app/data/playlistimport/TrackMatchEngineTest.kt` | Pruebas de match. |

---

## 11. Estado implementado en esta auditoría

Además de este documento, se añadió el **primer incremento seguro** de la
arquitectura objetivo, sin cambiar el comportamiento de reproducción de 3.2.0:

| Archivo nuevo | Papel | Pruebas |
|---|---|---|
| `app/src/main/java/com/vibemusic/app/playback/PlaybackEngine.kt` | Contrato único de reproducción para la UI. | Compilación + uso desde el ViewModel. |
| `app/src/main/java/com/vibemusic/app/playback/Media3PlaybackEngine.kt` | Adaptador que delega en `PlayerController` sin añadir lógica. | Delegación verificada por compilación y suite existente. |
| `app/src/main/java/com/vibemusic/app/data/provider/PlaybackProvider.kt` | `PlaybackSource`, `PlaybackQuality`, `AuthorizedDownload`, capacidades. | `PlaybackProvidersTest`. |
| `app/src/main/java/com/vibemusic/app/data/provider/AudiusPlaybackProvider.kt` | Resuelve solo URLs oficiales de Audius y autoriza descarga solo con `downloadUrl` oficial. | `AudiusPlaybackProviderTest`. |
| `app/src/main/java/com/vibemusic/app/data/provider/LocalPlaybackProvider.kt` | Archivos locales, descargas, importados y demo. | `LocalPlaybackProviderTest`. |
| `app/src/main/java/com/vibemusic/app/data/provider/PlaybackProviderRegistry.kt` | Selección por `supports(track)` y resolución delegada. | `PlaybackProviderRegistryTest`. |
| `app/src/test/java/com/vibemusic/app/data/provider/PlaybackProvidersTest.kt` | 15 pruebas de selección, resolución, rechazo de hosts ajenos y descarga autorizada. | Todas en verde. |

**Cambio aplicado en el ViewModel:** `VibeViewModel` ya no llama directamente a
`PlayerController`; usa `PlaybackEngine`/`Media3PlaybackEngine`. Es una
sustitución mecánica: el adaptador reenvía cada llamada al mismo objeto, por lo
que el flujo de audio, la cola y la sesión no cambian.
**[VERIFICADO EN CÓDIGO]**

**Verificación ejecutada:**

- `testDebugUnitTest`: **186 pruebas, 0 fallos, 26 suites** (resultado final tras
  la integración del `SourceResolver`).
- `assembleDebug`: correcto.
- `assembleRelease`: correcto.
- Verificación en emulador (`Medium_Phone_API_37.0`): **sí ejecutada** en la fase
  de integración del `SourceResolver`; ver §12.8. **[VERIFICADO]**

**Lo que este incremento no hace todavía:** no añade caché de bytes ni
precarga de audio, no cambia la cola persistida, no toca Room y no conecta
YouTube Music ni Spotify. Es la base sobre la que se aplican los pasos 3–8.

---

## 12. Integración real de proveedores (fase actual)

Esta fase conecta la abstracción de proveedores con el motor de reproducción.
El objetivo se cumple: `PlayerController` deja de depender de Audius o de la
biblioteca local y pasa a resolver cada canción mediante
`SourceResolver` + `PlaybackProviderRegistry`. **[VERIFICADO EN CÓDIGO]**

### 12.1 Arquitectura después de la integración

```mermaid
flowchart TB
    UI["Compose UI"] --> VM["VibeViewModel"]
    VM --> ENG["PlaybackEngine<br/>Media3PlaybackEngine"]
    ENG --> PC["PlayerController"]
    PC --> SR["SourceResolver<br/>caché + caducidad + reintentos"]
    SR --> REG["PlaybackProviderRegistry"]
    REG --> AP["AudiusPlaybackProvider"]
    REG --> LP["LocalPlaybackProvider"]
    PC --> EX["MediaController<br/>MusicPlaybackService / ExoPlayer"]
    PC --> SS["PlaybackSessionStore<br/>snapshot JSON"]
    PC --> Q["Cola Media3<br/>MediaItem"]
    EX --> NET["api.audius.co"]
    EX --> FILE["file:// / content://"]
```

Cambios concretos:

| Archivo | Cambio |
|---|---|
| `app/src/main/java/com/vibemusic/app/playback/SourceResolver.kt` | Nuevo. Única puerta de resolución; caché por identidad, caducidad, validación de esquema, reintentos acotados y circuito de fallos. |
| `app/src/main/java/com/vibemusic/app/playback/PlayerController.kt` | Usa `SourceResolver`; resuelve la pista de inicio, calienta la siguiente, recupera errores y conserva la URI original en extras. |
| `app/src/test/java/com/vibemusic/app/playback/SourceResolverTest.kt` | Nuevo. 13 pruebas de selección, resolución, caducidad, red, circuito y compatibilidad. |

### 12.2 Flujo real de resolución

1. La UI llama a `PlaybackEngine.playQueue(tracks, index)`.
2. `PlayerController` incrementa una generación de reproducción y comprueba si
   la pista de inicio tiene proveedor.
3. Si no lo tiene (por ejemplo una vista previa `ONLINE`), se usa el
   comportamiento anterior: el `MediaItem` conserva su URI.
4. Si lo tiene, `SourceResolver.resolve(start)`:
   - devuelve la fuente cacheada si sigue vigente;
   - si el proveedor está en periodo de espera, no lo llama;
   - pide la fuente al proveedor en `Dispatchers.IO`;
   - valida que la URI sea utilizable y del esquema correcto;
   - reintenta como máximo `maxAttempts` veces;
   - cachea el resultado con proveedor, identidad y fecha.
5. `applyQueue` construye los `MediaItem`: la pista de inicio usa la fuente
   resuelta; el resto usa la caché si existe o su URI original.
6. `MediaController.setMediaItems(...)`, `prepare()` y `play()`.
7. La URI original se guarda en el extra `vibe.originalUri`, de modo que
   `persistSession` nunca escribe una URL caducable como identidad.
8. En cada transición, `warmUpcoming()` resuelve **solo la siguiente** pista y
   reemplaza su `MediaItem` si la fuente cambió. La pista que está sonando no se
   toca.
9. Al cerrar, la cola se guarda igual que en 3.2.0. Al abrir, se restaura
   pausada y la resolución vuelve a ocurrir cuando haga falta.

**[VERIFICADO EN CÓDIGO]** para el flujo; **[SIN VERIFICAR]** en un dispositivo
físico.

### 12.3 Selección de proveedor

- `PlaybackProviderRegistry.providerFor(track)` recorre los proveedores en
  orden y devuelve el primero cuyo `supports(track)` sea verdadero.
- `AudiusPlaybackProvider` solo acepta `TrackSource.AUDIUS` y URIs que
  empiecen por `https://api.audius.co/v1/tracks/`.
- `LocalPlaybackProvider` acepta `DEMO`, `LOCAL`, `DOWNLOAD` e `IMPORTED`.
- Un `TrackSource.ONLINE` o `YOUTUBE` sin proveedor **no se rompe**: conserva
  el camino anterior y no se le inventa una fuente.
- El proveedor de metadatos (`MusicProvider`) y el de audio
  (`PlaybackProvider`) son interfaces distintas; ninguno se deduce del otro.

**[VERIFICADO EN CÓDIGO]**

### 12.4 Validación antes de Media3

`SourceResolver.isValid` aplica dos reglas:

| Naturaleza | Esquemas aceptados |
|---|---|
| Fuente local (`isLocal = true`) | `file`, `content`, `android.resource` |
| Fuente remota | `https` |

Una URI vacía, `ftp://` o un `http://` remoto se rechazan. Esto impide que un
proveedor defectuoso entregue a Media3 una ubicación arbitraria o degradada.
**[VERIFICADO EN CÓDIGO]**

### 12.5 Recuperación de errores

```mermaid
stateDiagram-v2
    [*] --> Playing
    Playing --> Error: onPlayerError
    Error --> Unsupported: sin proveedor
    Error --> Window: proveedor disponible
    Window --> Resolving: dentro del presupuesto
    Window --> Reported: presupuesto agotado
    Resolving --> Playing: nueva fuente + misma posición
    Resolving --> Reported: el proveedor no resuelve
    Reported --> [*]: usuario decide
```

- **Sin proveedor**: se muestra el error existente; no se reintenta.
- **Con proveedor**: se invalida la fuente cacheada, se cuenta el fallo y se
  vuelve a resolver con `force = true`.
- **Misma canción y misma posición**: se reemplaza el `MediaItem`, se hace
  `seekTo(index, position)`, `prepare()` y `play()`.
- **Nunca se salta a otra canción** de forma silenciosa.
- **Circuito**: máximo 2 recuperaciones automáticas por canción en una ventana
  de 60 s. Al agotarse, se informa y se espera una acción del usuario.
- **Reintento manual**: `retryPlayer()` limpia el presupuesto de esa canción y
  fuerza una resolución nueva.
- **Reintentos del proveedor**: `SourceResolver` hace como máximo 2 intentos por
  resolución y, tras 3 fallos consecutivos, aplica un enfriamiento de 60 s.

**[VERIFICADO EN CÓDIGO]** para la lógica; el comportamiento exacto ante
errores reales de red queda **[SIN VERIFICAR]**.

### 12.6 Compatibilidad conservada

| Función | Estado |
|---|---|
| Audius | La URI resuelta es exactamente la misma que en 3.2.0. |
| Local, demo, importados y descargas | Misma URI `file://`/`content://`, marcada como local. |
| Cola y segundo plano | Sin cambios: sigue siendo la cola de `MediaController`. |
| Notificación y controles | Sin cambios: `MusicPlaybackService` no se tocó. |
| Restauración de sesión | Mismo snapshot y misma restauración pausada. |
| Historial y listas | Sin cambios: Room no se tocó. |
| Vistas previas `ONLINE` y YouTube | Conservan el camino anterior; no se declaran reproducibles por proveedor. |

**[VERIFICADO EN CÓDIGO]** por inspección y por la suite existente.

### 12.7 Pruebas de esta fase

`SourceResolverTest` cubre:

1. Selección del proveedor que declara la pista.
2. Pista sin proveedor compatible.
3. Fuente vacía y fuente remota no HTTPS.
4. Fuente local válida.
5. Caché y ausencia de resolución duplicada.
6. Caducidad y nueva resolución.
7. Error transitorio con reintentos acotados.
8. Enfriamiento tras fallos consecutivos.
9. Resolución forzada tras error de reproducción.
10. Conservación de identidad y metadatos.
11. `materialize` sin trabajo nuevo.
12. Compatibilidad con Audius y local mediante el registro por defecto.
13. Fuente recuperada inválida.

**Resultado real:** `testDebugUnitTest` → **186 pruebas, 0 fallos, 26 suites**.
`connectedDebugAndroidTest` → **2 pruebas, 0 fallos**.
`assembleDebug` y `assembleRelease` → correctos.

### 12.8 Verificación en emulador

Dispositivo: `emulator-5554`, AVD `Medium_Phone_API_37.0`, APK Debug instalado
tras desinstalar la versión previa. **[VERIFICADO]**

| Prueba | Resultado |
|---|---|
| Arranque de la app | Correcto, proceso vivo, sin `FATAL EXCEPTION`. |
| Reproducción local/demo | `PlaybackState.PLAYING`, metadatos «Crimson Drive — Vibe Machine», sin errores. |
| Cambio de pista | `KEYCODE_MEDIA_NEXT` pasó a «Solar Flare — Atlas Bloom»; `active item id=1`, buffering correcto. |
| Restauración de sesión | `force-stop` + relanzar: estado `PAUSED`, misma pista y posición (~4,3 s). |
| Audius real | Pista de tendencias reproducida con `SourceResolver`/`AudiusPlaybackProvider`: `PLAYING`, 78 s de buffer. |
| Sin conexión | Modo avión + nueva pista Audius: estado `ERROR`, mensaje «Sin conexión. Este contenido necesita Internet.», sin bucle ni cierre. |
| Reintento manual | Red restaurada + «Reintentar»: vuelve a `PLAYING` en la misma pista. |
| Pruebas instrumentadas | `connectedDebugAndroidTest`: **2/2 correctas**. |

La reproducción, la transición, la restauración y la recuperación usan el mismo
camino de proveedores que se describe arriba. **[VERIFICADO]**

### 12.9 Publicación

La integración se publicó como **VibeMusic 3.3.x** sin tocar la release 3.2.0,
que conserva su APK y su hash originales. **[VERIFICADO]**

| Versión | Commit | Release | Contenido |
|---|---|---|---|
| 3.3.0 | `e4bc0ab` | [v3.3.0](https://github.com/DMorenoH0/VibeMusic/releases/tag/v3.3.0) | Integración de proveedores y `SourceResolver`. |
| 3.3.1 | `655348e` | [v3.3.1](https://github.com/DMorenoH0/VibeMusic/releases/tag/v3.3.1) | Mismo código; corrige las notas de publicación de 3.3.0. |

Datos verificados de 3.3.1:

- APK: `VibeMusic.apk`, 26 142 369 bytes, `versionCode 12`,
  `versionName 3.3.1`.
- SHA-256:
  `bd46f3e3fc8a4cf5fca28c070080a946f1a1c8c0c58880a5a144a7d82980d6dc`.
- Firma: `CN=VibeMusic Release`, SHA-256
  `c66fddabfae51026cbf504c60d85354ecec18059bd6ac613729fb0327db57e45`,
  la misma que las versiones anteriores.
- CI: workflow «Build and publish VibeMusic APK», ejecución
  [47712528784](https://github.com/DMorenoH0/VibeMusic/actions/runs/47712528784),
  conclusión `success`.
- Instalación limpia del APK firmado en `emulator-5554`: arranca y reproduce
  «Crimson Drive — Vibe Machine» con `PlaybackState.PLAYING`, sin errores.

**[VERIFICADO]** en CI, emulador y descarga real del APK.

### 12.10 Limitaciones pendientes

- No hay caché de bytes ni precarga de audio: cada reproducción vuelve a pedir
  el stream.
- La resolución se hace al iniciar y al calentar la siguiente pista; un salto
  manual de varios elementos puede usar una URI aún no resuelta y depender de la
  recuperación.
- La cola persistida sigue siendo el formato de 3.2.0; aún no guarda
  `providerId`/`TrackKey` explícitos.
- No hay cambio de calidad en caliente.
- No hay verificación en dispositivo físico, Bluetooth, auriculares ni Android
  Auto; solo emulador. **[SIN VERIFICAR]**
- YouTube Music y Spotify siguen fuera del motor; sus pasos corresponden a las
  fases 6 y 7.

**[VERIFICADO EN CÓDIGO]** para lo ausente; **[SIN VERIFICAR]** para hardware.

---

## 13. Conclusión

OpenTune demuestra que un reproductor sólido no se construye alrededor de una
URL, sino alrededor de **identidad + metadatos + resolución perezosa + cola
persistente + recuperación**. Su login de YouTube Music es funcional pero
frágil por diseño (cookie de WebView); su integración de Spotify es potente
para importar y sincronizar, pero depende de endpoints internos y **no
reproduce audio de Spotify**.

VibeMusic ya tiene la base correcta: Media3, un `PlayerController` único,
sesión persistida, Room estable, Audius como fuente completa y un motor de
coincidencias. Lo que falta no es «más UI», sino la **capa intermedia**:
`PlaybackEngine`, `MusicProvider`/`PlaybackProvider`, resolución con
recuperación, cola con identidad y una integración de cuentas **oficial**.

El orden propuesto protege lo que ya funciona: primero envolver el motor,
después separar proveedores, luego cola, resolución, coincidencias, YouTube
Music, Spotify autorizado y, al final, sincronización. Cada paso es aditivo,
probado y verificable. Ningún paso requiere copiar código de OpenTune ni
extraer audio de YouTube o Spotify.
