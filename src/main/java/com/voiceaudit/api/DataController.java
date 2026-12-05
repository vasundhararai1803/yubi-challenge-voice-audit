package com.voiceaudit.api;

import com.voiceaudit.datagen.LabelledCall;
import com.voiceaudit.datagen.ViolationInjector;
import com.voiceaudit.pipeline.CallQueue;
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
        // Offset seed with current time bucket or keep deterministic per seed?
        // Deterministic per seed, and unique suffix isn't needed unless user clicks multiple times;
        // if user clicks repeatedly with default seed, add timestamp-free deterministic or batch?
        // Prompt: POST /api/demo/generate?count=1000&seed=42
        List<LabelledCall> generated = injector.generateDataset(clamped, seed);
        for (LabelledCall lc : generated) {
            callQueue.enqueue(lc.call());
        }
        return ResponseEntity.accepted().body(Map.of(
                "enqueued", generated.size(),
                "seed", seed
        ));
    }
}
