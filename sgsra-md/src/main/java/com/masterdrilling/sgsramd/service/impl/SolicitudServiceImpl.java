package com.masterdrilling.sgsramd.service.impl;

import com.masterdrilling.sgsramd.model.enums.PrioridadSolicitud;

import com.masterdrilling.sgsramd.DAO.*;
import com.masterdrilling.sgsramd.dto.request.AprobacionParcialRequest;
import com.masterdrilling.sgsramd.dto.request.ContactarProveedorRequest;
import com.masterdrilling.sgsramd.dto.request.DictamenRechazoRequest;
import com.masterdrilling.sgsramd.dto.request.SolicitudRepuestoRequest;
import com.masterdrilling.sgsramd.dto.response.DetalleSolicitudResponse;
import com.masterdrilling.sgsramd.dto.response.MensajeGenericoResponse;
import com.masterdrilling.sgsramd.dto.response.SolicitudResumenResponse;
import com.masterdrilling.sgsramd.exception.BadRequestException;
import com.masterdrilling.sgsramd.exception.RecursoNoEncontradoException;
import com.masterdrilling.sgsramd.model.entity.*;
import com.masterdrilling.sgsramd.model.enums.EstadoItemSolicitud;
import com.masterdrilling.sgsramd.model.enums.EstadoSolicitud;
import com.masterdrilling.sgsramd.model.enums.PrioridadSolicitud;
import com.masterdrilling.sgsramd.service.IAuditoriaService;
import com.masterdrilling.sgsramd.service.INotificacionService;
import com.masterdrilling.sgsramd.service.ISolicitudService;
import com.masterdrilling.sgsramd.service.validator.JustificacionRechazoValidator;
import com.masterdrilling.sgsramd.service.validator.ValidadorSolicitud;
import com.masterdrilling.sgsramd.util.IdGeneratorUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class SolicitudServiceImpl implements ISolicitudService {

        private final Solicitud_DAO solicitudRepository;
        private final Repuesto_DAO repuestoRepository;
        private final Maquinaria_DAO maquinariaRepository;
        private final Mecanico_DAO mecanicoRepository;
        private final Administrador_DAO administradorRepository;
        private final DictamenRechazo_DAO dictamenRepository;
        private final Usuario_DAO usuarioRepository;
        private final IAuditoriaService auditoriaService;
        private final INotificacionService notificacionService;
        private final List<ValidadorSolicitud> validadoresSolicitud;
        private final JustificacionRechazoValidator rechazoValidator;

        @Override
        @Transactional
        public MensajeGenericoResponse registrarSolicitud(String correoMecanico, SolicitudRepuestoRequest request,
                        String ipOrigen) {
                validadoresSolicitud.forEach(v -> v.validar(request));

                Usuario usuario = usuarioRepository.findByCorreoCorporativo(correoMecanico)
                                .orElseThrow(() -> new RecursoNoEncontradoException("Usuario no autenticado"));

                Mecanico mecanico = mecanicoRepository.findByDniMecanico(usuario.getDni())
                                .orElseThrow(() -> new RecursoNoEncontradoException(
                                                "Perfil de mecanico no encontrado"));

                Maquinaria maquinaria = maquinariaRepository.findById(request.getCodMaquinaria())
                                .orElseThrow(() -> new RecursoNoEncontradoException(
                                                "Maquinaria no registrada: " + request.getCodMaquinaria()));

                String anio = String.valueOf(LocalDate.now().getYear());
                String ultimoCorrelativo = solicitudRepository.findUltimoCorrelativoPorAnio(anio);
                String nuevoId = IdGeneratorUtil.generarCodigoCorrelativo("SOL", ultimoCorrelativo);

                Solicitud solicitud = Solicitud.builder()
                                .solicitudNum(nuevoId)
                                .fechaEmision(LocalDate.now())
                                .horaEmision(LocalTime.now())
                                .prioridadSolicitud(request.getPrioridad())
                                .justificacionTecnica(request.getJustificacionTecnica().trim())
                                .estadoSolicitud(EstadoSolicitud.PENDIENTE)
                                .mecanico(mecanico)
                                .maquinaria(maquinaria)
                                .detalles(new ArrayList<>())
                                .build();

                int itemIdx = 1;
                for (SolicitudRepuestoRequest.ItemRepuestoRequest itemReq : request.getItems()) {
                        Repuesto repuesto = repuestoRepository.findByCodParteAndActivoTrue(itemReq.getCodParte())
                                        .orElseThrow(() -> new RecursoNoEncontradoException(
                                                        "Repuesto inactivo o no existe: " + itemReq.getCodParte()));

                        SolicitudDetalleId detId = new SolicitudDetalleId(nuevoId, itemIdx);
                        SolicitudDetalle det = SolicitudDetalle.builder()
                                        .id(detId)
                                        .solicitud(solicitud)
                                        .repuesto(repuesto)
                                        .cantidadRepuesto(itemReq.getCantidad())
                                        .estadoItem(EstadoItemSolicitud.PENDIENTE)
                                        .build();

                        solicitud.getDetalles().add(det);
                        itemIdx++;
                }

                solicitudRepository.save(solicitud);
                auditoriaService.registrarAsiento(nuevoId, usuario.getIdUsuario(), "SOLICITUD_CREADA", ipOrigen);
                if (solicitud.getPrioridadSolicitud() == PrioridadSolicitud.ALTA) {
                        notificacionService.enviarNotificacionConTipo(null, "ADMINISTRADOR",
                                        "Solicitud de Prioridad ALTA",
                                        "La solicitud " + nuevoId + " del mecanico " + mecanico.getNombreMecanico()
                                                        + " para la maquinaria " + maquinaria.getCodMaquinaria()
                                                        + " requiere atencion inmediata",
                                        "PRIORIDAD_ALTA");
                } else {
                        // ADM-04: toda solicitud nueva llega al centro de notificaciones del
                        // Administrador
                        notificacionService.enviarNotificacionConTipo(null, "ADMINISTRADOR",
                                        "Nueva Solicitud Pendiente",
                                        "La solicitud " + nuevoId + " del mecanico " + mecanico.getNombreMecanico()
                                                        + " para la maquinaria " + maquinaria.getCodMaquinaria()
                                                        + " espera su revision",
                                        "NUEVA_SOLICITUD");
                }

                return MensajeGenericoResponse.builder()
                                .exito(true)
                                .mensaje("Solicitud " + nuevoId + " enviada con exito")
                                .dato(nuevoId)
                                .build();
        }

        @Override
        @Transactional(readOnly = true)
        public Page<SolicitudResumenResponse> listarHistorialMecanico(String correoMecanico, Pageable pageable) {
                Usuario usuario = usuarioRepository.findByCorreoCorporativo(correoMecanico)
                                .orElseThrow(() -> new RecursoNoEncontradoException("Usuario no encontrado"));

                return solicitudRepository
                                .findByMecanicoDniMecanicoOrderByFechaEmisionDescHoraEmisionDesc(usuario.getDni(),
                                                pageable)
                                .map(this::mapearAResumen);
        }

        @Override
        @Transactional(readOnly = true)
        public List<SolicitudResumenResponse> listarBandejaAdministrador(EstadoSolicitud estado) {
                if (estado != null) {
                        return solicitudRepository.findByEstadoSolicitudOrderByFechaEmisionDescHoraEmisionDesc(estado)
                                        .stream().map(this::mapearAResumen).toList();
                }
                return solicitudRepository.findAllByOrderByFechaEmisionDescHoraEmisionDesc()
                                .stream().map(this::mapearAResumen).toList();
        }

        @Override
        @Transactional(readOnly = true)
        public DetalleSolicitudResponse obtenerDetalleSolicitud(String solicitudNum) {
                Solicitud s = solicitudRepository.findById(solicitudNum)
                                .orElseThrow(() -> new RecursoNoEncontradoException(
                                                "Solicitud no encontrada: " + solicitudNum));

                List<DetalleSolicitudResponse.ItemDetalleResponse> items = s.getDetalles().stream()
                                .map(d -> DetalleSolicitudResponse.ItemDetalleResponse.builder()
                                                .item(d.getId().getItem())
                                                .codParte(d.getRepuesto().getCodParte())
                                                .nombreRepuesto(d.getRepuesto().getNombreRepuesto())
                                                .cantidadSolicitada(d.getCantidadRepuesto())
                                                .estadoItem(d.getEstadoItem())
                                                .stockActual(d.getRepuesto().getStockActual())
                                                .stockMinimo(d.getRepuesto().getStockMinimo())
                                                .imagenUrl(d.getRepuesto().getImagenUrl())
                                                .build())
                                .toList();

                DetalleSolicitudResponse.DictamenRechazoResponse rechazoDto = null;
                var optDictamen = dictamenRepository.findBySolicitudSolicitudNum(s.getSolicitudNum());
                if (optDictamen.isPresent()) {
                        DictamenRechazo d = optDictamen.get();
                        rechazoDto = DetalleSolicitudResponse.DictamenRechazoResponse.builder()
                                        .dictamenNum(d.getDictamenNum())
                                        .fechaEvaluacion(d.getFechaEvaluacion())
                                        .justificacionRechazo(d.getJustificacionRechazo())
                                        .evaluador(d.getAdministrador().getNombreAdministrador())
                                        .build();
                }

                return DetalleSolicitudResponse.builder()
                                .solicitudNum(s.getSolicitudNum())
                                .fechaEmision(s.getFechaEmision())
                                .horaEmision(s.getHoraEmision())
                                .prioridad(s.getPrioridadSolicitud())
                                .estado(s.getEstadoSolicitud())
                                .justificacionTecnica(s.getJustificacionTecnica())
                                .codMaquinaria(s.getMaquinaria().getCodMaquinaria())
                                .modeloMaquinaria(s.getMaquinaria().getModeloMaquinaria())
                                .serieMaquinaria(s.getMaquinaria().getSerieFabricante())
                                .dniMecanico(s.getMecanico().getDniMecanico())
                                .nombreMecanico(s.getMecanico().getNombreMecanico())
                                .telefonoMecanico(s.getMecanico().getTelefono())
                                .repuestos(items)
                                .rechazo(rechazoDto)
                                .build();
        }

        @Override
        @Transactional
        public MensajeGenericoResponse aprobarSolicitudTotal(String solicitudNum, String correoAdmin, String ipOrigen) {
                Solicitud s = solicitudRepository.findById(solicitudNum)
                                .orElseThrow(() -> new RecursoNoEncontradoException("Solicitud no encontrada"));

                if (s.getEstadoSolicitud() != EstadoSolicitud.PENDIENTE) {
                        throw new BadRequestException("La solicitud ya fue procesada anteriormente");
                }

                Usuario adminUsuario = usuarioRepository.findByCorreoCorporativo(correoAdmin)
                                .orElseThrow(() -> new RecursoNoEncontradoException("Usuario evaluador no registrado"));

                s.setEstadoSolicitud(EstadoSolicitud.APROBADA);
                s.getDetalles().forEach(d -> d.setEstadoItem(EstadoItemSolicitud.APROBADO));
                solicitudRepository.save(s);

                auditoriaService.registrarAsiento(s.getSolicitudNum(), adminUsuario.getIdUsuario(),
                                "SOLICITUD_APROBADA_TOTAL", ipOrigen);
                notificarAprobacion(s);

                return MensajeGenericoResponse.builder().exito(true).mensaje("Solicitud aprobada integramente")
                                .dato(s.getSolicitudNum()).build();
        }

        @Override
        @Transactional
        public MensajeGenericoResponse rechazarSolicitudTotal(String solicitudNum, String correoAdmin,
                        DictamenRechazoRequest request, String ipOrigen) {
                rechazoValidator.validarMotivoRechazo(request.getJustificacionRechazo());

                Solicitud s = solicitudRepository.findById(solicitudNum)
                                .orElseThrow(() -> new RecursoNoEncontradoException("Solicitud no encontrada"));

                Usuario usuario = usuarioRepository.findByCorreoCorporativo(correoAdmin)
                                .orElseThrow(() -> new RecursoNoEncontradoException("Administrador no encontrado"));

                Administrador admin = administradorRepository.findByDniAdministrador(usuario.getDni())
                                .orElseThrow(() -> new RecursoNoEncontradoException("Ficha administrativa no existe"));

                s.setEstadoSolicitud(EstadoSolicitud.RECHAZADA);
                s.getDetalles().forEach(d -> d.setEstadoItem(EstadoItemSolicitud.RECHAZADO));
                solicitudRepository.save(s);

                String dictamenId = "DIC-" + s.getSolicitudNum();
                DictamenRechazo dictamen = DictamenRechazo.builder()
                                .dictamenNum(dictamenId)
                                .solicitud(s)
                                .fechaEvaluacion(LocalDate.now())
                                .justificacionRechazo(request.getJustificacionRechazo().trim())
                                .administrador(admin)
                                .detallesRechazo(new ArrayList<>())
                                .build();

                int itemIdx = 1;
                for (SolicitudDetalle det : s.getDetalles()) {
                        DetalleRechazo dr = DetalleRechazo.builder()
                                        .id(new DetalleRechazoId(dictamenId, itemIdx++))
                                        .dictamenRechazo(dictamen)
                                        .repuesto(det.getRepuesto())
                                        .cantidadRechazada(det.getCantidadRepuesto())
                                        .motivoEspecificoItem(request.getJustificacionRechazo().trim())
                                        .build();
                        dictamen.getDetallesRechazo().add(dr);
                }

                dictamenRepository.save(dictamen);
                auditoriaService.registrarAsiento(s.getSolicitudNum(), usuario.getIdUsuario(),
                                "SOLICITUD_RECHAZADA_TOTAL", ipOrigen);
                notificacionService.enviarNotificacion(s.getMecanico().getDniMecanico(), "Solicitud Rechazada",
                                "La orden " + s.getSolicitudNum()
                                                + " fue denegada. Motivo: " + request.getJustificacionRechazo().trim());

                return MensajeGenericoResponse.builder().exito(true).mensaje("Solicitud rechazada formalmente")
                                .dato(s.getSolicitudNum()).build();
        }

        @Override
        @Transactional
        public MensajeGenericoResponse aprobarSolicitudParcial(String solicitudNum, String correoAdmin,
                        AprobacionParcialRequest request, String ipOrigen) {
                Solicitud s = solicitudRepository.findById(solicitudNum)
                                .orElseThrow(() -> new RecursoNoEncontradoException("Solicitud no encontrada"));

                Usuario adminUsuario = usuarioRepository.findByCorreoCorporativo(correoAdmin)
                                .orElseThrow(() -> new RecursoNoEncontradoException("Usuario evaluador no registrado"));

                boolean existenAprobados = false;
                boolean existenRechazados = false;

                for (AprobacionParcialRequest.ItemAprobacionParcialRequest itemReq : request.getItems()) {
                        SolicitudDetalle det = s.getDetalles().stream()
                                        .filter(d -> d.getId().getItem().equals(itemReq.getItem()))
                                        .findFirst()
                                        .orElseThrow(() -> new BadRequestException(
                                                        "Item no coincide con la orden: " + itemReq.getItem()));

                        if (Boolean.TRUE.equals(itemReq.getAprobado())) {
                                det.setEstadoItem(EstadoItemSolicitud.APROBADO);
                                existenAprobados = true;
                        } else {
                                det.setEstadoItem(EstadoItemSolicitud.RECHAZADO);
                                existenRechazados = true;
                                if (itemReq.getMotivoRechazoItem() == null
                                                || itemReq.getMotivoRechazoItem().isBlank()) {
                                        throw new BadRequestException(
                                                        "Debe ingresar la causa tecnica para el componente rechazado item "
                                                                        + itemReq.getItem());
                                }
                        }
                }

                if (existenAprobados && existenRechazados) {
                        s.setEstadoSolicitud(EstadoSolicitud.APROBADA_PARCIAL);
                } else if (existenAprobados) {
                        s.setEstadoSolicitud(EstadoSolicitud.APROBADA);
                } else {
                        s.setEstadoSolicitud(EstadoSolicitud.RECHAZADA);
                }

                solicitudRepository.save(s);
                auditoriaService.registrarAsiento(s.getSolicitudNum(), adminUsuario.getIdUsuario(),
                                "SOLICITUD_APROBADA_PARCIAL", ipOrigen);
                if (s.getEstadoSolicitud() != EstadoSolicitud.RECHAZADA) {
                        notificarAprobacion(s);
                }

                return MensajeGenericoResponse.builder().exito(true).mensaje("Dictamen parcial aplicado")
                                .dato(s.getSolicitudNum()).build();
        }

        @Override
        @Transactional
        public MensajeGenericoResponse marcarOrdenContactada(String solicitudNum, String correoAdmin,
                        ContactarProveedorRequest request, String ipOrigen) {
                Solicitud s = solicitudRepository.findById(solicitudNum)
                                .orElseThrow(() -> new RecursoNoEncontradoException("Solicitud no encontrada"));

                if (s.getEstadoSolicitud() != EstadoSolicitud.APROBADA
                                && s.getEstadoSolicitud() != EstadoSolicitud.APROBADA_PARCIAL) {
                        throw new BadRequestException("Solo se pueden contactar ordenes aprobadas previamente");
                }

                Usuario adminUsuario = usuarioRepository.findByCorreoCorporativo(correoAdmin)
                                .orElseThrow(() -> new RecursoNoEncontradoException("Usuario no registrado"));

                s.setEstadoSolicitud(EstadoSolicitud.ORDEN_CONTACTADA);
                solicitudRepository.save(s);
                auditoriaService.registrarAsiento(s.getSolicitudNum(), adminUsuario.getIdUsuario(),
                                "ORDEN_CONTACTADA_PROVEEDOR", ipOrigen);

                return MensajeGenericoResponse.builder().exito(true).mensaje("Orden marcada como contactada")
                                .dato(s.getSolicitudNum()).build();
        }

        @Override
        @Transactional
        public MensajeGenericoResponse despacharEntregaRepuestos(String solicitudNum, String correoAlmacenista,
                        String ipOrigen) {
                Solicitud s = solicitudRepository.findById(solicitudNum)
                                .orElseThrow(() -> new RecursoNoEncontradoException("Solicitud no encontrada"));

                if (s.getEstadoSolicitud() != EstadoSolicitud.APROBADA
                                && s.getEstadoSolicitud() != EstadoSolicitud.APROBADA_PARCIAL) {
                        throw new BadRequestException(
                                        "Solo se pueden despachar solicitudes en estado APROBADA o APROBADA_PARCIAL");
                }

                Usuario almacUsuario = usuarioRepository.findByCorreoCorporativo(correoAlmacenista)
                                .orElseThrow(() -> new RecursoNoEncontradoException("Almacenista no registrado"));

                // Descontar inventario fisico para cada repuesto aprobado (misma transaccion:
                // todo o nada)
                StringBuilder resumenStock = new StringBuilder();
                List<String> bajoMinimo = new ArrayList<>();
                int itemsDescontados = 0;
                for (SolicitudDetalle det : s.getDetalles()) {
                        if (det.getEstadoItem() == EstadoItemSolicitud.APROBADO) {
                                Repuesto rep = repuestoRepository.findById(det.getRepuesto().getCodParte())
                                                .orElseThrow(() -> new RecursoNoEncontradoException(
                                                                "Repuesto no encontrado: "
                                                                                + det.getRepuesto().getCodParte()));
                                if (rep.getStockActual() < det.getCantidadRepuesto()) {
                                        throw new BadRequestException(
                                                        "Stock insuficiente para el repuesto: " + rep.getCodParte() +
                                                                        ". Disponible: " + rep.getStockActual()
                                                                        + ", Solicitado: " + det.getCantidadRepuesto());
                                }
                                int stockAnterior = rep.getStockActual();
                                rep.setStockActual(stockAnterior - det.getCantidadRepuesto());
                                repuestoRepository.saveAndFlush(rep);
                                itemsDescontados++;
                                resumenStock.append(String.format(" [%s: %d -> %d]", rep.getCodParte(), stockAnterior,
                                                rep.getStockActual()));
                                if (rep.getStockMinimo() != null && rep.getStockActual() <= rep.getStockMinimo()) {
                                        bajoMinimo.add(rep.getNombreRepuesto() + " (" + rep.getCodParte() + "): quedan "
                                                        + rep.getStockActual());
                                }
                        }
                }

                if (itemsDescontados == 0) {
                        throw new BadRequestException("La solicitud no tiene items aprobados para despachar");
                }

                s.setEstadoSolicitud(EstadoSolicitud.ENTREGADA);
                solicitudRepository.save(s);

                auditoriaService.registrarAsiento(s.getSolicitudNum(), almacUsuario.getIdUsuario(),
                                "ENTREGA_DESPACHO_REPUESTOS", ipOrigen);

                // ALM-01: el mecanico sabe que sus repuestos ya fueron entregados
                notificacionService.enviarNotificacionConTipo(s.getMecanico().getDniMecanico(), null,
                                "Repuestos Entregados",
                                "Los repuestos de la solicitud " + s.getSolicitudNum()
                                                + " fueron despachados por almacen.",
                                "APROBACION");
                // Alerta de reposicion si algun repuesto quedo en o bajo su stock minimo
                if (!bajoMinimo.isEmpty()) {
                        String detalle = "Tras despachar " + s.getSolicitudNum() + " quedaron con stock bajo: "
                                        + String.join("; ", bajoMinimo);
                        notificacionService.enviarNotificacionConTipo(null, "ADMINISTRADOR", "Stock Bajo", detalle,
                                        "STOCK_MINIMO");
                        notificacionService.enviarNotificacionConTipo(null, "ALMACENISTA", "Stock Bajo", detalle,
                                        "STOCK_MINIMO");
                }

                return MensajeGenericoResponse.builder()
                                .exito(true)
                                .mensaje("Repuestos despachados y stock actualizado exitosamente." + resumenStock)
                                .dato(s.getSolicitudNum())
                                .build();
        }

        // Matriz 6.2 y 6.3: el mecanico recibe toda aprobacion (total o parcial) y el
        // almacenista
        // TODA aprobacion (ALTA como urgente; MEDIA/BAJA como despacho pendiente)
        // [H-ALM-02]
        private void notificarAprobacion(Solicitud s) {
                boolean parcial = s.getEstadoSolicitud() == EstadoSolicitud.APROBADA_PARCIAL;
                notificacionService.enviarNotificacionConTipo(s.getMecanico().getDniMecanico(), null,
                                parcial ? "Solicitud Aprobada Parcialmente" : "Solicitud Aprobada",
                                "La solicitud " + s.getSolicitudNum()
                                                + (parcial ? " fue aprobada parcialmente" : " fue aprobada")
                                                + ". Puede retirar los repuestos aprobados en el panol.",
                                "SOLICITUD_APROBADA");
                // [H-ALM-02] El almacenista recibe aviso de TODA solicitud aprobada (antes solo
                // prioridad ALTA)
                if (s.getPrioridadSolicitud() == PrioridadSolicitud.ALTA) {
                        notificacionService.enviarNotificacionConTipo(null, "ALMACENISTA",
                                        "Despacho Urgente - Prioridad ALTA",
                                        "La solicitud " + s.getSolicitudNum() + " de "
                                                        + s.getMecanico().getNombreMecanico()
                                                        + " (prioridad ALTA) fue aprobada. Prepare el despacho fisico.",
                                        "PRIORIDAD_ALTA");
                } else {
                        notificacionService.enviarNotificacionConTipo(null, "ALMACENISTA",
                                        parcial ? "Despacho Pendiente - Aprobacion Parcial" : "Despacho Pendiente",
                                        "La solicitud " + s.getSolicitudNum() + " de "
                                                        + s.getMecanico().getNombreMecanico()
                                                        + " (prioridad " + s.getPrioridadSolicitud() + ")"
                                                        + (parcial ? " fue aprobada parcialmente" : " fue aprobada")
                                                        + ". Prepare el despacho de los repuestos.",
                                        "SOLICITUD_APROBADA");
                }
        }

        private SolicitudResumenResponse mapearAResumen(Solicitud s) {
                return SolicitudResumenResponse.builder()
                                .solicitudNum(s.getSolicitudNum())
                                .fechaEmision(s.getFechaEmision())
                                .horaEmision(s.getHoraEmision())
                                .prioridad(s.getPrioridadSolicitud())
                                .estado(s.getEstadoSolicitud())
                                .codMaquinaria(s.getMaquinaria().getCodMaquinaria())
                                .modeloMaquinaria(s.getMaquinaria().getModeloMaquinaria())
                                .nombreMecanico(s.getMecanico().getNombreMecanico())
                                .totalComponentes(s.getDetalles().size())
                                .build();
        }
}