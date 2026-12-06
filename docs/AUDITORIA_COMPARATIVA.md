# Auditoría comparativa VibeMusic / OpenTune

Auditoría hecha el **4 de diciembre de 2026**.

- **VibeMusic 3.2.0** (`DMorenoH0/VibeMusic`), commit `fe310b4`, APK publicado y
  verificado en emulador.
- **OpenTune** (`justshivv/Opentune`), commit `0eff07f`, `versionName 1.1.0`,
  `versionCode 47`.

## Cómo leer las categorías

| Categoría | Significado |
|---|---|
| **Implementado y probado** | Hay código y se verificó con tests y/o en emulador. |
| **Parcialmente implementado** | Hay código real, pero falta una parte, una fuente o una verificación. |
| **Solo UI** | La pantalla existe, pero no hay lógica real detrás. |
| **Simulado** | Devuelve datos falsos o un resultado prefijado. |
| **No implementado** | No existe. |
| **No aplica** | No tiene sentido para el alcance de VibeMusic. |
| **Requiere servicio/credenciales** | El código existe o puede existir, pero sin un servicio externo o credenciales no se puede probar de extremo a extremo. |

> «Probado» significa **probado en esta auditoría o en la release 3.2.0**, no
> «compila». Un test unitario no demuestra que el audio suene bien en un
> teléfono real.

## Tabla principal

