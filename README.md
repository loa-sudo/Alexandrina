# Alexandrina

**Alexandrina** es un lector de libros y audiolibros **100% local y nativo para Android** (Kotlin + Jetpack Compose + Material 3). Está diseñado para leer documentos guardados en una carpeta de tu teléfono y escucharlos con las voces del dispositivo **incluso con la pantalla apagada**, además de reproducir archivos de audio locales.

## Paleta principal — Minimalista Editorial

| Rol | Color | Hex |
| --- | --- | --- |
| Base (60%) | Crema Hueso | `#FAF9F6` |
| Texto y Contraste (30%) | Tinta Oscura | `#1C1917` |
| Acento (10%) | Rojo Vino | `#9F1239` |

Además incluye **6 paletas adicionales** para cambiar al instante: *Vino Nocturno*, *Noche Lavanda (OLED)*, *Sepia Alejandría*, *Bosque Papiro*, *Tinta & Índigo* y *Carbón & Ámbar*.

## Características principales

- **Carpeta local de libros (SAF)**: elige la carpeta de tu teléfono donde guardas tus libros (`PDF`, `EPUB`, `DOCX`, `FB2`, `TXT`, `MD`, `HTML`, `MP3`, `M4A`, `M4B`, `WAV`, `OGG`, `AAC`, `FLAC`) y se mostrarán automáticamente en tu inicio.
- **Cuadrícula editorial personalizable**: inspirada en lectores de libros clásicos, con indicador `%` superior izquierdo, botón rápido de reproducción/pausa sobre la portada, pestañas de **estanterías personalizables** y **2, 3 o 4 columnas** configurables (3 por defecto).
- **Doble modo Leer / Audiolibro**:
  - **Leer**: resaltado sincronizado oración por oración, toque en cualquier frase para escuchar desde ahí, fuentes incluidas (*Literata*, *Lora*, *Plus Jakarta Sans*, *Atkinson Hyperlegible*, sistema y monoespaciada) y carga de **fuentes propias `.ttf` / `.otf`**.
  - **Audiolibro**: división en capítulos, barra de porcentaje global, saltos de `±15 s`, control de velocidad (`0.5×–2.25×`), tono, pausa entre párrafos, temporizador de apagado (minutos o fin de capítulo) y selector de voces del dispositivo.
- **Reproducción con pantalla apagada**: servicio nativo en primer plano (`foregroundServiceType="mediaPlayback"`), `MediaSessionCompat`, notificación multimedia para pantalla de bloqueo y auriculares Bluetooth, `AudioFocus` y `Partial WakeLock`. Para audiolibros de audio local usa `Media3 ExoPlayer`.
- **Búsqueda global e historial**: busca libros, capítulos, frases dentro del texto y marcadores/notas (exportables a `.md`), y consulta todo tu historial agrupado por fecha con botón para retomar en el punto exacto.
- **Respaldos completos y automáticos**:
  - Exporta e importa un **`.zip`** con progreso de lectura, estanterías, marcadores, historial, ajustes y fuentes propias.
  - Respaldo automático opcional (`alexandrina_respaldo.json`) dentro de tu carpeta de libros.

## Instalación

1. Ve a **Releases** en este repositorio y descarga el archivo `Alexandrina-v1.0.0.apk`.
2. Ábrelo en tu teléfono Android (permite instalar desde el navegador/archivos si el sistema lo solicita).
3. Abre **Alexandrina**, toca **Seleccionar carpeta de libros** (o prueba con el relato de muestra incluido).

> *Consejo para pantalla apagada:* en algunos teléfonos (Xiaomi, Samsung, Huawei) conviene desactivar la restricción de ahorro de batería para Alexandrina y para el motor de voz de Google para evitar que el sistema corte la síntesis en segundo plano.

## Compilación local

Requiere JDK 17+ y Android SDK 35.

```bash
./gradlew testDebugUnitTest assembleRelease
```

El APK compilado se genera en `app/build/outputs/apk/release/app-release.apk`.

También puedes compilar automáticamente en la nube usando el workflow incluido en `.github/workflows/android-build.yml`.
