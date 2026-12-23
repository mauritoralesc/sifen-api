package com.ratones.sifenwrapper.service;

import com.ratones.sifenwrapper.entity.ElectronicDocument;
import org.junit.jupiter.api.Test;

import static com.ratones.sifenwrapper.service.CdcConciliador.Resultado.APROBADO;
import static com.ratones.sifenwrapper.service.CdcConciliador.Resultado.DESCONOCIDO;
import static com.ratones.sifenwrapper.service.CdcConciliador.Resultado.NO_EXISTE;
import static org.assertj.core.api.Assertions.assertThat;

class CdcConciliadorTest {

    @Test
    void cdcEncontradoConDocumentoEsAprobado() {
        // consultaDE en producción: 0422 "CDC encontrado" para un DE aprobado.
        assertThat(CdcConciliador.clasificar("0422", true, "<env:Envelope/>")).isEqualTo(APROBADO);
    }

    @Test
    void cdcEncontradoSinContenidoNoAlcanzaParaAprobar() {
        assertThat(CdcConciliador.clasificar("0422", false, null)).isEqualTo(DESCONOCIDO);
    }

    @Test
    void noExisteEsNoExiste() {
        // 0420 "Documento No Existe en SIFEN o ha sido Rechazado" — antes se tomaba como aprobado.
        assertThat(CdcConciliador.clasificar("0420", false, null)).isEqualTo(NO_EXISTE);
    }

    @Test
    void htmlOCodigoDesconocidoEsDesconocido() {
        assertThat(CdcConciliador.clasificar(null, false, "<html><body>502</body></html>")).isEqualTo(DESCONOCIDO);
        assertThat(CdcConciliador.clasificar("0160", false, null)).isEqualTo(DESCONOCIDO);
    }

    @Test
    void candidatosAConciliar() {
        assertThat(InvoiceService.esCandidatoAConciliar(doc("RECHAZADO", "1002"))).isTrue();
        assertThat(InvoiceService.esCandidatoAConciliar(doc("ERROR", "0301"))).isTrue();
        assertThat(InvoiceService.esCandidatoAConciliar(doc("ENVIO_INCIERTO", "ENVIO_INCIERTO"))).isTrue();
        assertThat(InvoiceService.esCandidatoAConciliar(doc("RECHAZADO", "0160"))).isFalse();
        assertThat(InvoiceService.esCandidatoAConciliar(doc("APROBADO", "0260"))).isFalse();
    }

    private static ElectronicDocument doc(String estado, String codigo) {
        ElectronicDocument d = new ElectronicDocument();
        d.setEstado(estado);
        d.setSifenCodigo(codigo);
        return d;
    }
}
