# Arquitectura de OpenTune: estudio técnico para VibeMusic

Estudio hecho el **4 de diciembre de 2026** sobre el repositorio real de
OpenTune (`justshivv/Opentune`), clonado en
`C:\Users\david\AppData\Local\Temp\opencode\opentune`, commit **`0eff07f`**,
`versionName = "1.1.0"`, `versionCode = 47`.

Este documento no copia código ni propone copiarlo. OpenTune está publicado
bajo **GPL-3.0**; VibeMusic es un proyecto distinto y solo reutiliza **ideas,
patrones y decisiones de diseño** que se pueden volver a implementar de forma
original. Cuando una función depende de extracción no autorizada de YouTube,
queda descrita pero **no se adapta**.

## Convenciones de evidencia

Cada afirmación se marca con una de estas etiquetas:

- **[CÓDIGO]** confirmado leyendo el archivo indicado del clon.
- **[DOC]** solo aparece en documentación, README o comentarios, sin código que
  lo respalde.
- **[NO VERIFICADO]** no se pudo ejecutar, probar en dispositivo ni confirmar
  con datos reales durante esta auditoría.
- **[FUERA DE ALCANCE]** existe en OpenTune, pero VibeMusic no lo adoptará por
  licencias, condiciones de uso o coste de mantenimiento.

El objetivo no es «clonar OpenTune», sino entender qué piezas son
técnicamente sólidas y cuáles se pueden trasladar a un reproductor Android
basado en **Media3/ExoPlayer, Room, corrutinas/Flow y Compose**, con **Audius**
como única fuente de audio completo.

---

## 1. Alcance, método y mapa general

### 1.1 Qué es OpenTune

OpenTune es un cliente de **YouTube Music** para Android, Android TV, Wear OS
y escritorio. Su fuente principal es el catálogo de YouTube, resuelto con
motores propios (`InnerTubeX`, `NewPipeExtractor`). Eso explica la mayor parte
de su arquitectura: reproducción de streams que caducan, cambio de calidad en
caliente, caché por identificador de vídeo, descargas con WorkManager y un
servicio de reproducción muy grande que coordina todo.

### 1.2 Módulos reales

`settings.gradle.kts` incluye **[CÓDIGO]**:

| Módulo | Papel |
|---|---|
| `:app` | UI Compose del teléfono, widgets, servicios de primer plano, ajustes visuales. |
| `:core` | Todo lo compartido: reproducción, fuentes, biblioteca, historial, descargas, letras, Cast, Together, ajustes. **No contiene UI.** |
| `:tv` | UI para Android TV. |
| `:wear` | UI para Wear OS. |
| `:desktop` | Variante de escritorio. |

Además hay carpetas que **no son módulos Gradle** del proyecto Android:
`web/` (web app y extensión), `services/lossless-addon/`, `usage-api/`
(Cloudflare Worker), `ios/`, `site/`, `distribution/`, `scripts/`,
`third_party/`, `fastlane/` y `docs/` **[CÓDIGO]**.

### 1.3 Capas de `:core`

```
core/src/main/java/com/opentune/
├── playback/      ExoPlayer, MediaLibraryService, DSP, crossfade, caché,
│                  cola, radio, Cast, Bluetooth/USB, Android Auto
├── data/          Fuentes (innertube, spotify, subsonic, addons), modelos,
│                  biblioteca, historial, descargas, letras, ajustes, radio,
│                  podcasts, Together, reconocimiento, actualizaciones
├── cast/          Chromecast, DLNA y servidor HTTP local
├── i18n/          Traducciones
└── ui/            Piezas compartidas sin pantallas completas
```

### 1.4 Dependencias transversales

`core/build.gradle.kts` **[CÓDIGO]** declara, entre otras:

- **Media3** (`exoplayer`, `session`, `datasource`, `ui`), con `@UnstableApi`
  en casi todo el pipeline de audio.
- **Kotlinx Serialization** para persistencia JSON.
- **OkHttp** para HTTP, WebSocket de Together y descargas.
- **WorkManager** para descargas.
- **NewPipeExtractor** desde JitPack para resolver streams de YouTube.
- **Media3 Cast** y una implementación propia de DLNA/Chromecast.
- **Coil** para portadas.
- **DataStore/SharedPreferences** no: los ajustes se guardan como **un JSON en
  SharedPreferences** y el resto de datos como **archivos JSON** en `filesDir`.

### 1.5 Consecuencia para VibeMusic

La arquitectura de OpenTune está optimizada para un catálogo **remoto y
caducable**. VibeMusic usa **Audius** (URLs estables mientras la pista exista)
y reproducción local. Por eso:

- La resolución de streams de OpenTune **no se adapta**.
- La caché LRU de Media3 **sí** es adaptable.
- El DSP en flotante **sí** es adaptable y es la pieza de mayor valor.
- El crossfade de dos reproductores **es adaptable con reservas**, porque
  exige coordinar cola, sesión y reanudación.
- Las descargas con WorkManager **son adaptables** y encajan con la regla de
  VibeMusic de descargar solo fuentes autorizadas.

---

## 2. Reproducción, sesión y cola

### 2.1 Ruta real

- `core/src/main/java/com/opentune/playback/PlaybackService.kt` (~166 KB)
  **[CÓDIGO]**: clase `PlaybackService : MediaLibraryService()`.
- `core/src/main/java/com/opentune/playback/PlayerConnection.kt` (~35 KB)
  **[CÓDIGO]**: puente entre la UI y el servicio.
- `core/src/main/java/com/opentune/playback/QueueStore.kt` **[CÓDIGO]**:
  persistencia de la cola.
- `core/src/main/java/com/opentune/playback/QueueTimeline.kt` **[CÓDIGO]**:
  cálculo de posiciones y transiciones.
- `core/src/main/java/com/opentune/playback/CarLibrary.kt` **[CÓDIGO]**:
  `MediaLibrarySession` para Android Auto.
- `core/src/main/java/com/opentune/playback/SleepTimer.kt` **[CÓDIGO]**.

### 2.2 Flujo de datos

1. La UI llama a `PlayerConnection`, que envuelve un `MediaController`.
2. `PlaybackService` crea y posee el `ExoPlayer` principal y el
   `MediaLibrarySession`.
3. El servicio escucha eventos (`onMediaItemTransition`,
   `onIsPlayingChanged`, `onPlaybackStateChanged`, `onTracksChanged`,
   `onAudioSessionIdChanged`, `onPlayerError`) y actualiza:
   - cola persistida (`QueueStore`),
   - historial (`History`),
   - notificación y botones,
   - estadísticas de red,
   - ecualización y loudness,
   - precarga de la siguiente pista.
4. `PlayerConnection` expone `StateFlow` de canción, cola, índice, shuffle,
   repeat, `upNext`, etc.

### 2.3 Persistencia

- Cola en `QueueStore` **[CÓDIGO]**, guardada como JSON.
- La sesión se puede reanudar con `onPlaybackResumption` **[CÓDIGO]**.
- Posiciones de podcasts y reanudación de audiolibros en
  `data/library/ResumePoints.kt` (probado por `ResumePointsTest.kt`)
  **[CÓDIGO]**.

### 2.4 Errores y recuperación

`PlaybackService` contiene `onPlayerError`, `recover`, `fallbackUri`,
`watchStall`, `watchSegments`, `retryErredAddons` y `upgradeAgainSoon`
**[CÓDIGO]**. La estrategia es:

- reintentar con otra URL o motor,
- degradar calidad,
- conservar la posición,
- no perder la cola,
- informar al usuario solo cuando no hay recuperación.

