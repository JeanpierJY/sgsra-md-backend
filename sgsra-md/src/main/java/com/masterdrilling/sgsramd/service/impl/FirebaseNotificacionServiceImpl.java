package com.masterdrilling.sgsramd.service.impl;

import com.google.auth.oauth2.GoogleCredentials;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.messaging.AndroidConfig;
import com.google.firebase.messaging.AndroidNotification;
import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.Message;
import com.google.firebase.messaging.Notification;
import com.masterdrilling.sgsramd.DAO.Notificacion_DAO;
import com.masterdrilling.sgsramd.DAO.Usuario_DAO;
import com.masterdrilling.sgsramd.dto.response.MensajeGenericoResponse;
import com.masterdrilling.sgsramd.dto.response.NotificacionResponse;
import com.masterdrilling.sgsramd.exception.RecursoNoEncontradoException;
import com.masterdrilling.sgsramd.model.entity.Notificacion;
import com.masterdrilling.sgsramd.model.entity.Usuario;
import com.masterdrilling.sgsramd.model.enums.RolUsuario;
import com.masterdrilling.sgsramd.service.INotificacionService;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class FirebaseNotificacionServiceImpl implements INotificacionService {

    private static final Logger log = LoggerFactory.getLogger(FirebaseNotificacionServiceImpl.class);
    private final Notificacion_DAO notificacionRepository;
    private final Usuario_DAO usuarioRepository;

    private record RolInfo(String dni, String rol) {}

    @PostConstruct
    public void inicializarFirebase() {
        try {
            if (!FirebaseApp.getApps().isEmpty()) {
                return;
            }
            String json = System.getenv("FIREBASE_CREDENTIALS_JSON");
            if (json == null || json.isBlank()) {
                log.warn("[FCM] Variable FIREBASE_CREDENTIALS_JSON no configurada; push externo desactivado.");
                return;
            }
            try (ByteArrayInputStream is = new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8))) {
                FirebaseOptions options = FirebaseOptions.builder()
                        .setCredentials(GoogleCredentials.fromStream(is))
                        .build();
                FirebaseApp.initializeApp(options);
                log.info("[FCM] Firebase Admin SDK inicializado correctamente.");
            }
        } catch (Exception e) {
            log.error("[FCM] No se pudo inicializar Firebase Admin SDK: {}", e.getMessage());
        }
    }

    @Override
    @Transactional
    public void enviarNotificacion(String destinatario, String titulo, String mensaje) {
        log.info("[ALERTA PUSH/DB] Destinatario: {} | Titulo: {} | Mensaje: {}", destinatario, titulo, mensaje);
        
        String dni = null;
        String rol = null;
        if ("ADMINISTRACION".equalsIgnoreCase(destinatario) || "ADMINISTRADOR".equalsIgnoreCase(destinatario)) {
            rol = "ADMINISTRADOR";
        } else if ("ALMACEN".equalsIgnoreCase(destinatario) || "ALMACENISTA".equalsIgnoreCase(destinatario)) {
            rol = "ALMACENISTA";
        } else if ("MECANICO".equalsIgnoreCase(destinatario)) {
            rol = "MECANICO";
        } else if ("TODOS".equalsIgnoreCase(destinatario)) {
            rol = "TODOS";
        } else {
            dni = destinatario;
            rol = usuarioRepository.findByDni(dni)
                    .map(Usuario::getRol)
                    .map(Enum::name)
                    .orElse(null);
        }

        Notificacion notificacion = Notificacion.builder()
                .dniDestinatario(dni)
                .rolDestinatario(rol)
                .titulo(titulo)
                .mensaje(mensaje)
                .tipoAlerta("INFO")
                .leida(false)
                .fechaCreacion(LocalDateTime.now())
                .build();
        notificacionRepository.save(notificacion);
        enviarPushExterno(dni, rol, titulo, mensaje, "INFO");
    }

    @Override
    @Transactional
    public void enviarNotificacionConTipo(String dniDestinatario, String rolDestinatario, String titulo, String mensaje, String tipoAlerta) {
        String tipoNormalizado = normalizarTipoAlerta(tipoAlerta);
        log.info("[ALERTA PERSISTIDA] DNI: {} | Rol: {} | Titulo: {} | Tipo: {} (BD: {})",
                dniDestinatario, rolDestinatario, titulo, tipoAlerta, tipoNormalizado);
        Notificacion notificacion = Notificacion.builder()
                .dniDestinatario(dniDestinatario)
                .rolDestinatario(rolDestinatario)
                .titulo(titulo)
                .mensaje(mensaje)
                .tipoAlerta(tipoNormalizado)
                .leida(false)
                .fechaCreacion(LocalDateTime.now())
                .build();
        notificacionRepository.save(notificacion);
        enviarPushExterno(dniDestinatario, rolDestinatario, titulo, mensaje, tipoNormalizado);
    }

    /**
     * Mapea el tipo de alerta a los valores estrictos del check constraint en PostgreSQL:
     * ('INFO', 'SOLICITUD', 'APROBACION', 'RECHAZO', 'MORA', 'EXTRAVIO', 'STOCK_MINIMO')
     */
    private String normalizarTipoAlerta(String tipoAlerta) {
        if (tipoAlerta == null || tipoAlerta.isBlank()) {
            return "INFO";
        }
        String upper = tipoAlerta.trim().toUpperCase();
        return switch (upper) {
            case "SOLICITUD", "PRIORIDAD_ALTA", "NUEVA_SOLICITUD" -> "SOLICITUD";
            case "APROBACION", "SOLICITUD_APROBADA", "SOLICITUD_APROBADA_PARCIAL", "DESPACHO_URGENTE", "ENTREGA" -> "APROBACION";
            case "RECHAZO", "SOLICITUD_RECHAZADA" -> "RECHAZO";
            case "MORA", "ALERTA_PREVENTIVA", "PREVENTIVA" -> "MORA";
            case "EXTRAVIO" -> "EXTRAVIO";
            case "STOCK_MINIMO", "STOCK_CRITICO" -> "STOCK_MINIMO";
            default -> "INFO"; // Cubre RECUPERACION_CLAVE, DESBLOQUEO, INFO, SEGURIDAD
        };
    }

    @Override
    @Transactional(readOnly = true)
    public List<NotificacionResponse> listarPorUsuario(String dni) {
        RolInfo info = resolverDestinatario(dni);
        return notificacionRepository.listarPorDestinatario(info.dni(), info.rol()).stream()
                .map(this::mapearADto)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Page<NotificacionResponse> listarPorUsuarioPaginado(String dni, Pageable pageable) {
        RolInfo info = resolverDestinatario(dni);
        return notificacionRepository.listarPorDestinatarioPaginado(info.dni(), info.rol(), pageable)
                .map(this::mapearADto);
    }

    @Override
    @Transactional(readOnly = true)
    public long contarNoLeidas(String dni) {
        RolInfo info = resolverDestinatario(dni);
        return notificacionRepository.contarNoLeidas(info.dni(), info.rol());
    }

    @Override
    @Transactional
    public MensajeGenericoResponse marcarComoLeida(Long idNotificacion) {
        Notificacion notif = notificacionRepository.findById(idNotificacion)
                .orElseThrow(() -> new RecursoNoEncontradoException("Notificacion no encontrada con ID: " + idNotificacion));
        notif.setLeida(true);
        notificacionRepository.save(notif);
        return MensajeGenericoResponse.builder()
                .exito(true)
                .mensaje("Notificacion marcada como leida")
                .dato(idNotificacion)
                .build();
    }

    @Override
    @Transactional
    public MensajeGenericoResponse marcarTodasComoLeidas(String dni) {
        RolInfo info = resolverDestinatario(dni);
        notificacionRepository.marcarTodasComoLeidas(info.dni(), info.rol());
        return MensajeGenericoResponse.builder()
                .exito(true)
                .mensaje("Todas las notificaciones fueron marcadas como leidas")
                .dato(dni)
                .build();
    }

    private RolInfo resolverDestinatario(String identificador) {
        if (identificador == null || identificador.trim().isEmpty()) {
            return new RolInfo(null, null);
        }
        String clean = identificador.trim();
        if ("ADMINISTRACION".equalsIgnoreCase(clean) || "ADMINISTRADOR".equalsIgnoreCase(clean)) {
            return new RolInfo(null, "ADMINISTRADOR");
        }
        if ("ALMACEN".equalsIgnoreCase(clean) || "ALMACENISTA".equalsIgnoreCase(clean)) {
            return new RolInfo(null, "ALMACENISTA");
        }
        if ("MECANICO".equalsIgnoreCase(clean)) {
            return new RolInfo(null, "MECANICO");
        }
        if ("TODOS".equalsIgnoreCase(clean)) {
            return new RolInfo(null, "TODOS");
        }
        String rol = usuarioRepository.findByDni(clean)
                .map(Usuario::getRol)
                .map(Enum::name)
                .orElse(null);
        return new RolInfo(clean, rol);
    }

    @Override
    @Transactional
    public void registrarFcmToken(String correo, String token) {
        if (correo == null || correo.isBlank() || token == null || token.isBlank()) {
            return;
        }
        usuarioRepository.findByCorreoCorporativo(correo.trim()).ifPresent(u -> {
            u.setFcmToken(token.trim());
            usuarioRepository.save(u);
            log.info("[FCM] Token actualizado para {}", correo);
        });
    }

    private void enviarPushExterno(String dni, String rol, String titulo, String mensaje, String tipoAlerta) {
        if (FirebaseApp.getApps().isEmpty()) {
            return;
        }
        try {
            List<Usuario> destinatarios;
            if (dni != null && !dni.isBlank()) {
                destinatarios = usuarioRepository.findByDni(dni)
                        .filter(u -> u.getFcmToken() != null && !u.getFcmToken().isBlank())
                        .map(List::of)
                        .orElse(List.of());
            } else if ("TODOS".equalsIgnoreCase(rol)) {
                destinatarios = usuarioRepository.findByFcmTokenIsNotNull();
            } else if (rol != null && !rol.isBlank()) {
                try {
                    RolUsuario rolEnum = RolUsuario.valueOf(rol.trim().toUpperCase());
                    destinatarios = usuarioRepository.findByRolAndFcmTokenIsNotNull(rolEnum);
                } catch (IllegalArgumentException e) {
                    destinatarios = List.of();
                }
            } else {
                destinatarios = List.of();
            }

            for (Usuario u : destinatarios) {
                try {
                    Message msg = Message.builder()
                            .setToken(u.getFcmToken())
                            .setNotification(Notification.builder()
                                    .setTitle(titulo)
                                    .setBody(mensaje)
                                    .build())
                            .setAndroidConfig(AndroidConfig.builder()
                                    .setPriority(AndroidConfig.Priority.HIGH)
                                    .setNotification(AndroidNotification.builder()
                                            .setChannelId("sgsra_alerts")
                                            .setSound("default")
                                            .build())
                                    .build())
                            .putData("tipoAlerta", tipoAlerta != null ? tipoAlerta : "INFO")
                            .build();
                    FirebaseMessaging.getInstance().send(msg);
                } catch (Exception ex) {
                    log.warn("[FCM] Error enviando push a DNI {}: {}", u.getDni(), ex.getMessage());
                }
            }
        } catch (Exception e) {
            log.warn("[FCM] Error general enviando push: {}", e.getMessage());
        }
    }

    private NotificacionResponse mapearADto(Notificacion n) {
        return NotificacionResponse.builder()
                .idNotificacion(n.getIdNotificacion())
                .dniDestinatario(n.getDniDestinatario())
                .rolDestinatario(n.getRolDestinatario())
                .titulo(n.getTitulo())
                .mensaje(n.getMensaje())
                .tipoAlerta(n.getTipoAlerta())
                .leida(n.getLeida())
                .fechaCreacion(n.getFechaCreacion())
                .build();
    }
}
