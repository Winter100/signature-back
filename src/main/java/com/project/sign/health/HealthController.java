package com.project.sign.health;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HealthController {

    /** 애플리케이션 상태 확인 요청에 응답합니다. */
    @GetMapping(name = "health")
    public ResponseEntity<Void> health() {
        return ResponseEntity.noContent().build();
    }
}