### 2.5 Pruebas

- `playback/QueueTimelineTest.kt`
- `playback/StartupSelectionTest.kt`
- `playback/UpgradeHandoffTest.kt`
- `playback/CarLibraryTest.kt`
- `playback/StretchedTest.kt`
- `playback/ArtistCreditMediaItemTest.kt`

**[CÓDIGO]**

### 2.6 Valoración

**Pros:** servicio único y centralizado; recuperación muy trabajada; cola
persistente; integración real con Android Auto y MediaSession.

**Contras:** `PlaybackService` es un «god object» de 166 KB con docenas de
responsabilidades. Es difícil de testear y de razonar. Acopla fuentes,
crossfade, DSP, Cast, radio, descargas y estadísticas.

**Adaptación a VibeMusic:** mantener el servicio pequeño y mover lógica a
clases colaboradoras testeables (`QueueRepository`, `PlaybackRestorer`,
`LoudnessController`, `DspController`). VibeMusic ya tiene
`PlayerController` y `MusicPlaybackService`; el siguiente paso debe ser
**no engordar el servicio**.

**Servicios externos:** ninguno para la sesión; las fuentes se tratan en la
sección 3.

**Complejidad de adaptación:** media para la cola y la sesión; **alta** para
copiar el modelo de recuperación de streams, que no aplica a Audius.

---

## 3. Fuentes de audio y resolución de streams

### 3.1 Ruta real

- `core/src/main/java/com/opentune/data/innertube/StreamResolver.kt`
  **[CÓDIGO]**.
- `core/src/main/java/com/opentune/data/innertube/InnerTubeXResolver.kt`
  **[CÓDIGO]**.
- `core/src/main/java/com/opentune/data/innertube/Innertube.kt` y
  `InnertubeParser.kt` **[CÓDIGO]**.
- `core/src/main/java/com/opentune/data/lossless/ExternalStreams.kt`
  **[CÓDIGO]**.
- `core/src/main/java/com/opentune/data/addons/AddonResolver.kt`
  **[CÓDIGO]**.
- `core/src/main/java/com/opentune/data/subsonic/Subsonic.kt`
  **[CÓDIGO]**.
- `core/src/main/java/com/opentune/playback/SongSources.kt` y
  `SourcePrefetch.kt` **[CÓDIGO]**.

### 3.2 Cómo resuelve una canción

1. `StreamResolver.resolve(videoId)` pide una URL a los clientes de InnerTube
   y, si falla, a `NewPipeExtractor` **[CÓDIGO]**.
2. Coalesce peticiones simultáneas del mismo vídeo y guarda el resultado en
   `served`, `sourceEngines` y `upgradeInfo` **[CÓDIGO]**.
3. `ExternalStreams` añade renditions de addons de pérdida (lossless) con
   clave propia para no mezclar bytes de YouTube con bytes externos
   **[CÓDIGO]**.
4. `PlaybackService` elige la mejor rendition según bits, sample rate y
   disponibilidad, y puede **cambiar de stream sin cortar** mediante
   `switchStream`, `bridgedSwap` y `awaitUpgradeReady` **[CÓDIGO]**.
5. La URL se marca con un token de arranque para que el reproductor sepa qué
   selección usar (`selectedUri`, `startupToken`) **[CÓDIGO]**.

### 3.3 Persistencia

- `served` y `upgradeInfo` son **en memoria**; se pierden al cerrar
  **[CÓDIGO]**.
- La caché de audio se guarda aparte (sección 4).
- Los addons y sus credenciales se guardan en ajustes **[CÓDIGO]**.

### 3.4 Errores

- URLs caducadas: `fallbackUri`, reintento y nueva resolución.
- Motor lento: `SLOW_FETCH_MS = 2000`, ping y timeout de 5 s.
- Respuesta vacía de `next`: constante `EMPTY_NEXT_RESPONSE`.
- Addon que falla: `retryErredAddons` y degradación a la fuente principal.

### 3.5 Pruebas

- `data/innertube/LibraryPlaylistsParseTest.kt`
- `playback/MeasuredBitrateTest.kt`
- `playback/LosslessAudioPolicyTest.kt`
- `playback/LosslessMediaItemsTest.kt`
- `playback/SourcePrefetchTest.kt`
- `playback/RenewingDataSourceTest.kt`

**[CÓDIGO]**

### 3.6 Valoración

**Pros:** resolución robusta, cambio de calidad sin corte, soporte de addons
lossless y Subsonic.

**Contras:** depende de **extracción no oficial de YouTube** y de
NewPipeExtractor; eso choca con las reglas de VibeMusic. Es la parte más
frágil y la que más mantenimiento exige.

**Adaptación a VibeMusic:** **no adaptar la extracción**. Sí se puede adoptar
la idea de una **capa de proveedores** con `MusicProvider` (ya existe en
VibeMusic) y una **selección de calidad** explícita para Audius. No tiene
sentido implementar «cambio de stream sin corte» hasta que exista una fuente
con varias calidades estables.

**Servicios externos:** YouTube (no autorizado para extracción), addons
externos (no previstos), Subsonic (opcional, autenticación del usuario).

**Complejidad de adaptación:** **muy alta** y **no recomendada**.

---

## 4. Caché, descargas y almacenamiento

### 4.1 Caché de reproducción

`core/src/main/java/com/opentune/playback/AudioCache.kt` **[CÓDIGO]**:

- `SimpleCache` de Media3.
- Directorio `cacheDir/audio`.
- Evictor `LeastRecentlyUsedCacheEvictor` con límite de ajustes
  (`songCacheMb`).
- Clave por **videoId**, no por URL, porque las URLs cambian.
- `holds`, `remove`, `clear`, `usedBytes`.

**Pros:** reutiliza la infraestructura de Media3, permite seek sin red y
limita el espacio. **Contras:** una sola instancia por proceso; cambiar el
límite requiere reiniciar; la clave por vídeo no distingue calidad.

**Adaptación:** **alta prioridad y bajo riesgo**. VibeMusic puede usar
`SimpleCache` con clave `trackId` para Audius y pistas locales, y exponer
«tamaño de caché» y «borrar caché» en ajustes. Requiere añadir
`media3-datasource` y un `CacheDataSource.Factory` al `ExoPlayer`.

### 4.2 Descargas

`core/src/main/java/com/opentune/data/download/Downloads.kt` **[CÓDIGO]**:

- `object Downloads` con `StateFlow<Map<String, DownloadEntry>>`.
- Cada descarga es un `OneTimeWorkRequest` único (`download:<videoId>`), con
  `ExistingWorkPolicy.REPLACE`.
- Estados: `QUEUED`, `DOWNLOADING`, `DONE`, `FAILED`.
- Campos: progreso, ruta, portada, bytes, error, loudness, `workId`, fuente,
  bits, sample rate, URI de exportación, `preferLossless`, `smartDownload`.
- Índice persistido en `filesDir/downloads/index.json` mediante `SavedFile`
  (escritura diferida y atómica).
- `requeueWaiting`, `waitingForWifi`, `retry`, `cancelAll`, `removeAll`,
  `exportExisting`, `markBroken`.
- El worker (`DownloadWorker`) continúa tras cerrar la app.
- `DownloadExport` publica el archivo con `MediaStore`/SAF.

**Pros:** descargas fiables, reanudables y con progreso observable; separa
índice de archivos; soporta Wi-Fi only y exportación.

**Contras:** el índice JSON puede desincronizarse de WorkManager si el proceso
muere en un punto concreto; el código lo mitiga con `workId` y comparaciones
atómicas, pero es delicado.

