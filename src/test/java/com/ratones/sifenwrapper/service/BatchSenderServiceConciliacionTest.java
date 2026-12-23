package com.ratones.sifenwrapper.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ratones.sifenwrapper.config.BatchProperties;
import com.ratones.sifenwrapper.entity.ElectronicDocument;
import com.ratones.sifenwrapper.repository.ElectronicDocumentRepository;
import com.roshka.sifen.core.SifenConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BatchSenderServiceConciliacionTest {

    private ElectronicDocumentRepository repo;
    private SifenConfigFactory configFactory;
    private CdcConciliador conciliador;
    private InvoiceService invoiceService;
    private InvoiceEmailService emailService;
    private BatchSenderService service;
    private final SifenConfig config = new SifenConfig();

    @BeforeEach
    void setUp() throws Exception {
        repo = mock(ElectronicDocumentRepository.class);
        configFactory = mock(SifenConfigFactory.class);
        conciliador = mock(CdcConciliador.class);
        invoiceService = mock(InvoiceService.class);
        emailService = mock(InvoiceEmailService.class);
        when(configFactory.getConfigForCompany(34L)).thenReturn(config);
        when(emailService.sendApprovedEmail(any()))
                .thenReturn(InvoiceEmailService.EmailDispatchResult.notSent("test"));
        service = new BatchSenderService(repo, configFactory, new BatchProperties(), new ObjectMapper(),
                conciliador, invoiceService, emailService);
    }

    @Test
    void envioInciertoQueSifenYaTieneQuedaAprobadoYNoSeReenvia() {
        ElectronicDocument doc = incierto("CDC-APROBADO");
        when(repo.findByEstadoAndUpdatedAtBefore(eq(BatchSenderService.ENVIO_INCIERTO), any()))
                .thenReturn(List.of(doc));
        when(conciliador.consultar(config, "CDC-APROBADO")).thenReturn(CdcConciliador.Resultado.APROBADO);

        service.conciliarEnviosInciertos();

        verify(invoiceService).registrarResultadoSifen(eq(doc), eq("APROBADO"), anyList(), eq("consultaDE"));
        verify(emailService).sendApprovedEmail(doc);
        assertThat(doc.getEstado()).isNotEqualTo("PREPARADO");
    }

    @Test
    void envioInciertoQueNoExisteVuelveAPreparado() {
        ElectronicDocument doc = incierto("CDC-NO-EXISTE");
        when(repo.findByEstadoAndUpdatedAtBefore(eq(BatchSenderService.ENVIO_INCIERTO), any()))
                .thenReturn(List.of(doc));
        when(conciliador.consultar(config, "CDC-NO-EXISTE")).thenReturn(CdcConciliador.Resultado.NO_EXISTE);

        service.conciliarEnviosInciertos();

        assertThat(doc.getEstado()).isEqualTo("PREPARADO");
        verify(repo).save(doc);
    }

    @Test
    void consultaSinResultadoDejaElDocumentoComoEstaba() {
        ElectronicDocument doc = incierto("CDC-DUDA");
        when(repo.findByEstadoAndUpdatedAtBefore(eq(BatchSenderService.ENVIO_INCIERTO), any()))
                .thenReturn(List.of(doc));
        when(conciliador.consultar(config, "CDC-DUDA")).thenReturn(CdcConciliador.Resultado.DESCONOCIDO);

        service.conciliarEnviosInciertos();

        assertThat(doc.getEstado()).isEqualTo(BatchSenderService.ENVIO_INCIERTO);
        verify(repo, never()).save(any());
        verify(invoiceService, never()).registrarResultadoSifen(any(), anyString(), anyList(), anyString());
    }

    /** Los valores tienen que entrar en las columnas: si no, el save falla y el DE se reenvía a ciegas. */
    @Test
    void marcarEnvioInciertoGuardaValoresQueEntranEnLasColumnas() throws Exception {
        ElectronicDocument doc = incierto("CDC-TIMEOUT");
        doc.setEstado("PREPARADO");

        service.marcarEnvioIncierto(List.of(doc), "Read timed out.");

        assertThat(doc.getEstado()).isEqualTo(BatchSenderService.ENVIO_INCIERTO);
        assertThat(doc.getEstado().length()).isLessThanOrEqualTo(largo("estado"));
        assertThat(doc.getSifenCodigo() == null ? 0 : doc.getSifenCodigo().length())
                .isLessThanOrEqualTo(largo("sifenCodigo"));
        verify(repo).save(doc);
    }

    private static int largo(String campo) throws Exception {
        return ElectronicDocument.class.getDeclaredField(campo)
                .getAnnotation(jakarta.persistence.Column.class).length();
    }

    private static ElectronicDocument incierto(String cdc) {
        ElectronicDocument d = new ElectronicDocument();
        d.setCompanyId(34L);
        d.setCdc(cdc);
        d.setEstado(BatchSenderService.ENVIO_INCIERTO);
        return d;
    }
}
