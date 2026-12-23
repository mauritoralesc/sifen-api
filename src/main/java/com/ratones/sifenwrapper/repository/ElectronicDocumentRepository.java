package com.ratones.sifenwrapper.repository;

import com.ratones.sifenwrapper.entity.ElectronicDocument;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface ElectronicDocumentRepository extends JpaRepository<ElectronicDocument, Long> {

    Optional<ElectronicDocument> findByCdc(String cdc);

    Optional<ElectronicDocument> findByCompanyIdAndCdc(Long companyId, String cdc);

    List<ElectronicDocument> findByNroLote(String nroLote);

    List<ElectronicDocument> findByCompanyIdAndEstado(Long companyId, String estado);

    List<ElectronicDocument> findByEstadoAndUpdatedAtBefore(String estado, LocalDateTime cutoff);

    List<ElectronicDocument> findByCompanyIdAndEstadoAndSifenCodigo(
            Long companyId, String estado, String sifenCodigo);

    @Query("SELECT DISTINCT e.companyId FROM ElectronicDocument e WHERE e.estado = :estado")
    List<Long> findDistinctCompanyIdsByEstado(@Param("estado") String estado);

    @Query("SELECT e FROM ElectronicDocument e WHERE e.companyId = :companyId " +
           "AND e.estado = :estado AND e.tipoDocumento = :tipoDocumento " +
           "ORDER BY e.createdAt ASC")
    List<ElectronicDocument> findByCompanyIdAndEstadoAndTipoDocumento(
            @Param("companyId") Long companyId,
            @Param("estado") String estado,
            @Param("tipoDocumento") Short tipoDocumento);

    @Query("SELECT DISTINCT e.tipoDocumento FROM ElectronicDocument e " +
           "WHERE e.companyId = :companyId AND e.estado = :estado")
    List<Short> findDistinctTipoDocumentoByCompanyIdAndEstado(
            @Param("companyId") Long companyId,
            @Param("estado") String estado);

    @Query("SELECT DISTINCT e.nroLote FROM ElectronicDocument e " +
           "WHERE e.estado = 'ENVIADO' AND e.sentAt < :cutoff AND e.nroLote IS NOT NULL")
    List<String> findDistinctNroLoteForPolling(@Param("cutoff") LocalDateTime cutoff);

    @Query("SELECT e FROM ElectronicDocument e " +
           "WHERE e.estado = 'ENVIADO' AND e.sentAt < :cutoff AND e.nroLote IS NOT NULL " +
           "ORDER BY e.sentAt ASC")
    List<ElectronicDocument> findSentDocumentsOlderThan(@Param("cutoff") LocalDateTime cutoff);

    @Query("SELECT COUNT(e) FROM ElectronicDocument e WHERE e.companyId = :companyId AND e.estado = :estado")
    long countByCompanyIdAndEstado(@Param("companyId") Long companyId, @Param("estado") String estado);

       Page<ElectronicDocument> findAllByOrderByCreatedAtDesc(Pageable pageable);

       Page<ElectronicDocument> findAllByCompanyIdOrderByCreatedAtDesc(Long companyId, Pageable pageable);

       Page<ElectronicDocument> findAllByEstadoOrderByCreatedAtDesc(String estado, Pageable pageable);

       Page<ElectronicDocument> findAllByCompanyIdAndEstadoOrderByCreatedAtDesc(Long companyId, String estado, Pageable pageable);

    /**
     * Documentos dentro de un rango de numeración (inutilización, tipo 2 de eventos).
     * {@code numero} es VARCHAR(7) con padding de ceros: la comparación lexicográfica
     * >=/<= solo equivale a la numérica si el caller rellena desde/hasta a 7 dígitos.
     */
    @Query("SELECT d FROM ElectronicDocument d " +
           "WHERE d.companyId = :companyId AND d.establecimiento = :establecimiento " +
           "AND d.punto = :punto AND d.tipoDocumento = :tipoDocumento " +
           "AND d.numero >= :desde AND d.numero <= :hasta")
    List<ElectronicDocument> findEnRango(
            @Param("companyId") Long companyId,
            @Param("establecimiento") String establecimiento,
            @Param("punto") String punto,
            @Param("tipoDocumento") Short tipoDocumento,
            @Param("desde") String desde,
            @Param("hasta") String hasta);

    /**
     * Suma el monto de las Notas de Crédito (tipo 5) que ya "consumen" el cupo de una
     * factura, para la pre-validación local de la regla SIFEN 2417. Incluye PREPARADO
     * y ENVIADO (no solo APROBADO) a propósito: es conservador ante NCs concurrentes
     * todavía no confirmadas por SIFEN, que igualmente competirían por el mismo cupo.
     */
    @Query("SELECT COALESCE(SUM(e.montoTotal), 0) FROM ElectronicDocument e " +
           "WHERE e.companyId = :companyId AND e.cdcAsociado = :cdcAsociado " +
           "AND e.tipoDocumento = 5 AND e.estado NOT IN ('RECHAZADO', 'ERROR', 'CANCELADO')")
    BigDecimal sumMontoAprobadoNotasCredito(
            @Param("companyId") Long companyId,
            @Param("cdcAsociado") String cdcAsociado);

    List<ElectronicDocument> findByCompanyIdAndCdcAsociadoAndTipoDocumentoOrderByCreatedAtDesc(
            Long companyId, String cdcAsociado, Short tipoDocumento);
}