**Pruebas:** `data/download/DownloadAudioTest.kt`,
`DownloadManagementTest.kt`, `LosslessDownloadsTest.kt`,
`RangedFetchTest.kt`, `SmartDownloadsTest.kt` **[CÓDIGO]**.

**Adaptación a VibeMusic:** **recomendada por fases**. VibeMusic ya tiene
`AudioDownloader`, `DownloadService`, `DownloadBus` y `SongDownloadResolver`.
Lo que falta es:

1. cola persistente con reintentos y Wi-Fi only,
2. índice atómico,
3. progreso observable,
4. cancelación real,
5. prueba de reanudación tras `force-stop`.

No hace falta WorkManager para el caso actual si el servicio ya funciona, pero
WorkManager es la opción correcta para descargas largas.

**Servicios externos:** los de la fuente autorizada (Audius o URL directa).

**Complejidad de adaptación:** **media**.

---

## 5. Crossfade, Automix y análisis musical

### 5.1 Ruta real

- `core/src/main/java/com/opentune/playback/Crossfade.kt` (~38 KB)
  **[CÓDIGO]**.
- `core/src/main/java/com/opentune/playback/mix/MixAnalyzer.kt` (~15 KB)
  **[CÓDIGO]**.
- `core/src/main/java/com/opentune/playback/mix/MixAnalysis.kt` (~38 KB)
  **[CÓDIGO]**.
- `core/src/main/java/com/opentune/playback/mix/BlendContinuity.kt`
  **[CÓDIGO]**.
- `core/src/main/java/com/opentune/playback/Autoplay.kt` **[CÓDIGO]**.

### 5.2 Modelo de dos reproductores

`Crossfade` recibe **[CÓDIGO]**:

- el `ExoPlayer` principal,
- una fábrica `newTail()` que crea un **segundo** `ExoPlayer` con los mismos
  efectos y el loudness de la canción entrante,
- `sameStream(item)` para que el segundo reproductor use **exactamente** el
  mismo stream,
- `analysisUri(item)` para analizar el audio,
- `MixAnalyzer`,
- un corte de graves (`mainLowCut`) para el «bass swap»,
- `busy()` para no pisar un cambio de calidad,
- `silentMs()` para detectar finales silenciosos,
- `levelled()` para saber si la normalización ya igualó los niveles,
- `durationOf()`.

Fases internas: `IDLE → LOADING → BLENDING → HANDOVER` **[CÓDIGO]**.

Flujo:

1. Detecta que la pista actual está cerca del punto de mezcla.
2. Crea el segundo reproductor y precarga la siguiente.
3. Analiza ambas pistas (o usa el análisis cacheado).
4. Mezcla con ganancias calculadas y, si procede, mueve el corte de graves.
5. Cuando el principal está listo, hace el **handover** al mismo stream y
   libera el segundo reproductor.

### 5.3 Análisis musical

`MixAnalysis.kt` calcula **[CÓDIGO]**:

- características por ventanas (energía, graves, medios),
- rejilla de beats y BPM,
- compás/downbeat,
- tonalidad,
- final de voces,
- «ending» (outro, nivel, waveform),
- funciones de mezcla (`crossfadePlan`, `automixPlan`, `blendGains`,
  `levelTrims`, `bassCuts`, `stepCorrection`).

No es un modelo de IA: es DSP clásico con autocorrelación y percentiles. Eso
lo hace **reproducible y testeable**, pero también costoso en CPU si se analiza
cada pista.

### 5.4 Persistencia

- El análisis se cachea en memoria y, según el código, se reutiliza por
  canción **[CÓDIGO]**; no se observó una base de datos de análisis en esta
  auditoría **[NO VERIFICADO]**.
- La cola y la posición se persisten aparte.

### 5.5 Errores

- Si la pista siguiente no carga, reintenta (`tries`, `triesFor`).
- Si hay seek o skip, cancela la mezcla.
- Si hay pérdida de foco o pausa, pausa ambos reproductores.
- Si el principal se queda en silencio, adelanta la mezcla (`urgent`).
- `withTimeoutOrNull` para no bloquear indefinidamente.

### 5.6 Pruebas

- `playback/mix/MixAnalysisTest.kt`
- `playback/mix/AutomixPlanPropertiesTest.kt`
- `playback/mix/BlendContinuityTest.kt`
- `playback/mix/KeyAndTempoTest.kt`
- `playback/AutoplayTest.kt`

**[CÓDIGO]**

### 5.7 Valoración

**Pros:** crossfade real, no un simple fade de volumen; respeta beats y graves;
sabe cuándo el silencio es real; no avanza el reloj durante buffering.

**Contras:** **dos reproductores** duplican memoria, decodificadores y
sesiones de audio; el análisis es caro; la coordinación con MediaSession,
notificación, Cast y descargas es compleja; los tests son de propiedades, no
de audio real en dispositivo **[NO VERIFICADO]**.

**Adaptación a VibeMusic:** **no empezar por aquí**. Un crossfade de dos
reproductores exige:

1. un segundo `ExoPlayer` con el mismo `AudioSink`/DSP,
2. una cola que sepa qué pista suena «de verdad»,
3. handover sin que MediaSession pierda el control,
4. reanudación correcta tras `force-stop`,
5. pruebas en emulador y dispositivo.

Para VibeMusic, la primera versión razonable sería un **crossfade de un solo
reproductor** (fade-out al final y fade-in al empezar la siguiente) o un
**crossfade de volumen entre pistas consecutivas** sin análisis. El Automix
completo queda para una fase posterior y solo si hay tiempo de probarlo.

**Servicios externos:** ninguno.

**Complejidad de adaptación:** **muy alta** para el modelo de dos
reproductores; **media** para un fade simple.

---

## 6. DSP, ecualización, normalización y protección

### 6.1 Ruta real

- `core/src/main/java/com/opentune/playback/dsp/AudioDsp.kt` **[CÓDIGO]**.
- `core/src/main/java/com/opentune/data/settings/AppSettings.kt`
  (`EQ_BANDS_HZ`, `EqualizerSettings`, `FilterType`) **[CÓDIGO]**.
- `core/src/main/java/com/opentune/playback/PhoneEqualizer.kt`
  **[CÓDIGO]**.
- `core/src/main/java/com/opentune/data/LoudnessStore.kt` **[CÓDIGO]**.
- `core/src/main/java/com/opentune/playback/BitPerfectUsb.kt` y
  `ExclusiveUsbOutput.kt` **[CÓDIGO]**.
- `core/src/main/java/com/opentune/playback/PipelineTelemetry.kt`
  **[CÓDIGO]**.

### 6.2 Cadena DSP

`DspAudioProcessor : BaseAudioProcessor()` **[CÓDIGO]**:

- Acepta PCM 16-bit y float; rechaza otros formatos.
- `DspParams` es un **snapshot inmutable** que se cambia desde el hilo
  principal y se aplica en el hilo de audio.
- Filtros `Biquad` de segundo orden en doble precisión, con coeficientes del
  **Audio EQ Cookbook** de Robert Bristow-Johnson:
  - `peaking`,
  - `lowShelf`,
  - `highShelf`,
  - `highPass`.
- 15 bandas: `25, 40, 63, 100, 160, 250, 400, 630, 1k, 1.6k, 2.5k, 4k, 6.3k,
  10k, 16k` Hz **[CÓDIGO]**.
