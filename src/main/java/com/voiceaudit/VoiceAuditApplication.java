package com.voiceaudit;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Entry point for the Voice Agent Audit service and CLI benchmark runner.
 */
@SpringBootApplication
public class VoiceAuditApplication {

    public static void main(String[] args) {
        SpringApplication.run(VoiceAuditApplication.class, args);
    }
}
