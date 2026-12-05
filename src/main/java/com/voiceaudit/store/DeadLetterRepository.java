package com.voiceaudit.store;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data repository for dead-lettered calls.
 */
public interface DeadLetterRepository extends JpaRepository<DeadLetterEntity, Long> {
}