- `BAND_Q = 1.4142` (solapamiento de 2/3 de octava a −3 dB).
- Bass boost: low shelf a 100 Hz, hasta +12 dB.
- «Clarity»: high-pass 24 Hz, +2.4 dB a 72 Hz, −1.8 dB a 280 Hz, +2.6 dB a
  3.4 kHz, +3.2 dB a 10.5 kHz.
- Espacial: 8D y 3D (`Space3D`).
- Balance izquierda/derecha.
- Preamp del usuario.
- **Headroom automático**: la ganancia de entrada baja tanto como la mayor
  subida de la cadena, para que un boost no empuje los picos al limitador.
- **Limitador suave** (`softLimit`): rodilla y techo con `tanh`, solo cuando
  la cadena puede superar el fondo de escala (`canBoost`). Si no, los picos
  quedan intactos.
- **Dither triangular** y **noise shaping** al reducir float a PCM 16-bit.
- `meter` mide silencio real para el crossfade.
- `AudioLevels` mide niveles para la UI.

### 6.3 Normalización de volumen

`LoudnessStore.kt` **[CÓDIGO]**:

- Guarda el valor de loudness de YouTube por `videoId` en
  `filesDir/loudness.json`.
- `ConcurrentHashMap` en memoria, escritura diferida 3 s, máximo 20 000
  entradas, escritura atómica con `.tmp` + `renameTo`.
- Sin este archivo, una pista cacheada sonaría más fuerte que una recién
  resuelta.

`PlaybackService` aplica `loudnessGainDb(loudnessDb, level, speakerHold)` y
abre una sesión de efectos (`openEffectSession`, `applyLoudness`)
**[CÓDIGO]**. También usa `LoudnessEnhancer` cuando corresponde.

Niveles: `VolumeLevel` (`LOUD`, etc.) y `speakerHold` para altavoz
**[CÓDIGO]**.

### 6.4 Protección contra clipping

Dos capas:

1. **Headroom** calculado a partir de la mayor subida.
2. **Limitador suave** solo si `canBoost` es verdadero.

Eso evita el error típico de un EQ que sube 12 dB y satura la salida.

### 6.5 Pruebas

- `playback/dsp/AudioDspTest.kt`
- `playback/dsp/DspPipelineTest.kt`
- `playback/dsp/PrecisionAudioSinkTest.kt`
- `playback/LoudnessGainTest.kt`
- `playback/ChannelMaskTest.kt`
- `playback/PcmWordsTest.kt`
- `playback/nativeout/UsbAudioDescriptorsTest.kt`

**[CÓDIGO]**

### 6.6 Valoración

**Pros:** DSP completo, en flotante, con headroom y limitador; testeable sin
dispositivo; cubre EQ, bass boost, claridad, espacial, balance y dither.

**Contras:** es la pieza más acoplada al pipeline de Media3
(`DefaultAudioSink`, renderers personalizados, `@UnstableApi`); el análisis de
loudness depende de un dato que YouTube da y Audius **no**. El código de
`AudioDsp.kt` es largo y delicado; un error produce silencios, distorsión o
consumo de CPU.

**Adaptación a VibeMusic:** **es la primera pieza de Fase 3 que conviene
implementar**, pero **sin copiar**:

1. Añadir `media3-datasource`/renderers personalizados y un
   `BaseAudioProcessor` propio.
2. Implementar biquads originales (se puede partir de la teoría del Audio EQ
   Cookbook, que es pública) y una clase `DspParams` inmutable.
3. Empezar con **10 bandas** o las 5 actuales mapeadas a biquads, no con 15.
4. Añadir **headroom** y **limitador suave** desde el primer día.
5. Medir CPU y latencia en emulador; documentar que no se probó en hardware
   real.
6. Mantener el ecualizador del sistema como fallback si el DSP no se puede
   insertar.

**Normalización:** Audius no entrega loudness. Opciones honestas:

- calcular un **gain por pista** con un análisis local (RMS/peak) y cachearlo;
- usar `LoudnessEnhancer` por sesión como aproximación;
- no prometer normalización «tipo YouTube» si no hay dato.

La opción 1 es la única que da resultados reproducibles, pero exige descargar
o decodificar audio. Para Fase 3, lo razonable es **headroom + limitador +
un objetivo de ganancia opcional**, y dejar la normalización por pista para
una fase posterior con análisis cacheado.

**Servicios externos:** ninguno.

**Complejidad de adaptación:** **alta** para el DSP; **muy alta** para
normalización real sin metadatos.

---

## 7. Letras

### 7.1 Ruta real

- `core/src/main/java/com/opentune/data/lyrics/LyricsRepository.kt`
  **[CÓDIGO]**.
- `Lyrics.kt`, `LyricsQuality.kt`, `SongParts.kt` **[CÓDIGO]**.
- Proveedores: `KuGou.kt`, `NetEase.kt`, `LyricsPlus.kt`, `SimpMusic.kt`,
  `Paxsenix.kt`, `BetterLyrics.kt`, `YouTubeCaptions.kt`,
  `LrcRed.kt` **[CÓDIGO]**.
- `JapaneseReadings.kt`, `Romanizer.kt` **[CÓDIGO]**.

### 7.2 Flujo

1. `LyricsRepository.lyricsFor(videoId, title, artist, durationMs)` busca en
   LRCLIB (`https://lrclib.net/api`) con `User-Agent` propio
   **[CÓDIGO]**.
2. Si no hay, prueba proveedores adicionales.
3. Tolera diferencias de duración: `DURATION_TOLERANCE_S = 8.0`,
   `CLOSE_S = 2.0` **[CÓDIGO]**.
4. Cachea en `ConcurrentHashMap` y, si la pista está descargada, guarda un
   archivo de letras junto al audio (`Downloads.lyricsFileFor`) **[CÓDIGO]**.
5. `lyricsUpdates` emite primero lo que haya y luego reintenta
   (`RETRY_WAITS_MS = [15 s, 45 s]`) **[CÓDIGO]**.
6. `LyricsQuality` puntúa y elige la mejor versión; `SongParts` separa
   intro/verso/estribillo; `JapaneseReadings` y `Romanizer` añaden lecturas.

### 7.3 Persistencia

- Caché en memoria.
- Archivo JSON junto a la descarga si existe.
- Ajustes de letras en `AppSettings`.

### 7.4 Errores

- Sin conexión: usa caché o archivo offline.
- Sin resultados: devuelve `null` sin romper la reproducción.
- Duración muy distinta: baja a letra plana.
- Proveedor caído: sigue con el siguiente.

### 7.5 Pruebas

- `data/lyrics/LyricsTest.kt`
- `LyricsPickTest.kt`
- `LyricsQualityTest.kt`
- `BetterLyricsTest.kt`
- `BetterLyricsSourcesTest.kt`
- `KuGouTest.kt`, `NetEaseTest.kt`, `LyricsPlusTest.kt`, `SimpMusicTest.kt`,
  `PaxsenixTest.kt`, `JapaneseReadingsTest.kt`, `RomanizerTest.kt`,
  `SongPartsTest.kt`, `LyricsSettingsTest.kt`

**[CÓDIGO]**

### 7.6 Valoración

**Pros:** muchas fuentes, caché, offline, calidad y partes de canción.

**Contras:** varias fuentes no oficiales; más superficie de fallo y de
mantenimiento; los tests usan respuestas simuladas, no red real
**[NO VERIFICADO]**.

**Adaptación a VibeMusic:** VibeMusic **ya tiene** LRCLIB, LRC sincronizado,
texto plano y caché (3.2.0). No hace falta copiar nada. Lo único que merece la
pena más adelante es:

- puntuación de calidad si se añaden fuentes,
- letras offline junto a descargas,
- partes de canción.

