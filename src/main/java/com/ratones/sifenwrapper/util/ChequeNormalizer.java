package com.ratones.sifenwrapper.util;

import lombok.experimental.UtilityClass;

import java.util.Locale;

/**
 * Normalización de los datos de pago con cheque (grupo gPagCheq, MT SIFEN v150):
 * <ul>
 *   <li>E631 dNumCheq: longitud fija 8, completada con ceros a la izquierda.</li>
 *   <li>E632 dBcoEmi: alfanumérico de 4 a 20 caracteres.</li>
 * </ul>
 * {@code TgPagCheq.setdNumCheq()} de rshk-jsifenlib solo rellena con ceros, nunca
 * recorta: un "006266257" (9 caracteres) viajaba tal cual y SIFEN rechazaba el lote
 * con 0160 (XML malformado). Acá se recortan los ceros a la izquierda, pero nunca
 * dígitos significativos: un número con más de 8 no se puede representar y se
 * rechaza (ver {@link com.ratones.sifenwrapper.service.EntregaValidator}).
 *
 * Mismo algoritmo que Ocre POS (Modules\Sale\Support\ChequeDetails).
 */
@UtilityClass
public class ChequeNormalizer {

    public static final int LONGITUD_NUMERO = 8;
    public static final int BANCO_MIN = 4;
    public static final int BANCO_MAX = 20;

    /** Parte significativa del número: solo [A-Z0-9], sin ceros a la izquierda. */
    public static String numeroSignificativo(String numero) {
        if (numero == null) {
            return "";
        }

        String alfanumerico = numero.trim().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        return alfanumerico.replaceFirst("^0+", "");
    }

    public static boolean numeroRepresentable(String numero) {
        return numeroSignificativo(numero).length() <= LONGITUD_NUMERO;
    }

    /**
     * dNumCheq con exactamente 8 caracteres.
     *
     * @throws IllegalArgumentException si tiene más de 8 caracteres significativos.
     */
    public static String numero(String numero) {
        String significativo = numeroSignificativo(numero);

        if (significativo.length() > LONGITUD_NUMERO) {
            throw new IllegalArgumentException(mensajeNumeroInvalido(numero));
        }

        return "0".repeat(LONGITUD_NUMERO - significativo.length()) + significativo;
    }

    /** dBcoEmi entre 4 y 20 caracteres, en mayúsculas. Null/vacío se devuelve tal cual. */
    public static String banco(String banco) {
        if (banco == null) {
            return null;
        }

        String limpio = banco.trim().replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);
        if (limpio.isEmpty()) {
            return limpio;
        }

        if (limpio.length() < BANCO_MIN) {
            limpio = "BANCO " + limpio;
        }

        return limpio.length() > BANCO_MAX ? limpio.substring(0, BANCO_MAX).trim() : limpio;
    }

    public static String mensajeNumeroInvalido(String numero) {
        return "numeroCheque \"" + (numero == null ? "" : numero.trim()) + "\" inválido: dNumCheq (E631) admite "
                + LONGITUD_NUMERO + " caracteres; se recortan los ceros a la izquierda pero no dígitos significativos.";
    }
}
