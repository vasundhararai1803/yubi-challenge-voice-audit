package com.voiceaudit.store;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

/**
 * Spring Data repository for policy violations and aggregate rule/severity statistics.
 */
public interface ViolationRepository extends JpaRepository<ViolationEntity, Long> {

    List<ViolationEntity> findByCallIdOrderByRuleIdAscUtteranceIndexAsc(String callId);

    List<ViolationEntity> findByCallIdIn(List<String> callIds);

    @Query("SELECT v.ruleId, COUNT(v) FROM ViolationEntity v GROUP BY v.ruleId ORDER BY COUNT(v) DESC")
    List<Object[]> countByRuleRanked();

    @Query("SELECT v.severity, COUNT(v) FROM ViolationEntity v GROUP BY v.severity ORDER BY COUNT(v) DESC")
    List<Object[]> countBySeverity();
}