**Servicios externos:** LRCLIB (público, sin clave). Otros proveedores no se
recomiendan sin revisar sus condiciones.

**Complejidad de adaptación:** **baja** (mejoras incrementales).

---

## 8. Biblioteca, historial, listas inteligentes y recomendaciones

### 8.1 Ruta real

- `core/src/main/java/com/opentune/data/library/LibraryStore.kt`
  **[CÓDIGO]**.
- `LibraryStore` define `SongRef`, `LocalPlaylist`, `SavedList` y un
  `LibraryDocument` serializable **[CÓDIGO]**.
- `core/src/main/java/com/opentune/data/library/SmartPlaylists.kt`
  **[CÓDIGO]**.
- `core/src/main/java/com/opentune/data/history/History.kt` **[CÓDIGO]**.
- `DailyMixes.kt`, `Daylist.kt`, `GenreMixes.kt`, `MixSnapshots.kt`,
  `SpeedDial.kt`, `Streaks.kt`, `Wrapped.kt` **[CÓDIGO]**.
- `core/src/main/java/com/opentune/data/reco/` (recomendaciones)
  **[CÓDIGO]**.
- `core/src/main/java/com/opentune/playback/Autoplay.kt` **[CÓDIGO]**.

### 8.2 Persistencia

- Biblioteca: `filesDir/library.json`, un único documento JSON con
  `SavedFile` (escritura diferida y atómica) **[CÓDIGO]**.
- Historial: archivo JSON propio, con `PlayRecord` y resumen
  `ReplaySummary` **[CÓDIGO]**.
- Listas inteligentes: se **calculan** al mostrarlas a partir de historial,
  favoritos y descargas; no se guardan como listas fijas **[CÓDIGO]**.
- Mezclas diarias: se generan con semilla por día y zona horaria
  (`today = year * 1000 + dayOfYear`) **[CÓDIGO]**.

### 8.3 Modelo de datos

`LocalPlaylist` incluye **[CÓDIGO]**:

- `id`, `name`, `songs`, `createdAt`,
- `remoteId`, `privacy`, `account` (sincronización con YouTube),
- `spotifyId`, `spotifyRevision`, `coverUrl`,
- `synced` derivado.

Eso mezcla listas locales, de YouTube y de Spotify en una sola entidad. Es
potente, pero acopla la biblioteca a dos servicios.

`SmartRules` incluye **[CÓDIGO]**:

- origen (`EVERYTHING`, `HISTORY`, `LIKED`, `DOWNLOADS`),
- mínimo de reproducciones y ventana temporal,
- «no reproducido desde hace N días»,
- «nuevo en N días»,
- solo favoritos / descargados / lossless,
- filtro por artista,
- orden (`MOST_PLAYED`, `RECENTLY_PLAYED`, `LONGEST_UNPLAYED`, `NEWEST`,
  `TITLE`, `ARTIST`, `SHUFFLE`),
- límite.

### 8.4 Historial y Replay

`PlayRecord` guarda `videoId`, título, artista, portada, duración, álbum,
`playedAt`, `listenedMs`, `explicit`, `artistId`, `fromAccount`
**[CÓDIGO]**. `ReplaySummary` calcula totales, top canciones/artistas/álbumes,
horas del día, días de la semana, días activos y mejor día **[CÓDIGO]**.

### 8.5 Recomendaciones y autoplay

`Autoplay.kt` extiende la cola cuando se acerca el final, con candidatos que
no estén ya en la cola (`usable`, `queuedAtStart`) y un `seedItem`
**[CÓDIGO]**. `reco/` contiene el modelo de gusto y fuentes
**[CÓDIGO]**.

### 8.6 Pruebas

- `data/library/SmartPlaylistsTest.kt`
- `LibrarySnapshotTest.kt`
- `LikedMergeTest.kt`
- `PlaylistSyncTest.kt`
- `ResumePointsTest.kt`
- `HiddenListTest.kt`
- `UndoRemoveTest.kt`
- `data/history/DailyMixesTest.kt`
- `DaylistTest.kt`, `GenreMixesTest.kt`, `MixSnapshotsTest.kt`,
  `SpeedDialTest.kt`, `StreaksTest.kt`, `WrappedTest.kt`,
  `HistoryPrivacyTest.kt`, `AccountHistoryMergeTest.kt`
- `data/reco/TasteModelTest.kt`, `RecommendationsTest.kt`,
  `RecommendationSourceTest.kt`, `HomeLayoutTest.kt`,
  `GenreDiscoverTest.kt`, `SongIdentityTest.kt`
- `playback/AutoplayTest.kt`

**[CÓDIGO]**

### 8.7 Valoración

**Pros:** biblioteca local rica, listas inteligentes potentes, historial con
estadísticas reales, mezclas diarias deterministas, autoplay.

**Contras:** un JSON monolítico crece con la biblioteca y se reescribe entero;
la sincronización con YouTube/Spotify mezcla responsabilidades; las
recomendaciones dependen de datos de YouTube.

**Adaptación a VibeMusic:** **muy recomendable**, sobre todo:

1. **Listas inteligentes locales** con reglas como las de `SmartRules`, pero
   sobre el historial y las descargas de VibeMusic.
2. **Mezclas diarias** con semilla por día (fácil de testear).
3. **Replay** con top y estadísticas (VibeMusic ya tiene historial).
4. **Autoplay** desde Audius con exclusión de la cola actual.

VibeMusic ya usa Room v4. No conviene pasar a JSON monolítico: las reglas y
las mezclas se pueden calcular en consultas Room o en un repositorio con
`Flow`.

**Servicios externos:** Audius para candidatos; YouTube/Spotify solo si se
usan sus APIs oficiales.

**Complejidad de adaptación:** **media**.

---

## 9. Radio, podcasts y audiolibros

### 9.1 Radio por Internet

`core/src/main/java/com/opentune/data/radio/Radio.kt` **[CÓDIGO]**:

- **Radio Browser** público, sin clave.
- Servidores: `de1.api.radio-browser.info`, `de2...`, `fi1...`, `nl1...`
  **[CÓDIGO]**.
- `Station` con uuid, nombre, URL, favicon, país, etiquetas, etc.
- `search`, `byTag`, `popular`, `inCountry`, `nearby`, `addCustom`,
  `setFavourite`, `played`.
- `ApproxLocation.kt` usa `LocationManager` con proveedor de red/GPS y
  consentimiento; ubicación aproximada para «cerca de mí» **[CÓDIGO]**.
- Persistencia de favoritas y recientes en JSON **[CÓDIGO]**.

**Pruebas:** `data/radio/RadioTest.kt` **[CÓDIGO]**.

**Pros:** API pública, sin credenciales, catálogo enorme. **Contras:** calidad
variable, URLs que mueren, geolocalización sensible.

**Adaptación:** **recomendada para Fase 4**. Es autocontenida y verificable sin
claves. Hay que pedir permiso de ubicación solo si el usuario pulsa «cerca de
mí», y explicar que la consulta sale a Radio Browser.

### 9.2 Podcasts y audiolibros

`core/src/main/java/com/opentune/data/podcasts/` **[CÓDIGO]**:

- `PodcastModels.kt`: `PodcastShow`, `PodcastEpisode`, `PodcastShowPage`.
- `PodcastParser.kt`: parsea páginas de YouTube Music con prefijo `MPSP`
  **[CÓDIGO]**.
- Los episodios se reproducen como cualquier canción (`toSong()`), con
  `playedPercent` para reanudar **[CÓDIGO]**.

