package com.project.sign.health;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HealthController {

    @GetMapping(name = "health")
    public ResponseEntity<Void> health() {
        return ResponseEntity.noContent().build();
    }
}
