# Incus Admin (Incus Mobile)

Cliente nativo de Android construido con **Kotlin** y **Jetpack Compose (Material 3)** para administrar servidores y clústeres [Incus](https://linuxcontainers.org/incus/) de forma segura mediante autenticación **mTLS** y verificación **TOFU** (*Trust On First Use*).

---

## Características principales

### Seguridad y conexión multi-servidor
- **Autenticación mTLS (certificado cliente):** generación y gestión de certificados cliente desde la propia app con soporte para registro mediante **Trust Token** de Incus o importación manual en el servidor.
- **Pinning TOFU (*Trust On First Use*):** inspección y fijación de la huella SHA-256 de certificados autofirmados del servidor.
- **Almacenamiento local seguro:** gestión de perfiles de servidor y certificados aislados por servidor (`ServerRepository` + `CertificateManager`).

### Espacio de trabajo del servidor
- **Selector de proyectos:** cambio rápido entre proyectos del servidor (`default` y personalizados).
- **Lista de instancias:**
  - Diferenciación entre **Máquinas Virtuales (VMs)** y **Contenedores**.
  - Búsqueda y filtros (`Todas`, `VMs`, `Contenedores`, `Activas`, `Detenidas`).
  - IPs principales visibles directamente en cada tarjeta y barras compactas de consumo de **RAM** y **Disco**.
  - Acciones rápidas de energía (iniciar, detener, forzar apagado, reiniciar, pausar/reanudar).
- **Métricas fieles a la Web UI (`GET /1.0/metrics`):**
  - Parseo de métricas OpenMetrics/Prometheus (`incus_filesystem_*`, `incus_memory_*`) para mostrar uso real de disco y memoria, con soporte multi-nodo (`?target=<location>`).
  - Fallback automático a `state.disk` cuando la VM está detenida o no tiene `incus-agent` activo.
- **Actividad en tiempo real:** monitoreo de operaciones recientes y flujo de eventos en vivo vía WebSocket (`/1.0/events`).

### Detalle de instancia
- **Resumen:** métricas de CPU, memoria, sistemas de archivos (`/` y puntos adicionales), interfaces de red y controles de ciclo de vida.
- **Snapshots:** creación (con soporte *stateful*), restauración y eliminación.
- **Configuración:** inspección de parámetros de configuración y dispositivos.
- **Logs:** visualización, búsqueda y copia de registros de la instancia.

### Terminal y consolas integradas
- **Terminal (Shell / `exec`):** shell interactiva para instancias en ejecución mediante `xterm.js` sobre WebSocket mTLS (`LocalAssetWsProxy`).
- **Consola de texto (`console`):** conexión directa a la consola serie/texto de VMs y contenedores.
- **Consola gráfica VGA (SPICE):** visor gráfico para máquinas virtuales mediante cliente SPICE embebido sobre WebSocket mTLS.

---

## Stack tecnológico

- **Lenguaje:** Kotlin (`2.4.21`)
- **UI:** Jetpack Compose + Material 3 (`compose-bom 2026.08.00`), Navigation Compose
- **Red y WebSockets:** OkHttp (`5.5.1`) con SSL/mTLS personalizado y proxy WebSocket local para `WebView`
- **Serialización:** `kotlinx-serialization-json`
- **Criptografía:** BouncyCastle (`bcpkix-jdk18on`) + Android Keystore
- **Persistencia:** Jetpack DataStore Preferences
- **SDK:** `minSdk = 24` · `targetSdk = 37` · `compileSdk = 37`

---

## Estructura del proyecto

```text
app/src/main/
├── assets/
│   ├── spice/                  # Cliente web SPICE para consola gráfica VGA
│   └── xterm/                  # Cliente xterm.js para terminal y consola de texto
├── java/com/gatobolso/incus_admin/
│   ├── core/
│   │   ├── data/               # Repositorio de servidores (DataStore)
│   │   ├── model/              # Modelos de dominio (ServerProfile, etc.)
│   │   ├── network/            # Cliente REST/WS Incus, DTOs, eventos, parser /1.0/metrics y proxy local
│   │   ├── security/           # Gestión de certificados mTLS y pinning TOFU
│   │   └── util/               # Formateadores de bytes, porcentajes y fechas
│   ├── feature/
│   │   ├── console/            # Pantalla y ViewModel de Terminal / Consola texto / VGA
│   │   ├── instances/          # Detalle de instancia (Resumen, Snapshots, Config, Logs)
│   │   ├── servers/            # Listado y alta de servidores
│   │   └── workspace/          # Workspace del servidor, instancias y actividad
│   ├── ui/theme/               # Paleta Material 3 (claro / oscuro)
│   └── MainActivity.kt         # Grafo de navegación principal
└── res/                        # Recursos, temas y network_security_config
```

---

## Compilación y pruebas

### Requisitos
- Android Studio (compatible con AGP `9.5.3`)
- JDK 11 o superior
- Android SDK 37

### Comandos Gradle
```bash
# Ejecutar pruebas unitarias
./gradlew testDebugUnitTest

# Compilar APK de depuración
./gradlew assembleDebug
```

El APK generado quedará en:
`app/build/outputs/apk/debug/app-debug.apk`

---

## Notas de seguridad
- Los certificados cliente, huellas TOFU y perfiles de servidor se almacenan únicamente en el dispositivo del usuario.
- `local.properties` y los artefactos de compilación están excluidos mediante `.gitignore` para evitar filtrar rutas locales o credenciales en el repositorio.