**No es un lector de RSS**: depende del catálogo de YouTube Music
**[CÓDIGO]**. Por tanto **no se adapta** tal cual. Para VibeMusic, la vía
legítima es **RSS público** de podcasts, con `Media3` y descarga autorizada.

**Pruebas:** `data/podcasts/PodcastParserTest.kt` **[CÓDIGO]**.

**Complejidad de adaptación:** **media** si se hace con RSS; **no aplica** la
vía de YouTube.

---

## 10. Cast, DLNA y Listen Together

### 10.1 Cast y DLNA

`core/src/main/java/com/opentune/cast/` **[CÓDIGO]**:

- `Cast.kt`: `CastTarget`, `Session`, escaneo, conexión, mensajes.
- `Chromecast.kt`: protocolo Cast.
- `Dlna.kt`: SSDP/AVTransport/RenderingControl.
- `CastServer.kt`: servidor HTTP local para servir el audio al receptor.
- `Receiver.kt`: abstracción común.
- `CastMirror.kt` en `playback/` **[CÓDIGO]**.

Flujo **[CÓDIGO]**:

1. `Cast.scan(context)` lanza en paralelo el descubrimiento de Chromecast y
   DLNA, espera `SCAN_MS` y actualiza `devices`.
2. `connect` arranca `CastServer` y crea el receptor.
3. El servidor local sirve el stream con soporte de **Range** para que el
   receptor pueda buscar.
4. La reproducción local se silencia (`DspAudioProcessor.silenced`) mientras
   el dispositivo remoto suena; el teléfono sigue llevando el tiempo de la
   cola.

**Pruebas:** `cast/CastTest.kt` **[CÓDIGO]**.

**Pros:** Chromecast y DLNA sin SDK propietario; servidor local con Range.
**Contras:** mucha superficie de red, permisos, compatibilidad irregular;
difícil de probar sin hardware.

**Adaptación:** **Fase 5**, solo si hay dispositivos reales para probar.
Media3 Cast es la opción mantenida para Chromecast; DLNA exige una librería
externa o implementación propia y no debería prometerse sin pruebas.

### 10.2 Listen Together

`core/src/main/java/com/opentune/data/together/` **[CÓDIGO]**:

- `Nostr.kt`: eventos NIP-01, `RelayPool` WebSocket, reconexión.
- `Schnorr.kt`: firmas.
- `RoomCode.kt`: código de sala, clave AES-GCM, enlace
  `https://justshivv.github.io/Opentune/together/#code=...`.
- `RoomSession.kt` (~38 KB): lobby, admisión, estado, sincronización.
- `Messages.kt`, `Voice.kt`.

Flujo **[CÓDIGO]**: la sala se identifica por un tag derivado de un hash; los
mensajes van cifrados con AES-GCM; los relays públicos solo ven el tag y el
contenido cifrado; la sincronización usa offset de reloj
(`clockOffset`, `targetPosition`).

**Pruebas:** `RoomTest.kt`, `RoomSessionTest.kt`, `RoomKeyTest.kt`,
`RoomInviteTest.kt`, `TransportTest.kt` **[CÓDIGO]**.

**Pros:** sin backend propio, cifrado extremo a extremo, multi-relay.
**Contras:** depende de relays públicos, NAT, relojes y WebSockets; la voz
añade aún más complejidad; muy difícil de verificar sin dos dispositivos.

**Adaptación:** **Fase 5 o nunca**. Sin backend propio y sin dos dispositivos
reales no se puede considerar terminado.

---

## 11. Integraciones, actualizaciones y otros

### 11.1 Spotify y YouTube

- `data/spotify/PlaylistImport.kt`: importación con progreso, paralelismo 4,
  `matched`, `missed`, `playlistId`, `finished`, `error` **[CÓDIGO]**.
- `PlaylistCsv.kt`, `ExportedPlaylists.kt`: CSV y exportaciones
  **[CÓDIGO]**.
- `Spotify.kt` (cliente), `SpotifyLibrary`, `SpotifyPlaylistWrite`,
  `SpotifyRateLimit`, `SpotifyWebPlayer` **[CÓDIGO]**.
- `YouTubePlaylist*` **[CÓDIGO]**.

**Credenciales:** Spotify exige OAuth y credenciales de aplicación; YouTube
Data API exige clave. Sin ellas, la importación oficial no se puede probar de
extremo a extremo **[NO VERIFICADO]**.

**Pruebas:** `SpotifyTest.kt`, `SpotifyLibraryTest.kt`,
`SpotifyPlaylistWriteTest.kt`, `SpotifyRateLimitTest.kt`,
`SpotifySyncRecoveryTest.kt`, `SpotifyWebPlayerTest.kt`,
`ExportedPlaylistsTest.kt`, `ImportSourcesTest.kt` **[CÓDIGO]**.

**Adaptación a VibeMusic:** VibeMusic ya tiene importadores oficiales,
`SpotifyCredentialStore` cifrado, CSV y texto pegado. Lo que falta es la vía
**sin claves** (exportaciones, CSV, texto) y una interfaz que explique qué
necesita cada método. **No** se debe implementar scraping ni extracción.

### 11.2 Actualizaciones

- `data/UpdateCheck.kt`, `data/Updater.kt`, `UpdateLock.kt`
  **[CÓDIGO]**.
- Comprueba GitHub Releases, descarga el APK y lo instala con un
  `FileProvider` **[CÓDIGO]**.
- Pruebas: `UpdateCheckTest.kt`, `UpdateLockTest.kt` **[CÓDIGO]**.

VibeMusic ya tiene actualizador propio desde GitHub Releases; no hace falta
cambiar nada.

### 11.3 Otras integraciones

| Función | Ruta | Estado |
|---|---|---|
| Android Auto | `playback/CarLibrary.kt` | **[CÓDIGO]**, probado con `CarLibraryTest.kt`. |
| Widget | `app/src/main/java/com/opentune/widget/` | **[CÓDIGO]**; usa Glance/RemoteViews. |
| USB bit-perfect | `playback/BitPerfectUsb.kt`, `ExclusiveUsbOutput.kt` | **[CÓDIGO]**, Android 14+. |
| Last.fm / ListenBrainz | `data/lastfm/`, `data/listenbrainz/` | **[CÓDIGO]**; requieren credenciales/token. |
| Subsonic | `data/subsonic/Subsonic.kt` | **[CÓDIGO]**; requiere servidor del usuario. |
| Reconocimiento de canción | `data/recognize/` (Shazam/Signature) | **[CÓDIGO]**; requiere micrófono y servicio. |
| SponsorBlock | `data/sponsorblock/SponsorBlock.kt` | **[CÓDIGO]**; API pública. |
| Addons lossless | `data/addons/`, `services/lossless-addon/` | **[CÓDIGO]**; requieren servidores. |
| Usage API | `usage-api/` (Cloudflare Worker) | **[CÓDIGO]**; backend propio. |
| TV / Wear / escritorio / web | `tv/`, `wear/`, `desktop/`, `web/` | **[CÓDIGO]**; fuera del alcance de VibeMusic. |
| Ringtones | `data/Ringtones.kt` | **[CÓDIGO]**. |
| Filtro de contenido | `data/ContentFilter.kt` | **[CÓDIGO]**. |
| Logs y diagnóstico | `data/AppLog.kt`, `CrashLog.kt`, `NerdStats.kt` | **[CÓDIGO]**. |

---

## 12. Persistencia, errores y pruebas: visión transversal

### 12.1 Persistencia real

