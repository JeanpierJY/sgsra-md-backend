# 🏗️ Arquitectura del Proyecto — SGSRA-MD (Master Drilling Perú S.A.)

Documento técnico de referencia que describe la **estructura del repositorio**, la **arquitectura de comunicación**, los **flujos operativos principales** y el **resumen de acciones por rol (qué puede hacer y cómo lo realiza)**.

---

## 1. Estructura del Repositorio

```text
sgsra-md-backend/
├── README.md                        # Guía de arranque, despliegue en Render y compilación APK
├── Query_sgsra_db.sql               # Script DDL completo (PostgreSQL 16/18) + usuarios semilla
├── Data_Insercion.sql               # Datos de prueba (maquinarias, repuestos, herramientas, etc.)
├── skills/                          # Documentación técnica y funcional del proyecto
│   ├── contexto_proyecto_sgsra.md   # Contexto maestro, stack, RF01-RF50 y modelo de BD
│   ├── arquitectura_proyecto.md     # Este documento
│   ├── manual_usuario_sgsra.md      # Manual de usuario para los 3 roles
│   ├── flujo_pruebas_e2e_sgsra.md   # Guía de pruebas integradas E2E
│   └── Listado de tareas pendientes.md
│
├── sgsra-md/                        # BACKEND (Java 21 + Spring Boot 3.x/4.x)
│   ├── Dockerfile                   # Imagen Docker multi-etapa para Render Cloud
│   ├── pom.xml                      # Dependencias (Web, JPA, Security, PostgreSQL, POI, Firebase)
│   └── src/main/java/com/masterdrilling/sgsramd/
│       ├── config/                  # Seguridad, WebMvc (/uploads/**), Swagger y tareas programadas
│       ├── controller/              # Controladores REST (/api/v1/*)
│       ├── service/ & service/impl/ # Lógica de negocio, almacenamiento local y push FCM
│       ├── DAO/                     # Repositorios Spring Data JPA
│       ├── model/entity/ & enums/   # Entidades JPA mapeadas a PostgreSQL
│       ├── dto/request/ & response/ # Contratos de entrada/salida JSON
│       └── exception/               # GlobalExceptionHandler (respuestas homogéneas)
│
└── sgsra_mobile/                    # FRONTEND MÓVIL (Flutter 3.x / Dart - Clean Architecture + BLoC)
    ├── pubspec.yaml                 # Dependencias (flutter_bloc, dio, sqflite, mobile_scanner, firebase)
    ├── android/                     # Configuración Android, google-services.json y MethodChannel
    └── lib/
        ├── main.dart                # Inicialización de ApiService y PushNotificationService (FCM)
        ├── app.dart                 # Tema corporativo y rutas base
        ├── core/
        │   ├── constants/           # ApiService (host Render), AppColors
        │   ├── network/             # DioClient (timeouts, interceptores)
        │   ├── session/             # SessionManager (FlutterSecureStorage)
        │   ├── services/            # PushNotificationService (FCM)
        │   └── widgets/             # PerfilBoton, ImagenProducto, NotificacionBell
        └── features/
            ├── auth/                # Login, huella, recuperación con selfie, MiPerfilScreen, HomeRouter
            ├── mecanico/            # Catálogo, Carrito/Solicitudes, Historial, Herramientas en custodia
            ├── administrador/       # Bandeja FIFO, Auditoría, Catálogo (Repuestos + Maquinarias), Reportes, Personal
            ├── almacen/             # Dashboard, Despacho (Repuestos + Herramientas), Retorno QR, Catálogo Pañol
            └── notificaciones/      # Bandeja de notificaciones y redirección por rol
```

---

## 2. Arquitectura y Flujo de Comunicación

```mermaid
flowchart LR
    M["App Móvil Flutter (Android APK)"] -->|"HTTPS REST / JSON (Dio)"| R["Backend Spring Boot (Render Docker)"]
    R -->|"JPA / Hibernate"| DB[("PostgreSQL (sgsra_db)")]
    R -->|"Archivos multipart"| ST["Storage /uploads/**"]
    R -->|"Firebase Admin SDK"| FCM["Firebase Cloud Messaging"]
    FCM -->|"Push externo (app cerrada)"| M
    M -->|"Offline (socavón)"| SQ[("SQLite Cifrado Local")]
```

1. **App Móvil → Backend:** Todas las peticiones salen desde `DioClient` hacia `https://sgsra-md-backend.onrender.com/api/v1/...`.
2. **Backend → PostgreSQL:** Los controladores (`@RestController`) delegan a los servicios (`@Service`), que persisten mediante Spring Data JPA (`DAO/*`) en PostgreSQL.
3. **Notificaciones Push (FCM):** Al iniciar sesión, `HomeRouter` llama a `PushNotificationService.sincronizarToken()`, que envía el token del teléfono a `PUT /api/v1/notificaciones/token`. Cuando ocurre un evento (solicitud, dictamen, mora, extravío), `FirebaseNotificacionServiceImpl` guarda la alerta en `notificacion` y envía el push externo vía Firebase.
4. **Modo Offline:** Si el mecánico está en socavón sin red al enviar una solicitud, `repuesto_local_datasource.dart` la guarda en SQLite cifrado hasta recuperar conexión.

---

## 3. Flujos Principales del Sistema

### 3.1 Flujo de Autenticación y Recuperación
1. **Login:** Usuario ingresa correo y contraseña (o usa **huella dactilar** vía `local_auth` con credenciales guardadas en `FlutterSecureStorage`).
2. **Bloqueo escalonado:** 3 fallos = 5 min, 6 fallos = 15 min, 9 fallos = cuenta `BLOQUEADA`.
3. **Recuperación:** El trabajador toca *¿Olvidó su contraseña?*, toma una **selfie en vivo** y envía la solicitud. El Administrador la aprueba, genera una clave temporal y la envía directo por **WhatsApp** (`wa.me`).

