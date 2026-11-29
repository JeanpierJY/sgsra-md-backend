package com.masterdrilling.sgsramd.controller;

import com.masterdrilling.sgsramd.DAO.Maquinaria_DAO;
import com.masterdrilling.sgsramd.exception.BadRequestException;
import com.masterdrilling.sgsramd.exception.RecursoNoEncontradoException;
import com.masterdrilling.sgsramd.model.entity.Maquinaria;
import com.masterdrilling.sgsramd.model.enums.EstadoMaquinaria;
import com.masterdrilling.sgsramd.service.ILocalStorageService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// MEC-05 / RF15 / ADM: consulta y gestion de la flota de maquinarias
@RestController
@RequestMapping("/api/v1/maquinarias")
@RequiredArgsConstructor
public class MaquinariaController {

    private final Maquinaria_DAO maquinariaRepository;
    private final ILocalStorageService localStorageService;

    @GetMapping
    public ResponseEntity<List<Map<String, Object>>> buscar(
            @RequestParam(value = "termino", required = false) String termino) {
        List<Maquinaria> lista = (termino == null || termino.isBlank())
                ? maquinariaRepository.findAll()
                : maquinariaRepository.buscarPredictivo(termino.trim());
        // Operativas primero; luego por codigo
        return ResponseEntity.ok(lista.stream()
                .sorted(Comparator
                        .comparing(
                                (Maquinaria m) -> m.getEstadoOperativo() == null ? 9 : m.getEstadoOperativo().ordinal())
                        .thenComparing(Maquinaria::getCodMaquinaria))
                .limit(200)
                .map(this::aMapa)
                .toList());
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> crear(@RequestBody Map<String, Object> body) {
        String cod = body.get("codMaquinaria") == null ? "" : body.get("codMaquinaria").toString().trim().toUpperCase();
        String modelo = body.get("modeloMaquinaria") == null ? "" : body.get("modeloMaquinaria").toString().trim();
        String serie = body.get("serieFabricante") == null ? null : body.get("serieFabricante").toString().trim();
        if (cod.isEmpty() || modelo.isEmpty()) {
            throw new BadRequestException("El codigo y el modelo de la maquinaria son obligatorios");
        }
        if (maquinariaRepository.existsById(cod)) {
            throw new BadRequestException("Ya existe una maquinaria con el codigo " + cod);
        }
        EstadoMaquinaria estado = parsearEstado(body.get("estadoOperativo"), EstadoMaquinaria.OPERATIVA);
        Maquinaria guardada = maquinariaRepository.save(Maquinaria.builder()
                .codMaquinaria(cod)
                .modeloMaquinaria(modelo)
                .serieFabricante(serie != null && serie.isEmpty() ? null : serie)
                .estadoOperativo(estado)
                .build());
        return ResponseEntity.status(HttpStatus.CREATED).body(aMapa(guardada));
    }

    @PutMapping("/{codMaquinaria}")
    public ResponseEntity<Map<String, Object>> actualizar(
            @PathVariable("codMaquinaria") String codMaquinaria,
            @RequestBody Map<String, Object> body) {
        Maquinaria m = maquinariaRepository.findById(codMaquinaria.trim().toUpperCase())
                .orElseThrow(() -> new RecursoNoEncontradoException("Maquinaria no encontrada: " + codMaquinaria));
        if (body.get("modeloMaquinaria") != null) {
            String modelo = body.get("modeloMaquinaria").toString().trim();
            if (modelo.isEmpty())
                throw new BadRequestException("El modelo de la maquinaria es obligatorio");
            m.setModeloMaquinaria(modelo);
        }
        if (body.containsKey("serieFabricante")) {
            String serie = body.get("serieFabricante") == null ? null : body.get("serieFabricante").toString().trim();
            m.setSerieFabricante(serie != null && serie.isEmpty() ? null : serie);
        }
        if (body.get("estadoOperativo") != null) {
            m.setEstadoOperativo(parsearEstado(body.get("estadoOperativo"), m.getEstadoOperativo()));
        }
        return ResponseEntity.ok(aMapa(maquinariaRepository.save(m)));
    }

    @PutMapping("/{codMaquinaria}/estado")
    public ResponseEntity<Map<String, Object>> cambiarEstado(
            @PathVariable("codMaquinaria") String codMaquinaria,
            @RequestParam("estado") String estado) {
        Maquinaria m = maquinariaRepository.findById(codMaquinaria.trim().toUpperCase())
                .orElseThrow(() -> new RecursoNoEncontradoException("Maquinaria no encontrada: " + codMaquinaria));
        m.setEstadoOperativo(parsearEstado(estado, m.getEstadoOperativo()));
        return ResponseEntity.ok(aMapa(maquinariaRepository.save(m)));
    }

    @PostMapping(value = "/{codMaquinaria}/imagen", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Map<String, Object>> subirImagen(
            @PathVariable("codMaquinaria") String codMaquinaria,
            @RequestParam("imagen") MultipartFile imagen) {
        Maquinaria m = maquinariaRepository.findById(codMaquinaria.trim().toUpperCase())
                .orElseThrow(() -> new RecursoNoEncontradoException("Maquinaria no encontrada: " + codMaquinaria));
        String url = localStorageService.guardarArchivo(imagen, "maquinarias");
        m.setImagenUrl(url);
        return ResponseEntity.ok(aMapa(maquinariaRepository.save(m)));
    }

    private EstadoMaquinaria parsearEstado(Object raw, EstadoMaquinaria defecto) {
        if (raw == null || raw.toString().isBlank())
            return defecto;
        try {
            return EstadoMaquinaria.valueOf(raw.toString().trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Estado operativo invalido: " + raw);
        }
    }

    private Map<String, Object> aMapa(Maquinaria m) {
        Map<String, Object> fila = new LinkedHashMap<>();
        fila.put("codMaquinaria", m.getCodMaquinaria());
        fila.put("modeloMaquinaria", m.getModeloMaquinaria());
        fila.put("serieFabricante", m.getSerieFabricante());
        fila.put("estadoOperativo", m.getEstadoOperativo() == null ? null : m.getEstadoOperativo().name());
        fila.put("imagenUrl", m.getImagenUrl());
        return fila;
    }
}
