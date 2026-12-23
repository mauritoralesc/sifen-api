package com.ratones.sifenwrapper.service;

import com.roshka.sifen.Sifen;
import com.roshka.sifen.core.SifenConfig;
import com.roshka.sifen.core.beans.response.RespuestaConsultaDE;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Consulta un CDC propio en SIFEN (consultaDE) para saber si ya existe aprobado.
 *
 * Existe para los casos en que el wrapper no sabe si SIFEN recibió un DE:
 * - el envío del lote terminó en timeout o en una respuesta no SOAP (HTML del
 *   balanceador), pero SIFEN igual lo recibió y lo aprobó;
 * - un lote posterior con el mismo CDC devolvió 1002 "Documento electrónico
 *   duplicado" (o 0301 "Se rechazaron todos los DE del lote"), porque el DE ya
 *   había sido aprobado en el envío "fallido".
 *
 * Códigos de consultaDE tal como responde SIFEN en producción (verificado
 * 2026-12-21 contra documentos aprobados y no enviados):
 *   0422 "CDC encontrado"                                   → el DE existe (trae xContenDE)
 *   0420 "Documento No Existe en SIFEN o ha sido Rechazado" → no existe
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CdcConciliador {

    public enum Resultado { APROBADO, NO_EXISTE, DESCONOCIDO }

    public static final String COD_CDC_ENCONTRADO = "0422";
    public static final String COD_NO_EXISTE = "0420";

    private final SifenConfigFactory sifenConfigFactory;

    /**
     * Nunca lanza: ante un error de red, HTML o un código inesperado devuelve
     * DESCONOCIDO, y el llamador deja el documento como estaba para reintentar.
     */
    public Resultado consultar(SifenConfig config, String cdc) {
        try {
            RespuestaConsultaDE respuesta = sifenConfigFactory.withSifenConfig(config,
                    () -> Sifen.consultaDE(cdc));
            if (respuesta == null) {
                return Resultado.DESCONOCIDO;
            }
            Resultado resultado = clasificar(respuesta.getdCodRes(),
                    respuesta.getxContenDE() != null, respuesta.getRespuestaBruta());
            log.info("[CONCILIAR] consultaDE CDC {}: código={}, mensaje={} → {}",
                    cdc, respuesta.getdCodRes(), respuesta.getdMsgRes(), resultado);
            return resultado;
        } catch (Exception e) {
            log.warn("[CONCILIAR] No se pudo consultar CDC {}: {}", cdc, e.getMessage());
            return Resultado.DESCONOCIDO;
        }
    }

    static Resultado clasificar(String codRes, boolean traeDocumento, String respuestaBruta) {
        if (respuestaBruta != null) {
            String trimmed = respuestaBruta.trim().toLowerCase();
            if (trimmed.startsWith("<html") || trimmed.startsWith("<!doctype html")) {
                return Resultado.DESCONOCIDO;
            }
        }
        if (COD_CDC_ENCONTRADO.equals(codRes)) {
            // "CDC encontrado" siempre viene con el contenido del DE; sin él no
            // hay evidencia suficiente para darlo por aprobado.
            return traeDocumento ? Resultado.APROBADO : Resultado.DESCONOCIDO;
        }
        if (COD_NO_EXISTE.equals(codRes)) {
            return Resultado.NO_EXISTE;
        }
        return Resultado.DESCONOCIDO;
    }
}
