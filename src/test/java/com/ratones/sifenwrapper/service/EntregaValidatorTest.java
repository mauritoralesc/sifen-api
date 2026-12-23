package com.ratones.sifenwrapper.service;

import com.ratones.sifenwrapper.dto.request.CondicionDTO;
import com.ratones.sifenwrapper.dto.request.DataDTO;
import com.ratones.sifenwrapper.dto.request.EntregaDTO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EntregaValidatorTest {

    private final EntregaValidator validator = new EntregaValidator();

    @Test
    void chequeConCerosALaIzquierdaDeMasEsValido() {
        // Se normaliza en SifenMapper ("006266257" -> "06266257"), no se rechaza.
        assertThatCode(() -> validator.validar(data(cheque("006266257", "Itau"))))
                .doesNotThrowAnyException();
    }

    @Test
    void chequeConMasDe8DigitosSignificativosSeRechaza() {
        assertThatThrownBy(() -> validator.validar(data(efectivo(), cheque("123456789", "Itau"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("condicion.entregas[1]")
                .hasMessageContaining("dNumCheq");
    }

    @Test
    void chequeSinNumeroOSinBancoSeRechaza() {
        assertThatThrownBy(() -> validator.validar(data(cheque(" ", "Itau"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("numeroCheque es obligatorio");
        assertThatThrownBy(() -> validator.validar(data(cheque("123", null))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("bancoEmisor es obligatorio");
    }

    @Test
    void otrasEntregasYCondicionAusenteNoSeValidan() {
        assertThatCode(() -> validator.validar(data(efectivo()))).doesNotThrowAnyException();
        assertThatCode(() -> validator.validar(new DataDTO())).doesNotThrowAnyException();
        assertThatCode(() -> validator.validar(null)).doesNotThrowAnyException();
    }

    private static DataDTO data(EntregaDTO... entregas) {
        CondicionDTO condicion = new CondicionDTO();
        condicion.setTipo(1);
        condicion.setEntregas(List.of(entregas));

        DataDTO data = new DataDTO();
        data.setCondicion(condicion);
        return data;
    }

    private static EntregaDTO efectivo() {
        EntregaDTO entrega = new EntregaDTO();
        entrega.setTipo(1);
        entrega.setMonto(new BigDecimal("1000"));
        entrega.setMoneda("PYG");
        return entrega;
    }

    private static EntregaDTO cheque(String numero, String banco) {
        EntregaDTO entrega = new EntregaDTO();
        entrega.setTipo(2);
        entrega.setMonto(new BigDecimal("2000"));
        entrega.setMoneda("PYG");
        entrega.setNumeroCheque(numero);
        entrega.setBancoEmisor(banco);
        return entrega;
    }
}