| # | Área / función | OpenTune (evidencia) | VibeMusic 3.2.0 (evidencia) | Categoría VibeMusic | Decisión |
|---|---|---|---|---|---|
| 1 | Reproducción básica | `playback/PlaybackService.kt` **[CÓDIGO]** | `MusicPlaybackService.kt`, `PlayerController.kt`; verificado en emulador | **Implementado y probado** | Mantener. |
| 2 | Cola y orden | `QueueStore.kt`, `QueueTimeline.kt` **[CÓDIGO]** | Cola en `PlayerController`; restaurada tras `force-stop` | **Implementado y probado** | Mantener. |
| 3 | Sesión y notificación | `MediaLibraryService`, `MediaSession` **[CÓDIGO]** | `MediaSessionService`, notificación; verificado | **Implementado y probado** | Mantener. |
| 4 | Restauración de sesión | `onPlaybackResumption` **[CÓDIGO]** | SharedPreferences privadas; reanuda en pausa; verificado | **Implementado y probado** | Mantener. |
| 5 | Velocidad de reproducción | Ajustes de playback **[CÓDIGO]** | 0,5×–2×; verificado en `dumpsys media_session` | **Implementado y probado** | Mantener. |
| 6 | Temporizador de sueño | `playback/SleepTimer.kt` **[CÓDIGO]** | Implementado con fundido o fin de canción; verificado | **Implementado y probado** | Mantener. |
| 7 | Aleatorio / repetir | `PlayerConnection.kt` **[CÓDIGO]** | `PlayerController`; verificado | **Implementado y probado** | Mantener. |
| 8 | Crossfade simple | `Crossfade.kt` (dos reproductores) **[CÓDIGO]** | No existe | **No implementado** | Fase 3/5: empezar por fade de un reproductor. |
| 9 | Automix con análisis | `mix/MixAnalysis.kt`, `MixAnalyzer.kt` **[CÓDIGO]** | No existe | **No implementado** | Aplazado; requiere dos reproductores y hardware. |
| 10 | Ecualizador | 15 bandas, biquads, `dsp/AudioDsp.kt` **[CÓDIGO]** | EQ del sistema, 5 anclas, `EqualizerController.kt` | **Parcialmente implementado** | Fase 3A: DSP propio con 10 bandas. |
| 11 | Bass Boost | Low shelf +12 dB **[CÓDIGO]** | Preset «Bass Boost» dentro del EQ global | **Parcialmente implementado** | Fase 3A: control dedicado con headroom. |
| 12 | Presets de sonido | `AppSettings.kt` (`EQ_BANDS_HZ`, presets) **[CÓDIGO]** | 12 presets en `EqPresets.kt` | **Implementado y probado** (unitario) | Mantener y ampliar. |
| 13 | Headroom / anti-clipping | `preampGain`, `softLimit` **[CÓDIGO]** | No existe; depende del EQ del sistema | **No implementado** | Fase 3A: obligatorio con el DSP. |
| 14 | Normalización de volumen | `LoudnessStore.kt`, `loudnessGainDb` **[CÓDIGO]** | No existe | **No implementado** | Fase 5: Audius no da loudness; análisis local. |
| 15 | AutoEq / corrección de auriculares | `data/autoeq/` **[CÓDIGO]** | No existe | **No implementado** | Opcional; requiere datos libres. |
| 16 | Efectos espaciales / 8D | `Space3D`, `DspParams` **[CÓDIGO]** | No existe | **No implementado** | No previsto a corto plazo. |
| 17 | Caché de audio | `playback/AudioCache.kt` (SimpleCache LRU) **[CÓDIGO]** | No existe | **No implementado** | Fase 3B: bajo riesgo. |
| 18 | Descargas | `data/download/Downloads.kt` (WorkManager) **[CÓDIGO]** | `AudioDownloader`, `DownloadService`, `DownloadBus`; descargas directas y Audius | **Implementado y probado** (unitario) | Fase 3C: cola, reintentos, Wi-Fi only. |
| 19 | Reanudación de descargas | WorkManager + índice JSON **[CÓDIGO]** | Servicio propio; sin prueba de reanudación tras muerte | **Parcialmente implementado** | Fase 3C. |
| 20 | Exportar descargas | `DownloadExport` **[CÓDIGO]** | Exportación de playlist CSV; no de audio | **Parcialmente implementado** | Fase 3C si se necesita. |
| 21 | Letras sincronizadas | Varias fuentes + LRCLIB **[CÓDIGO]** | LRCLIB, LRC, resaltado y salto; verificado con letra real | **Implementado y probado** | Mantener. |
| 22 | Letras offline | `Downloads.lyricsFileFor` **[CÓDIGO]** | No existe | **No implementado** | Fase 4. |
| 23 | Letras palabra por palabra | `LyricsQuality`, `SongParts` **[CÓDIGO]** | Solo línea a línea | **Parcialmente implementado** | Mejora futura. |
| 24 | Historial de escucha | `data/history/History.kt` **[CÓDIGO]** | Room, 6 reproducciones / 4 artistas verificadas | **Implementado y probado** | Mantener. |
| 25 | Estadísticas Replay | `Wrapped.kt`, `ReplaySummary` **[CÓDIGO]** | Historial básico; sin Replay | **Parcialmente implementado** | Fase 4A. |
| 26 | Listas inteligentes | `SmartPlaylists.kt` **[CÓDIGO]** | «Para ti» calculado en dispositivo | **Parcialmente implementado** | Fase 4A: reglas configurables. |
| 27 | Mezclas diarias | `DailyMixes.kt`, `Daylist.kt` **[CÓDIGO]** | No existe | **No implementado** | Fase 4A. |
| 28 | Autoplay / radio infinita | `Autoplay.kt` **[CÓDIGO]** | No existe | **No implementado** | Fase 4A. |
| 29 | Favoritos | `LibraryStore.kt` **[CÓDIGO]** | Room, favoritos | **Implementado y probado** | Mantener. |
| 30 | Listas locales | `LocalPlaylist` **[CÓDIGO]** | Room, crear/renombrar/borrar/reordenar | **Implementado y probado** | Mantener. |
| 31 | Sincronización con YouTube | `remoteId`, `privacy`, `account` **[CÓDIGO]** | Importador oficial con API | **Requiere servicio/credenciales** | No prometer sin clave. |
| 32 | Sincronización con Spotify | `spotifyId`, `spotifyRevision` **[CÓDIGO]** | Importador oficial con OAuth; credenciales cifradas | **Requiere servicio/credenciales** | Mantener como vía opcional. |
| 33 | Importar playlist por enlace | `PlaylistImport.kt` **[CÓDIGO]** | `PlaylistImportAnalyzer`, `SpotifyPlaylistImporter`, `YouTubePlaylistImporter` | **Requiere servicio/credenciales** | Ya existe; falta probar con credenciales reales. |
| 34 | Importar CSV | `PlaylistCsv.kt`, `ExportedPlaylists.kt` **[CÓDIGO]** | `CsvSupport.kt`, `CsvImportScreen.kt`; tests unitarios | **Implementado y probado** (unitario) | Mantener; falta prueba en emulador con archivo real. |
| 35 | Importar texto pegado | Parseo de enlaces **[CÓDIGO]** | `PlaylistLinks.kt` | **Implementado y probado** (unitario) | Mantener. |
| 36 | Exportar playlist | `ExportedPlaylists.kt` **[CÓDIGO]** | `exportPlaylist` + CSV | **Implementado y probado** (unitario) | Mantener. |
| 37 | Radio por Internet | `data/radio/Radio.kt` (Radio Browser) **[CÓDIGO]** | No existe | **No implementado** | Fase 4B: API pública, sin clave. |
| 38 | Podcasts | Catálogo de YouTube Music (`PodcastParser.kt`) **[CÓDIGO]** | No existe | **No implementado** | Fase 4C: solo RSS público, no YouTube. |
| 39 | Audiolibros | Reanudación de episodios **[CÓDIGO]** | No existe | **No implementado** | Fase 4C junto a podcasts. |
| 40 | Cast (Chromecast) | `cast/Chromecast.kt` **[CÓDIGO]** | No existe | **No implementado** | Fase 5: Media3 Cast. |
| 41 | DLNA | `cast/Dlna.kt` **[CÓDIGO]** | No existe | **No implementado** | Fase 5: solo con librería mantenida. |
| 42 | Listen Together | `data/together/` (Nostr, E2E) **[CÓDIGO]** | No existe | **No implementado** | No previsto sin backend y dos dispositivos. |
| 43 | Android Auto | `playback/CarLibrary.kt` **[CÓDIGO]** | No existe | **No implementado** | Fuera del alcance actual. |
| 44 | Widget de inicio | `app/.../widget/` **[CÓDIGO]** | No existe | **No implementado** | Fase 5: Glance. |
| 45 | Android TV | `tv/` **[CÓDIGO]** | No existe | **No aplica** | Fuera de alcance. |
| 46 | Wear OS | `wear/` **[CÓDIGO]** | No existe | **No aplica** | Fuera de alcance. |
| 47 | Escritorio | `desktop/` **[CÓDIGO]** | No existe | **No aplica** | Fuera de alcance. |
| 48 | Web app | `web/` **[CÓDIGO]** | No existe | **No aplica** | Fuera de alcance. |
| 49 | USB bit-perfect | `BitPerfectUsb.kt`, `ExclusiveUsbOutput.kt` **[CÓDIGO]** | No existe | **No implementado** | No previsto. |
| 50 | Last.fm | `data/lastfm/` **[CÓDIGO]** | No existe | **Requiere servicio/credenciales** | Fase 5 opcional. |
| 51 | ListenBrainz | `data/listenbrainz/` **[CÓDIGO]** | No existe | **Requiere servicio/credenciales** | Fase 5 opcional. |
| 52 | Subsonic | `data/subsonic/Subsonic.kt` **[CÓDIGO]** | No existe | **Requiere servicio/credenciales** | Fase 5 opcional. |
| 53 | Reconocimiento de canción | `data/recognize/` **[CÓDIGO]** | No existe | **Requiere servicio/credenciales** | No previsto. |
| 54 | SponsorBlock | `data/sponsorblock/SponsorBlock.kt` **[CÓDIGO]** | No existe | **No implementado** | No aplica a Audius. |
| 55 | Addons lossless | `data/addons/`, `services/lossless-addon/` **[CÓDIGO]** | No existe | **No implementado** | No previsto. |
| 56 | Actualizador propio | `UpdateCheck.kt`, `Updater.kt` **[CÓDIGO]** | `UpdateService`, GitHub Releases; verificado | **Implementado y probado** | Mantener. |
| 57 | Búsqueda online | `MusicRepository.kt` **[CÓDIGO]** | Audius + Deezer previews + YouTube metadatos | **Implementado y probado** | Mantener. |
| 58 | Audio completo de YouTube | `StreamResolver` + NewPipe **[CÓDIGO]** | No; solo IFrame oficial y metadatos | **No aplica** | **No se hará**: extracción no autorizada. |
| 59 | Audio completo de Spotify | `SpotifyWebPlayer` **[CÓDIGO]** | No; solo API oficial de importación | **No aplica** | **No se hará**: DRM. |
| 60 | Reproducción local | No es el foco **[DOC]** | MediaStore + SAF | **Implementado y probado** | Mantener. |
| 61 | Descarga de YouTube/Spotify | `Downloads` sobre streams resueltos **[CÓDIGO]** | No | **No aplica** | **No se hará**. |
| 62 | Multi-idioma (36) | `i18n/` **[CÓDIGO]** | Español | **Parcialmente implementado** | Fase 6: traducciones reales, sin prometer 36. |
| 63 | Temas y diseños | Varios diseños **[CÓDIGO]** | Un diseño AMOLED | **Parcialmente implementado** | Fase 6. |
| 64 | Accesibilidad | No verificado **[NO VERIFICADO]** | No verificado | **Parcialmente implementado** | Fase 6. |

