package com.ratones.sifenwrapper.service;

import com.ratones.sifenwrapper.dto.request.DataDTO;
import com.ratones.sifenwrapper.dto.request.EntregaDTO;
import com.ratones.sifenwrapper.util.ChequeNormalizer;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Validaciones de las entregas de una operación contado (gPaConEIni, E605-E639 del
 * Manual Técnico SIFEN v150), aplicadas antes de preparar/emitir el DE. Mismo patrón
 * que {@link ReceptorValidator}: lanza {@link IllegalArgumentException}
 * (400 INVALID_REQUEST vía GlobalExceptionHandler), así el error llega síncrono al
 * ERP en vez de un rechazo 0160 asíncrono después de consumir el CDC.
 *
 * Solo rechaza lo que no se puede corregir sin perder datos: los ceros a la
 * izquierda de numeroCheque y la longitud de bancoEmisor los normaliza
 * {@link com.ratones.sifenwrapper.mapper.SifenMapper} vía {@link ChequeNormalizer}.
 */
@Component
public class EntregaValidator {

    private static final int TIPO_CHEQUE = 2;

    public void validar(DataDTO data) {
        if (data == null || data.getCondicion() == null) {
            return;
        }

        List<EntregaDTO> entregas = data.getCondicion().getEntregas();
        if (entregas == null) {
            return;
        }

        for (int i = 0; i < entregas.size(); i++) {
            EntregaDTO entrega = entregas.get(i);
            if (entrega != null && entrega.getTipo() == TIPO_CHEQUE) {
                validarCheque(entrega, i);
            }
        }
    }

    private void validarCheque(EntregaDTO entrega, int indice) {
        String prefijo = "condicion.entregas[" + indice + "]: ";

        if (entrega.getNumeroCheque() == null || entrega.getNumeroCheque().isBlank()) {
            throw new IllegalArgumentException(prefijo + "numeroCheque es obligatorio para pago con cheque (tipo 2).");
        }

        if (!ChequeNormalizer.numeroRepresentable(entrega.getNumeroCheque())) {
            throw new IllegalArgumentException(prefijo + ChequeNormalizer.mensajeNumeroInvalido(entrega.getNumeroCheque()));
        }

        if (entrega.getBancoEmisor() == null || entrega.getBancoEmisor().isBlank()) {
            throw new IllegalArgumentException(prefijo + "bancoEmisor es obligatorio para pago con cheque (tipo 2).");
        }
    }
}