| Dato | Mecanismo | Ruta |
|---|---|---|
| Ajustes | JSON en `SharedPreferences("settings")` | `AppSettings.kt` |
| Biblioteca | JSON en `filesDir/library.json` | `LibraryStore.kt` |
| Historial | JSON en `filesDir` | `History.kt` |
| Descargas | JSON en `filesDir/downloads/index.json` + archivos | `Downloads.kt` |
| Loudness | JSON en `filesDir/loudness.json` | `LoudnessStore.kt` |
| Cola | JSON | `QueueStore.kt` |
| Radio | JSON | `Radio.kt` |
| Caché de audio | `SimpleCache` en `cacheDir/audio` | `AudioCache.kt` |
| Letras offline | JSON junto al audio descargado | `LyricsRepository.kt` |

**[CÓDIGO]**

OpenTune **no usa Room** para la biblioteca: usa documentos JSON con
`SavedFile` (escritura diferida, temporal y rename). Eso es simple y rápido
para pocos datos, pero no escala a consultas complejas ni a migraciones
estructuradas.

**VibeMusic ya usa Room v4 con migraciones aditivas**, que es la decisión
correcta para su modelo. No conviene cambiar a JSON monolítico.

### 12.2 Errores

Patrones confirmados **[CÓDIGO]**:

- `runCatching` alrededor de IO y red.
- Reintentos con espera y límite.
- Degradación de calidad.
- `SavedFile` con escritura atómica.
- `workId` para rechazar callbacks obsoletos.
- `@Volatile` y snapshots inmutables en el hilo de audio.
- `withTimeoutOrNull` para no colgar corrutinas.

Riesgos:

- El servicio gigante concentra demasiados `try/catch`.
- Los JSON monolíticos pueden corromperse si el proceso muere a mitad; el
  rename mitiga, pero no elimina.
- Los proveedores externos pueden cambiar sin aviso.

### 12.3 Pruebas

OpenTune tiene una batería amplia de **tests JVM** (cientos de archivos en
`core/src/test`). Los más relevantes para VibeMusic:

- DSP: `AudioDspTest`, `DspPipelineTest`, `PrecisionAudioSinkTest`.
- Crossfade/mix: `MixAnalysisTest`, `AutomixPlanPropertiesTest`,
  `BlendContinuityTest`, `KeyAndTempoTest`.
- Loudness: `LoudnessGainTest`.
- Descargas: `DownloadAudioTest`, `DownloadManagementTest`,
  `LosslessDownloadsTest`, `RangedFetchTest`, `SmartDownloadsTest`.
- Letras: `LyricsTest`, `LyricsQualityTest`, `LyricsPickTest`.
- Biblioteca: `SmartPlaylistsTest`, `LibrarySnapshotTest`, `PlaylistSyncTest`.
- Historial: `DailyMixesTest`, `WrappedTest`, `StreaksTest`.
- Radio: `RadioTest`.
- Cast: `CastTest`.
- Together: `RoomTest`, `RoomSessionTest`, `RoomKeyTest`.

**[CÓDIGO]**

**Limitación:** son pruebas JVM con datos sintéticos; no se ejecutó la app en
un dispositivo durante esta auditoría **[NO VERIFICADO]**. Que un test pase no
demuestra que el audio suene bien en un teléfono real.

### 12.4 Comparación con VibeMusic

| Aspecto | OpenTune | VibeMusic 3.2.0 |
|---|---|---|
| Fuente de audio | YouTube por extracción + addons | Audius + local + previews Deezer |
| Reproducción | Media3 + servicio gigante + segundo reproductor | Media3 + servicio pequeño |
| DSP | Float, 15 bandas, limiter, headroom | EQ del sistema, 5 anclas |
| Normalización | Loudness de YouTube + `LoudnessEnhancer` | No |
| Crossfade | Dos reproductores + análisis | No |
| Caché | `SimpleCache` LRU | No |
| Descargas | WorkManager + índice JSON | Servicio propio + descarga directa |
| Letras | Múltiples fuentes + offline | LRCLIB + LRC + caché |
| Biblioteca | JSON + listas inteligentes | Room v4 + historial |
| Radio | Radio Browser | No |
| Podcasts | Catálogo de YouTube Music | No |
| Cast/DLNA | Propio | No |
| Together | Nostr cifrado | No |
| Plataformas | Android, TV, Wear, escritorio, web | Android móvil/tablet |

---

## 13. Valoración global, adaptación y complejidad

### 13.1 Qué merece la pena adaptar

| Pieza | Valor | Riesgo | Fase sugerida |
|---|---|---|---|
| DSP en flotante con EQ, bass boost, headroom y limitador | Alto | Alto | **3A** |
| Caché LRU de Media3 | Alto | Bajo | **3B** |
| Cola de descargas con reintentos y Wi-Fi only | Alto | Medio | **3C** |
| Listas inteligentes y mezclas diarias | Alto | Medio | **4A** |
| Radio Browser | Medio | Bajo | **4B** |
| Podcasts por RSS | Medio | Medio | **4C** |
| Importación sin claves (CSV/texto/exportaciones) | Alto | Bajo | **4D** |
| Crossfade de un reproductor | Medio | Medio | **5A** |
| Crossfade de dos reproductores / Automix | Bajo para el coste | Muy alto | **5B, solo con dispositivo** |
| Normalización por pista | Medio | Alto | **5C** |
| Cast/DLNA | Bajo sin hardware | Alto | **6** |
| Together | Bajo | Muy alto | **No previsto** |
| TV/Wear/escritorio/web | Fuera de alcance | — | **No** |
| Extracción de YouTube | **No permitido** | — | **No** |

### 13.2 Qué no adaptar

- **Resolución de streams de YouTube** (`StreamResolver`,
  `NewPipeExtractor`, `InnerTubeX`): extracción no autorizada.
- **Descarga de audio de YouTube/Spotify**: no permitida.
- **Addons lossless de terceros**: sin revisar licencias y condiciones.
- **Together con relays públicos**: sin backend propio y sin dos dispositivos
  no se puede verificar.
- **Servicio de 166 KB**: no copiar el diseño; dividir responsabilidades.

### 13.3 Primer incremento recomendado para Fase 3

**DSP propio, mínimo y verificable**:

1. Insertar un `AudioProcessor` original en el pipeline de Media3.
2. Implementar biquads (peaking, low shelf, high shelf, high pass) con
   coeficientes calculados en código propio.
3. Exponer **10 bandas** (o las 5 actuales convertidas a biquads) y un
   **Bass Boost** con ganancia máxima limitada.
4. Añadir **headroom automático** y **limitador suave**.
5. Mantener el EQ del sistema como fallback y mostrar qué motor está activo.
6. Tests JVM con buffers sintéticos:
   - respuesta en frecuencia plana con ganancias 0,
   - +6 dB en una banda sube esa banda y no satura,
   - el limitador no supera el techo,
   - el headroom compensa el boost,
   - el procesador acepta PCM 16-bit y float y rechaza otros.
7. Medir CPU y latencia en emulador; documentar que no se probó en hardware.

**Por qué este y no crossfade:** el DSP es autocontenido, no toca la cola ni
la sesión, se puede probar sin segundo reproductor y desbloquea el resto de la
Fase 3 (presets, bass boost, protección). El crossfade de dos reproductores
exige cambios profundos en la cola y la sesión, y sin dispositivo real no se
puede afirmar que funciona.

### 13.4 Criterios de aceptación de una fase

Una fase solo se considera terminada cuando:

