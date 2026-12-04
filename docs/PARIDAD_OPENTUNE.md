# Paridad funcional con OpenTune

Auditoría hecha el 4 de diciembre de 2026 sobre dos repositorios reales:

- **VibeMusic** (`DMorenoH0/VibeMusic`), versión 3.1.0 publicada y cambios de
  la 3.2.0 en el árbol de trabajo.
- **OpenTune** (`justshivv/Opentune`), clon de referencia en
  `C:\Users\david\AppData\Local\Temp\opencode\opentune`, solo para estudiar
  ideas. No se copió código protegido.

OpenTune es un cliente de YouTube Music: obtiene el audio con motores propios
(InnerTubeX, NewPipeExtractor) y reproduce el catálogo de YouTube. VibeMusic
usa **Audius** como fuente de audio autorizada y deja YouTube y Spotify como
metadatos o reproductor oficial embebido. Por eso la paridad se plantea en
**funciones de producto**, no en «reproducir el mismo catálogo por extracción»:
esa vía queda fuera por licencias y condiciones de uso y no se va a implementar.

## Qué está realmente implementado

### VibeMusic

| Área | Estado real |
|---|---|
| Reproducción | Media3 ExoPlayer + MediaSession, segundo plano, notificación, pantalla de bloqueo, cola, aleatorio, repetir, velocidad 0,5×–2× y reanudación de la sesión en pausa. |
| Biblioteca | MediaStore y SAF, favoritos, listas, descargas, historial de escucha agrupado, «Para ti» calculado en el dispositivo. |
| Descubrimiento | Audius v1 (canciones, artistas, álbumes, listas, tendencias), Deezer solo vistas previas de 30 s, YouTube Data API v3 solo metadatos y reproductor IFrame oficial. |
| Letras | LRCLIB bajo demanda, LRC sincronizado con resaltado y salto por línea, texto plano cuando la duración no cuadra, caché local. |
| Descargas | Enlaces HTTPS directos y pistas de Audius con `is_downloadable`; nunca se omite una compra o condición. |
| Audio | Ecualizador global por sesión de audio, Bluetooth, temporizador de sueño con fundido o fin de canción. |
| Interfaz | Compose AMOLED, cinco secciones (Inicio, Explorar, Buscar, Descargas, Biblioteca), reproductor compacto y completo. |
| Integraciones | Importador Spotify/YouTube con APIs oficiales y credenciales cifradas; actualizador propio desde GitHub Releases. |
| Plataformas | Solo Android (móvil/tablet). |

### OpenTune (según código y documentación del repo)

| Área | Estado real |
|---|---|
| Reproducción | Motores de streaming de YouTube, cambio de calidad sin corte, crossfade, Automix, normalización de volumen, ecualizador de 15 bandas, AutoEq, salida bit-perfect por USB en Android 14+. |
| Letras | Sincronizadas palabra por palabra desde varias fuentes, uso offline y exportación como imagen o vídeo. |
| Biblioteca | Me gusta, listas, listas inteligentes, mezclas diarias, Replay, importación de Spotify/YouTube, scrobbling Last.fm/ListenBrainz, servidor Subsonic. |
| Extras | Radio por Internet (Radio Browser), podcasts y audiolibros, Listen Together, Cast/DLNA, Android Auto, TV, Wear, escritorio, web, widget, reconocimiento de canciones. |
| Interfaz | Siete diseños de reproductor, temas claro/oscuro/negro puro, color de acento, Liquid Glass, 36 idiomas. |

## Diferencias y decisión

| Función de OpenTune | VibeMusic 3.1.0 | Decisión |
|---|---|---|
| Catálogo completo de YouTube Music por extracción | No | **No se hará**: exige eludir la reproducción oficial. Se mantiene YouTube embebido y Audius como audio. |
| Crossfade / Automix | No | Fase 3: fundido configurable entre pistas de la cola. |
| Normalización de volumen | No | Fase 3: ganancia por pista y objetivo de sonoridad. |
| Ecualizador de 15 bandas + AutoEq | Solo ecualizador global | Fase 3: EQ por bandas con presets; AutoEq opcional si hay datos libres. |
| Letras sincronizadas | **Sí desde 3.2.0** (LRCLIB, línea a línea) | Hecho; palabra por palabra y exportación quedan como mejora. |
| Descargas offline | Sí, solo fuentes autorizadas | Se mantiene la regla; no habrá descarga de YouTube/Spotify. |
| Radio por Internet | No | Fase 4: Radio Browser (API pública, sin clave). |
| Podcasts / audiolibros | No | Fase 4: fuentes RSS públicas con reanudación. |
| Listen Together | No | Fase 5, solo si hay backend y se puede probar de verdad. |
| Cast / DLNA | No | Fase 5: Media3 Cast; DLNA solo con librería mantenida. |
| Android Auto / TV / Wear / escritorio / web | No | Fuera del alcance actual; el proyecto es una app Android de teléfono. |
| Widget de inicio | No | Fase 5: Glance. |
| Reconocimiento de canción | No | No previsto: requiere servicio externo y micrófono. |
| Scrobbling Last.fm / ListenBrainz | No | Fase 5: API oficial con token del usuario. |
| Subsonic | No | Fase 5: cliente opcional. |
| Listas inteligentes / mezclas / Replay | Parcial («Para ti») | Fase 4: mezclas por estado de ánimo y listas inteligentes locales. |
| Importar Spotify/YouTube | Sí, con APIs oficiales | Hecho en 3.1.0; falta la vía sin claves (embed/CSV/texto). |
| Varios diseños y 36 idiomas | Un diseño AMOLED, español | Fase 6: dos o tres diseños y traducciones reales, sin prometer 36. |
| Actualizador propio | Sí | Hecho. |

## Plan por fases

1. **Auditoría** — hecha y documentada aquí.
2. **Arquitectura** — hecha: playback, data, ui y viewmodel separados; Room v4 con migraciones aditivas.
3. **Reproducción** — sesión restaurada, velocidad, temporizador con fundido (3.2.0). Pendiente: crossfade, normalización y EQ por bandas.
4. **Biblioteca y descubrimiento** — historial hecho (3.2.0). Pendiente: listas inteligentes, radio, podcasts y la importación sin claves.
5. **Descargas y letras** — letras hechas (3.2.0); descargas autorizadas ya existían. Pendiente: cola de descargas y reintentos.
6. **Audio e interfaz** — pendiente: crossfade/normalización, diseños alternativos, accesibilidad y traducciones.
7. **Integraciones** — pendiente: Last.fm/ListenBrainz, Cast, widget y Subsonic, cada una solo si se puede verificar.
8. **Pruebas y entrega** — 158 pruebas unitarias y 2 instrumentadas en verde; APK firmado por CI.

## Reglas que no cambian

- Sin resultados simulados ni botones muertos.
- Sin elusión de DRM, anuncios o condiciones de acceso.
- Sin secretos en el repositorio.
- Migraciones Room aditivas y datos del usuario intactos.
- Cada función nueva se prueba en emulador o se documenta como no verificada.