## Resumen por categoría

| Categoría | Nº aproximado | Ejemplos |
|---|---|---|
| Implementado y probado | 16 | reproducción, cola, sesión, velocidad, letras, historial, descargas, CSV. |
| Parcialmente implementado | 10 | EQ, Bass Boost, reanudación de descargas, Replay, listas inteligentes, idiomas, temas. |
| Solo UI | 0 | No se encontró ninguna función de VibeMusic que sea solo pantalla. |
| Simulado | 0 | No se encontró ningún resultado simulado en VibeMusic. |
| No implementado | 22 | crossfade, Automix, caché, normalización, radio, podcasts, Cast, Together, widget. |
| No aplica | 9 | TV, Wear, escritorio, web, USB bit-perfect, extracción de YouTube/Spotify. |
| Requiere servicio/credenciales | 6 | Spotify, YouTube Data API, Last.fm, ListenBrainz, Subsonic, reconocimiento. |

> Los números son orientativos: la tabla agrupa funciones relacionadas.

## Hallazgos importantes

1. **VibeMusic no tiene funciones simuladas ni botones muertos** en las áreas
   auditadas. Lo que no existe está marcado como no implementado, no como
   «próximamente» falso.
2. **La deuda principal de audio es real**: el EQ actual usa la sesión global 0
   (`EqualizerController.kt`), no es por app y puede no existir en algunos
   OEM. Eso justifica el DSP propio como primer incremento de Fase 3.
