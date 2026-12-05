package com.voiceaudit.api;

import com.voiceaudit.datagen.LabelledCall;
import com.voiceaudit.datagen.ViolationInjector;
import com.voiceaudit.pipeline.CallQueue;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * Endpoint to generate and enqueue synthetic labelled calls for interactive dashboard demos.
 */
@RestController
@RequestMapping("/api/demo")
public class DataController {

    private final CallQueue callQueue;
    private final ViolationInjector injector = new ViolationInjector();

    public DataController(CallQueue callQueue) {
        this.callQueue = callQueue;
    }

    @PostMapping("/generate")
    public ResponseEntity<Map<String, Object>> generate(
            @RequestParam(defaultValue = "1000") int count,
            @RequestParam(defaultValue = "42") long seed) throws InterruptedException {
        int clamped = Math.min(Math.max(count, 1), 20_000);
        // Deterministic per seed: the same seed always yields the same calls (and call ids).
        List<LabelledCall> generated = injector.generateDataset(clamped, seed);
        int enqueued = 0;
        for (LabelledCall lc : generated) {
            // Bounded wait instead of a blocking put, so a full queue can't hang the request thread.
            if (!callQueue.offer(lc.call(), 2000)) {
                return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of(
                        "error", "Audit queue is full, try again later",
                        "enqueued", enqueued,
                        "seed", seed));
            }
            enqueued++;
        }
        return ResponseEntity.accepted().body(Map.of(
                "enqueued", enqueued,
                "seed", seed
        ));
    }
}