- compila en **Debug** y **Release**,
- pasan los tests unitarios nuevos y los existentes,
- hay pruebas de integración cuando el cambio toca persistencia o audio,
- se verificó en emulador (y en dispositivo si hay hardware),
- se comprobó que los datos del usuario sobreviven,
- no hay regresiones en reproducción, cola, descargas ni letras,
- la documentación dice con claridad qué está implementado, compilado,
  probado y verificado.

### 13.5 Servicios externos necesarios

| Función | Servicio | Credencial |
|---|---|---|
| Audio completo | Audius | No |
| Previews | Deezer | No |
| Letras | LRCLIB | No |
| Radio | Radio Browser | No |
| Importación Spotify | Spotify Web API | **Sí** (OAuth + app) |
| Importación YouTube | YouTube Data API v3 | **Sí** (clave) |
| Last.fm | Last.fm API | **Sí** (token) |
| ListenBrainz | ListenBrainz API | **Sí** (token) |
| Subsonic | Servidor del usuario | **Sí** |
| Together | Relays Nostr públicos | No (pero no verificable sin backend) |
| Cast/DLNA | Red local | No |
| Reconocimiento | Servicio de huellas | **Sí** |

### 13.6 Complejidad resumida

| Área | Complejidad | Motivo |
|---|---|---|
| DSP | Alta | Hilo de audio, formatos, latencia, clipping |
| Normalización | Muy alta | Falta el dato de loudness en Audius |
| Crossfade simple | Media | Fade de volumen y coordinación de cola |
| Crossfade de dos reproductores | Muy alta | Dos sesiones, handover, buffering |
| Caché LRU | Baja | Media3 ya lo ofrece |
| Descargas | Media | Persistencia, reintentos, WorkManager |
| Listas inteligentes | Media | Reglas y consultas |
| Radio | Baja | API pública |
| Podcasts RSS | Media | Parseo, reanudación, descargas |
| Cast/DLNA | Alta | Red, permisos, hardware |
| Together | Muy alta | WebSockets, cifrado, relojes, dos dispositivos |

---

## Anexo: archivos citados

### Reproducción y audio

```
core/src/main/java/com/opentune/playback/PlaybackService.kt
core/src/main/java/com/opentune/playback/PlayerConnection.kt
core/src/main/java/com/opentune/playback/QueueStore.kt
core/src/main/java/com/opentune/playback/QueueTimeline.kt
core/src/main/java/com/opentune/playback/Crossfade.kt
core/src/main/java/com/opentune/playback/AudioCache.kt
core/src/main/java/com/opentune/playback/AudioLevels.kt
core/src/main/java/com/opentune/playback/Autoplay.kt
core/src/main/java/com/opentune/playback/BitPerfectUsb.kt
core/src/main/java/com/opentune/playback/CarLibrary.kt
core/src/main/java/com/opentune/playback/ExclusiveUsbOutput.kt
core/src/main/java/com/opentune/playback/PhoneEqualizer.kt
core/src/main/java/com/opentune/playback/SleepTimer.kt
core/src/main/java/com/opentune/playback/SongSources.kt
core/src/main/java/com/opentune/playback/SourcePrefetch.kt
core/src/main/java/com/opentune/playback/dsp/AudioDsp.kt
core/src/main/java/com/opentune/playback/mix/MixAnalysis.kt
core/src/main/java/com/opentune/playback/mix/MixAnalyzer.kt
core/src/main/java/com/opentune/playback/mix/BlendContinuity.kt
```

### Datos

```
core/src/main/java/com/opentune/data/LoudnessStore.kt
core/src/main/java/com/opentune/data/download/Downloads.kt
core/src/main/java/com/opentune/data/lyrics/LyricsRepository.kt
core/src/main/java/com/opentune/data/lyrics/Lyrics.kt
core/src/main/java/com/opentune/data/lyrics/LyricsQuality.kt
core/src/main/java/com/opentune/data/library/LibraryStore.kt
core/src/main/java/com/opentune/data/library/SmartPlaylists.kt
core/src/main/java/com/opentune/data/history/History.kt
core/src/main/java/com/opentune/data/history/DailyMixes.kt
core/src/main/java/com/opentune/data/radio/Radio.kt
core/src/main/java/com/opentune/data/radio/ApproxLocation.kt
core/src/main/java/com/opentune/data/podcasts/PodcastModels.kt
core/src/main/java/com/opentune/data/podcasts/PodcastParser.kt
core/src/main/java/com/opentune/data/settings/AppSettings.kt
core/src/main/java/com/opentune/data/innertube/StreamResolver.kt
core/src/main/java/com/opentune/data/innertube/InnerTubeXResolver.kt
core/src/main/java/com/opentune/data/spotify/PlaylistImport.kt
core/src/main/java/com/opentune/data/spotify/PlaylistCsv.kt
core/src/main/java/com/opentune/data/spotify/ExportedPlaylists.kt
core/src/main/java/com/opentune/data/together/Together.kt
core/src/main/java/com/opentune/data/together/RoomSession.kt
core/src/main/java/com/opentune/data/together/Nostr.kt
core/src/main/java/com/opentune/data/together/RoomCode.kt
```

### Cast

```
core/src/main/java/com/opentune/cast/Cast.kt
core/src/main/java/com/opentune/cast/Chromecast.kt
core/src/main/java/com/opentune/cast/Dlna.kt
core/src/main/java/com/opentune/cast/CastServer.kt
core/src/main/java/com/opentune/cast/Receiver.kt
```

### Pruebas citadas

```
core/src/test/java/com/opentune/playback/dsp/AudioDspTest.kt
core/src/test/java/com/opentune/playback/dsp/DspPipelineTest.kt
core/src/test/java/com/opentune/playback/dsp/PrecisionAudioSinkTest.kt
core/src/test/java/com/opentune/playback/mix/MixAnalysisTest.kt
core/src/test/java/com/opentune/playback/mix/AutomixPlanPropertiesTest.kt
core/src/test/java/com/opentune/playback/mix/BlendContinuityTest.kt
core/src/test/java/com/opentune/playback/mix/KeyAndTempoTest.kt
core/src/test/java/com/opentune/playback/LoudnessGainTest.kt
core/src/test/java/com/opentune/data/download/DownloadAudioTest.kt
core/src/test/java/com/opentune/data/download/DownloadManagementTest.kt
core/src/test/java/com/opentune/data/lyrics/LyricsTest.kt
core/src/test/java/com/opentune/data/lyrics/LyricsQualityTest.kt
core/src/test/java/com/opentune/data/library/SmartPlaylistsTest.kt
core/src/test/java/com/opentune/data/history/DailyMixesTest.kt
core/src/test/java/com/opentune/data/radio/RadioTest.kt
core/src/test/java/com/opentune/cast/CastTest.kt
core/src/test/java/com/opentune/data/together/RoomSessionTest.kt
```

---

## Conclusión

OpenTune es una referencia valiosa de **producto** y de **DSP**, no un
modelo de arquitectura para copiar. Su servicio de reproducción concentra
demasiadas responsabilidades y su fuente principal no es legítima para
VibeMusic. Las piezas que sí conviene estudiar y reimplementar de forma
original son, por este orden:

1. **DSP en flotante con headroom y limitador** (Fase 3A).
2. **Caché LRU de Media3** (Fase 3B).
3. **Descargas persistentes con reintentos** (Fase 3C).
4. **Listas inteligentes y mezclas diarias** (Fase 4A).
5. **Radio Browser** (Fase 4B).
6. **Importación sin claves** (Fase 4D).

El crossfade de dos reproductores y Together quedan explícitamente
**aparcados** hasta que exista hardware y tiempo de verificación suficientes.