3. **La caché y las descargas son las mejoras de menor riesgo**: Media3 ya
   ofrece `SimpleCache` y VibeMusic ya tiene un servicio de descargas.
4. **Crossfade y normalización no son «una tarde»**: OpenTune necesita dos
   reproductores, análisis de audio y un dato de loudness que Audius no
   entrega. Prometerlos sin pruebas sería dishonest.
5. **La importación oficial ya está hecha**, pero no se pudo probar de extremo
   a extremo por falta de credenciales. La vía CSV/texto sí está probada a
   nivel unitario y es la que se puede verificar sin claves.
6. **OpenTune no es un modelo de arquitectura**: su `PlaybackService` de
   166 KB concentra demasiadas responsabilidades. VibeMusic debe mantener
   clases pequeñas y testeables.

## Qué se puede verificar sin credenciales

- DSP, EQ, Bass Boost, headroom y limitador (tests JVM + emulador).
- Caché LRU (emulador).
- Descargas y reanudación (emulador).
- Listas inteligentes y mezclas diarias (tests + emulador).
- Radio Browser (emulador con red).
- Podcasts RSS (emulador con red).
- CSV y texto pegado (tests + emulador con archivo real).
- Crossfade simple (emulador).
- Widget (emulador).

## Qué no se puede verificar sin credenciales o hardware

- Importación oficial de Spotify/YouTube de extremo a extremo.
- Last.fm / ListenBrainz.
- Subsonic.
- Cast/DLNA (sin dispositivos).
- Together (sin dos dispositivos y relays).
- Bluetooth real, USB bit-perfect, Android Auto (sin hardware).
- Reconocimiento de canción (sin servicio).

## Decisión de la próxima fase

**Fase 3A: DSP propio mínimo.**

Motivo: es la pieza de mayor valor, la más autocontenida y la que se puede
probar sin credenciales ni hardware. Incluye:

- `AudioProcessor` original insertado en Media3.
- Biquads (peaking, low shelf, high shelf, high pass).
- 10 bandas + Bass Boost.
- Headroom automático + limitador suave.
- Fallback al EQ del sistema.
- Tests JVM de respuesta en frecuencia, headroom, limitador y formatos.
- Verificación en emulador con audio real de Audius.

El crossfade, la normalización por pista, la radio, los podcasts, Cast y
Together quedan para fases posteriores, con sus propios criterios de
verificación.
