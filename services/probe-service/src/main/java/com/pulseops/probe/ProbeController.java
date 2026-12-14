package com.pulseops.probe;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/probes")
public class ProbeController {

    private static final Logger log = LoggerFactory.getLogger(ProbeController.class);

    private final ProbeExecutionService executionService;
    private final ProbeRunRepository repo;
    private final String defaultTarget;
    private final int defaultTimeoutMs;

    public ProbeController(
            ProbeExecutionService executionService,
            ProbeRunRepository repo,
            @Value("${pulseops.default-target}") String defaultTarget,
            @Value("${pulseops.timeout-ms:3000}") int defaultTimeoutMs) {
        this.executionService = executionService;
        this.repo = repo;
        this.defaultTarget = defaultTarget;
        this.defaultTimeoutMs = defaultTimeoutMs;
    }

    public record ProbeRequest(@NotBlank String url, Integer timeoutMs) {
    }

    @GetMapping("/check")
    public ProbeResult checkDefault() {
        return executionService.execute(defaultTarget, defaultTimeoutMs);
    }

    @PostMapping("/run")
    public ProbeResult runCustom(@Valid @RequestBody ProbeRequest request) {
        int timeout = request.timeoutMs() != null ? request.timeoutMs() : defaultTimeoutMs;
        return executionService.execute(request.url().trim(), timeout);
    }

    @GetMapping("/history")
    public List<ProbeRunEntity> history() {
        return repo.findTop20ByOrderByCheckedAtDesc();
    }

    @GetMapping("/slow-demo")
    public String slowDemo(@RequestParam(defaultValue = "5000") long delayMs) throws InterruptedException {
        log.info("Starting slow-demo for {}ms", delayMs);
        Thread.sleep(delayMs);
        log.info("Finished slow-demo cleanly");
        return "Completed after " + delayMs + "ms";
    }
}