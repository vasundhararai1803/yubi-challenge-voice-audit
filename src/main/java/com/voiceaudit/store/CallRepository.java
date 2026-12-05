package com.voiceaudit.store;

import com.voiceaudit.model.Severity;
import com.voiceaudit.model.Verdict;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Spring Data repository for audited calls with filtered pagination support.
 */
public interface CallRepository extends JpaRepository<CallEntity, String> {

    long countByVerdict(Verdict verdict);

    @Query("""
            SELECT DISTINCT c FROM CallEntity c
            WHERE (:verdict IS NULL OR c.verdict = :verdict)
              AND (:ruleId IS NULL OR EXISTS (
                    SELECT 1 FROM ViolationEntity v WHERE v.callId = c.callId AND v.ruleId = :ruleId))
              AND (:severity IS NULL OR EXISTS (
                    SELECT 1 FROM ViolationEntity v WHERE v.callId = c.callId AND v.severity = :severity))
            ORDER BY c.auditedAt DESC
            """)
    Page<CallEntity> findFiltered(
            @Param("verdict") Verdict verdict,
            @Param("ruleId") String ruleId,
            @Param("severity") Severity severity,
            Pageable pageable);
}
