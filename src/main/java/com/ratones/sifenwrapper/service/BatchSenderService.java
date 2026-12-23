package com.ratones.sifenwrapper.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ratones.sifenwrapper.config.BatchProperties;
import com.ratones.sifenwrapper.dto.request.EmitirFacturaRequest;
import com.ratones.sifenwrapper.dto.response.MensajeSifenDTO;
import com.ratones.sifenwrapper.entity.ElectronicDocument;
import com.ratones.sifenwrapper.mapper.SifenMapper;
import com.ratones.sifenwrapper.repository.ElectronicDocumentRepository;
import com.roshka.sifen.Sifen;
import com.roshka.sifen.core.SifenConfig;
import com.roshka.sifen.core.beans.DocumentoElectronico;
import com.roshka.sifen.core.beans.response.RespuestaRecepcionLoteDE;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Scheduler que toma DEs con estado PREPARADO, los agrupa por empresa y tipo de documento,
 * y los envía a SIFEN en lotes de hasta 50 (según buenas prácticas SIFEN).
 *
 * Envío incierto: si recepcionLoteDE termina en timeout o en una respuesta no SOAP,
 * SIFEN pudo haber recibido el lote igual (pasó el 19/12/2026: las facturas se aprobaron
 * en el envío "fallido" y el reenvío ciego volvió con 1002 "duplicado"). Esos DE pasan a
 * ENVIO_INCIERTO y no se reenvían hasta que consultaDE confirme que no existen.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BatchSenderService {

    public static final String ENVIO_INCIERTO = "ENVIO_INCIERTO";

    private final ElectronicDocumentRepository documentRepository;
    private final SifenConfigFactory sifenConfigFactory;
    private final BatchProperties batchProperties;
    private final ObjectMapper objectMapper;
    private final CdcConciliador cdcConciliador;
    private final InvoiceService invoiceService;
    private final InvoiceEmailService invoiceEmailService;

    @Scheduled(fixedDelayString = "${sifen.batch.send-interval:60000}")
    public void enviarLotesPendientes() {
        if (!batchProperties.isEnabled()) return;

        // Primero resolver los envíos inciertos: un DE que SIFEN ya aprobó no debe
        // volver a la cola (el reenvío daría 1002 y lo dejaría RECHAZADO).
        try {
            conciliarEnviosInciertos();
        } catch (Exception e) {
            log.error("[BATCH-SEND] Error conciliando envíos inciertos: {}", e.getMessage(), e);
        }

        List<Long> companyIds = documentRepository.findDistinctCompanyIdsByEstado("PREPARADO");
        if (companyIds.isEmpty()) return;

        log.info("[BATCH-SEND] Empresas con DEs pendientes: {}", companyIds.size());

        for (Long companyId : companyIds) {
            try {
                enviarLotesDeEmpresa(companyId);
            } catch (Exception e) {
                log.error("[BATCH-SEND] Error procesando empresa {}: {}", companyId, e.getMessage(), e);
            }
        }
    }

    private void enviarLotesDeEmpresa(Long companyId) {
        List<Short> tipos = documentRepository.findDistinctTipoDocumentoByCompanyIdAndEstado(
                companyId, "PREPARADO");

        for (Short tipo : tipos) {
            List<ElectronicDocument> docs = documentRepository
                    .findByCompanyIdAndEstadoAndTipoDocumento(companyId, "PREPARADO", tipo);

            if (docs.isEmpty()) continue;

            // Partir en sublotes de máx maxPerLote
            int maxPerLote = batchProperties.getMaxPerLote();
            for (int i = 0; i < docs.size(); i += maxPerLote) {
                List<ElectronicDocument> sublote = docs.subList(i, Math.min(i + maxPerLote, docs.size()));
                enviarSublote(companyId, sublote);
            }
        }
    }

    @Transactional
    void enviarSublote(Long companyId, List<ElectronicDocument> docs) {
        // Se declaran fuera del try para que el catch sepa si el lote llegó a salir.
        List<ElectronicDocument> docsValidos = new ArrayList<>();
        boolean loteTransmitido = false;
        try {
            log.info("[BATCH-SEND] Enviando lote: empresa={}, cantidad={}, tipo={}",
                    companyId, docs.size(), docs.get(0).getTipoDocumento());

            SifenConfig config = sifenConfigFactory.getConfigForCompany(companyId);

            // Re-crear DocumentoElectronico desde los request almacenados
            List<DocumentoElectronico> documentos = new ArrayList<>();

            for (ElectronicDocument doc : docs) {
                try {
                    EmitirFacturaRequest request = objectMapper.readValue(
                            doc.getRequestData(), EmitirFacturaRequest.class);
                    DocumentoElectronico de = SifenMapper.toDocumentoElectronico(request);

                    // Verificar que el CDC recalculado coincida con el persistido.
                    // Un reenvío (o cualquier reconstrucción) nunca puede alterar el CDC
                    // original: es requisito legal para la reutilización del CDC ante SIFEN.
                    String cdcRecalculado = de.obtenerCDC();
                    if (!doc.getCdc().equals(cdcRecalculado)) {
                        log.error("[BATCH-SEND] CDC recalculado no coincide con el original. "
                                        + "Original={}, recalculado={}. Documento marcado como ERROR.",
                                doc.getCdc(), cdcRecalculado);
                        doc.setEstado("ERROR");
                        // Sentinel no numérico (nunca colisiona con un código SIFEN real): el
                        // clasificador lo trata como REQUIERE_CORRECCION — no es reenviable en
                        // blanco, requiere corregir el requestData con el payload correcto.
                        doc.setSifenCodigo("CDC_MISMATCH");
                        doc.setSifenMensaje("El CDC recalculado (" + cdcRecalculado
                                + ") no coincide con el original (" + doc.getCdc()
                                + "). Verifique que los datos del documento no hayan cambiado.");
                        documentRepository.save(doc);
                        continue;
                    }

                    documentos.add(de);
                    docsValidos.add(doc);
                } catch (Exception e) {
                    log.error("[BATCH-SEND] Error reconstruyendo DE CDC={}: {}",
                            doc.getCdc(), e.getMessage());
                    doc.setEstado("ERROR");
                    doc.setSifenCodigo("ERROR_RECONSTRUCCION");
                    doc.setSifenMensaje("Error al reconstruir DE: " + e.getMessage());
                    documentRepository.save(doc);
                }
            }

            if (documentos.isEmpty()) return;

            final List<DocumentoElectronico> docsFinal = documentos;
            loteTransmitido = true;
            RespuestaRecepcionLoteDE respuesta = sifenConfigFactory.withSifenConfig(config,
                    () -> Sifen.recepcionLoteDE(docsFinal));

            if (respuesta == null) {
                log.error("[BATCH-SEND] Respuesta nula de SIFEN para lote empresa={}", companyId);
                marcarEnvioIncierto(docsValidos, "Respuesta nula de SIFEN al enviar el lote.");
                return;
            }

            String codRes = respuesta.getdCodRes();
            String nroLote = respuesta.getdProtConsLote();
            LocalDateTime ahora = LocalDateTime.now();

            if (codRes == null) {
                // SIFEN respondió algo que no es SOAP (ej. página HTML del balanceador). No es
                // un rechazo, pero tampoco prueba que el lote no se haya procesado: queda en
                // ENVIO_INCIERTO hasta que consultaDE diga si el DE existe.
                log.error("[BATCH-SEND] Respuesta sin código de SIFEN para lote empresa={} "
                        + "(probable HTML en lugar de SOAP). {} DEs quedan en {}.",
                        companyId, docsValidos.size(), ENVIO_INCIERTO);
                marcarEnvioIncierto(docsValidos,
                        "SIFEN respondió sin código (probable HTML) al enviar el lote.");
                return;
            }

            if ("0300".equals(codRes)) {
                // Lote recibido con éxito
                log.info("[BATCH-SEND] Lote recibido OK: nroLote={}, DEs={}", nroLote, docsValidos.size());
                for (ElectronicDocument doc : docsValidos) {
                    doc.setEstado("ENVIADO");
                    doc.setNroLote(nroLote);
                    doc.setSentAt(ahora);
                    doc.setSifenCodigo(codRes);
                    doc.setSifenMensaje(respuesta.getdMsgRes());
                    documentRepository.save(doc);
                }
            } else {
                // Lote rechazado (0301) u otro error. Un 0301 "Se rechazaron todos los DE del
                // lote" puede deberse a que los DE ya estaban aprobados por un envío anterior
                // cuyo resultado no conocimos: antes de marcar ERROR se consulta cada CDC.
                log.warn("[BATCH-SEND] Lote rechazado: código={}, mensaje={}", codRes, respuesta.getdMsgRes());
                for (ElectronicDocument doc : docsValidos) {
                    if (cdcConciliador.consultar(config, doc.getCdc()) == CdcConciliador.Resultado.APROBADO) {
                        aprobarPorConsulta(doc, "lote rechazado " + codRes);
                        continue;
                    }
                    doc.setEstado("ERROR");
                    doc.setSifenCodigo(codRes);
                    doc.setSifenMensaje(respuesta.getdMsgRes());
                    documentRepository.save(doc);
                }
            }

        } catch (Exception e) {
            log.error("[BATCH-SEND] Error enviando lote empresa={}: {}", companyId, e.getMessage(), e);
            if (loteTransmitido) {
                // Timeout de lectura u otro error después de transmitir: SIFEN pudo haber
                // recibido el lote. No se reenvía a ciegas.
                marcarEnvioIncierto(docsValidos, "Error al enviar el lote: " + e.getMessage());
            }
            // Si el error fue antes de transmitir, los documentos quedan en PREPARADO.
        }
    }

    void marcarEnvioIncierto(List<ElectronicDocument> docs, String motivo) {
        for (ElectronicDocument doc : docs) {
            doc.setEstado(ENVIO_INCIERTO);
            // SIFEN no dio ningún código (y sifen_codigo admite 10 caracteres).
            doc.setSifenCodigo(null);
            doc.setSifenMensaje(motivo + " Se verificará con consultaDE antes de reenviar.");
            documentRepository.save(doc);
        }
    }

    /**
     * Revisa los DE en ENVIO_INCIERTO con al menos {@code uncertainRecheckSeconds} de
     * antigüedad: si SIFEN ya los tiene (consultaDE 0422) pasan a APROBADO; si no
     * existen (0420) vuelven a PREPARADO para reenviarse; si la consulta falla quedan
     * como están hasta el próximo ciclo.
     */
    void conciliarEnviosInciertos() {
        LocalDateTime cutoff = LocalDateTime.now().minusSeconds(batchProperties.getUncertainRecheckSeconds());
        List<ElectronicDocument> inciertos = documentRepository.findByEstadoAndUpdatedAtBefore(ENVIO_INCIERTO, cutoff);
        if (inciertos.isEmpty()) return;

        log.info("[BATCH-SEND] DEs con envío incierto a verificar: {}", inciertos.size());

        Map<Long, List<ElectronicDocument>> porEmpresa = inciertos.stream()
                .collect(Collectors.groupingBy(ElectronicDocument::getCompanyId));

        for (Map.Entry<Long, List<ElectronicDocument>> entry : porEmpresa.entrySet()) {
            SifenConfig config;
            try {
                config = sifenConfigFactory.getConfigForCompany(entry.getKey());
            } catch (Exception e) {
                log.error("[BATCH-SEND] Sin configuración SIFEN para empresa {}: {}", entry.getKey(), e.getMessage());
                continue;
            }
            for (ElectronicDocument doc : entry.getValue()) {
                switch (cdcConciliador.consultar(config, doc.getCdc())) {
                    case APROBADO -> aprobarPorConsulta(doc, "envío incierto");
                    case NO_EXISTE -> {
                        log.info("[BATCH-SEND] CDC {} no existe en SIFEN: vuelve a PREPARADO para reenviarse", doc.getCdc());
                        doc.setEstado("PREPARADO");
                        documentRepository.save(doc);
                    }
                    case DESCONOCIDO -> log.info("[BATCH-SEND] CDC {} sigue con envío incierto (consulta sin resultado)", doc.getCdc());
                }
            }
        }
    }

    private void aprobarPorConsulta(ElectronicDocument doc, String contexto) {
        String estadoAnterior = doc.getEstado();
        invoiceService.registrarResultadoSifen(doc, "APROBADO", List.of(MensajeSifenDTO.builder()
                .codigo(CdcConciliador.COD_CDC_ENCONTRADO)
                .descripcion("CDC encontrado (aprobado en un envío anterior; conciliado por consultaDE tras "
                        + contexto + ")")
                .build()), "consultaDE");
        doc.setProcessedAt(LocalDateTime.now());
        documentRepository.save(doc);
        log.info("[STATUS-UPDATE] CDC: {} — {} → APROBADO (conciliado por consultaDE tras {})",
                doc.getCdc(), estadoAnterior, contexto);

        InvoiceEmailService.EmailDispatchResult emailResult = invoiceEmailService.sendApprovedEmail(doc);
        if (!emailResult.sent()) {
            log.warn("[EMAIL] No se envió correo para CDC {}: {}", doc.getCdc(), emailResult.reason());
        }
    }
}
