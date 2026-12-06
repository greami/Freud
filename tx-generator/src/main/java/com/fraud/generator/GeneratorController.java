package com.fraud.generator;

import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/generator")
public class GeneratorController {

    private final Simulation sim;

    public GeneratorController(Simulation sim) {
        this.sim = sim;
    }

    @GetMapping("/status")
    public Map<String, Object> status() {
        return sim.status();
    }

    @PutMapping("/settings")
    public Map<String, Object> update(@RequestBody @NotNull Settings.Patch patch) {
        sim.update(patch);
        return sim.status();
    }

    @PostMapping("/start")
    public Map<String, Object> start() {
        sim.start();
        return sim.status();
    }

    @PostMapping("/stop")
    public Map<String, Object> stop() {
        sim.stop();
        return sim.status();
    }

    @PostMapping("/reset")
    public Map<String, Object> reset() {
        sim.reset();
        return sim.status();
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("error", e.getMessage()));
    }
}