### 3.2 Flujo de Repuestos (Mecánico → Administrador → Almacenista)
1. **Mecánico** agrega repuestos en **Catálogo**, elige maquinaria (`MD-RB-01`), prioridad y justificación en **Solicitudes**, y envía (`SOL-2026-XXXX`, estado `PENDIENTE`).
2. **Administrador** recibe alerta, evalúa en **Bandeja** (aprueba total, aprueba parcialmente ítem por ítem o rechaza con motivo).
3. **Almacenista** ve la solicitud en **Dashboard / Despacho → Repuestos**, confirma la entrega física → pasa a `ENTREGADA` y descuenta el stock en PostgreSQL.

### 3.3 Flujo de Herramientas / Pañol (Almacenista ↔ Mecánico)
1. **Préstamo:** Almacenista selecciona mecánico por DNI y hasta 5 herramientas disponibles en **Despacho → Herramientas** con firma digital.
2. **Custodia:** El mecánico ve sus herramientas en **Herramientas** (`En curso`, `Retraso/Alerta`, `Devueltas`).
3. **Retorno:** Almacenista escanea el **QR** (o busca manualmente) en **Retorno**, inspecciona estado (`BUEN_ESTADO`, `CON_AVERIA`, `INCOMPLETA`) y confirma.
4. **Alta y Extravío:** Almacenista registra nuevas herramientas (con QR y foto) y reporta extravíos imputando al último custodio.

---

## 4. Resumen de Acciones por Rol y el Cómo

### 4.1 Rol: `MECANICO` (`MecanicoMainScreen`)

| Acción | Cómo lo realiza |
| :--- | :--- |
| **Iniciar sesión / Huella** | En `login_screen.dart` con correo + contraseña o botón biométrico (`local_auth`). |
| **Consultar catálogo de repuestos** | Pestaña **Catálogo** (`catalogo_screen.dart`): buscador predictivo y ficha modal con foto. |
| **Solicitar repuestos** | Pestaña **Solicitudes** (`carrito_pedido_screen.dart`): selecciona maquinaria (con miniatura), prioridad, justificación ($\ge 10$ caracteres) y envía (`POST /api/v1/solicitudes`). |
| **Ver estado y dictámenes** | Pestaña **Historial** (`historial_solicitudes_screen.dart`): filtra por estado y toca la tarjeta para ver motivos de rechazo. |
| **Ver herramientas en custodia** | Pestaña **Herramientas** (`herramientas_prestadas_screen.dart`): 3 sub-pestañas (*En curso*, *Retraso/Alerta*, *Devueltas*). |
| **Editar teléfono / clave / foto** | Botón superior derecho **Mi Perfil** (`mi_perfil_screen.dart`). |

### 4.2 Rol: `ADMINISTRADOR` (`AdminMainScreen`)

| Acción | Cómo lo realiza |
| :--- | :--- |
| **Aprobar / Rechazar solicitudes** | Pestaña **Bandeja** (`bandeja_solicitudes_screen.dart`): orden FIFO, filtros por prioridad/fecha, aprobación total, parcial ítem por ítem o rechazo (`PUT /api/v1/solicitudes/{num}/evaluar`). |
| **Gestionar Repuestos y Maquinarias** | Pestaña **Catálogo** (`mantenimiento_catalogo_screen.dart` + `maquinarias_catalogo_tab.dart`): 2 pestañas superiores (*Repuestos* \| *Maquinarias*) con buscador, filtros por estado, creación, edición, switch de baja/habilitación y subida de foto. |
| **Consultar Proveedores** | Ícono de empresa en el AppBar de **Catálogo** (`proveedores_modal.dart`): llamada nativa por `MethodChannel` (`Intent.ACTION_DIAL`). |
| **Ver Auditoría** | Pestaña **Auditoría** (`auditoria_screen.dart`): bitácora `SHA-256` con filtros por fecha, DNI y acción. |
| **Exportar Reportes** | Pestaña **Reportes** (`reportes_analiticos_screen.dart`): gráficos y exportación a `.xlsx` / `.csv`. |
| **Gestionar Personal y Claves** | Pestaña **Personal** (`gestion_personal_screen.dart` + `solicitudes_recuperacion_screen.dart`): activar/desactivar cuentas, editar nombre (sin editar teléfono), cotejar selfie y enviar clave temporal por **WhatsApp**. |

### 4.3 Rol: `ALMACENISTA` (`AlmacenMainScreen`)

| Acción | Cómo lo realiza |
| :--- | :--- |
| **Monitorear pañol y aprobados** | Pestaña **Dashboard** (`dashboard_almacen_screen.dart`): indicadores en vivo, repuestos aprobados por entregar y préstamos activos. |
| **Despachar repuestos** | Pestaña **Despacho → Repuestos** (`despacho_screen.dart`): selecciona solicitud aprobada y confirma entrega (`PUT /api/v1/solicitudes/{num}/entregar`), descontando stock. |
| **Prestar herramientas** | Pestaña **Despacho → Herramientas**: selecciona mecánico, hasta 5 herramientas disponibles y firma digital (`POST /api/v1/prestamos`). |
| **Recibir devolución por QR** | Pestaña **Retorno** (`retorno_qr_screen.dart`): escáner QR con cámara trasera o buscador, registra estado físico y confirma (`POST /api/v1/prestamos/devolucion`). |
| **Crear herramientas y reportar extravío** | Pestaña **Herramientas** (`registrar_herramienta_screen.dart`): alta con foto, generación de etiqueta QR (`qr_herramienta.dart`) y botón de **Reportar extravío** (`POST /api/v1/prestamos/extravio`). |
