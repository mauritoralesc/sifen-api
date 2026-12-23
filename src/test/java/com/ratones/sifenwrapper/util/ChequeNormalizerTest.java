package com.ratones.sifenwrapper.util;

import com.roshka.sifen.core.fields.request.de.TgPagCheq;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ChequeNormalizerTest {

    @Test
    void recortaCerosALaIzquierdaHasta8Caracteres() {
        // Caso real rechazado por SIFEN con 0160: "El valor 006266257 del elemento: dNumCheq es invalido".
        assertThat(ChequeNormalizer.numero("006266257")).isEqualTo("06266257");
        assertThat(ChequeNormalizer.numero("00123456")).isEqualTo("00123456");
        assertThat(ChequeNormalizer.numero("0000000123456")).isEqualTo("00123456");
    }

    @Test
    void completaConCerosYQuitaSeparadores() {
        assertThat(ChequeNormalizer.numero("6266257")).isEqualTo("06266257");
        assertThat(ChequeNormalizer.numero("12-345")).isEqualTo("00012345");
        assertThat(ChequeNormalizer.numero(" ab/123 ")).isEqualTo("000AB123");
        assertThat(ChequeNormalizer.numero(null)).isEqualTo("00000000");
    }

    @Test
    void masDe8CaracteresSignificativosNuncaSeTrunca() {
        assertThat(ChequeNormalizer.numeroRepresentable("123456789")).isFalse();
        assertThatThrownBy(() -> ChequeNormalizer.numero("123456789"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("123456789");
    }

    @Test
    void bancoEntre4Y20Caracteres() {
        assertThat(ChequeNormalizer.banco(" Itau ")).isEqualTo("ITAU");
        assertThat(ChequeNormalizer.banco("BNF")).isEqualTo("BANCO BNF");
        assertThat(ChequeNormalizer.banco("Banco Nacional de Fomento")).isEqualTo("BANCO NACIONAL DE FO");
        assertThat(ChequeNormalizer.banco(null)).isNull();
    }

    @Test
    void laLibreriaNoVuelveARellenarUnNumeroYaNormalizado() {
        TgPagCheq cheque = new TgPagCheq();
        cheque.setdNumCheq(ChequeNormalizer.numero("006266257"));

        assertThat(cheque.getdNumCheq()).isEqualTo("06266257").hasSize(8);
    }
}
