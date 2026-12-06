
package com.biometric.biometric_web;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/device")
public class DeviceApiController {

    private final DeviceApiKeyService apiKeyService;

    public DeviceApiController(
            DeviceApiKeyService apiKeyService) {

        this.apiKeyService = apiKeyService;
    }

    // Test whether Java integration can reach
    // the Spring Boot backend securely.
    @GetMapping("/ping")
    public Map<String, String> ping(
        @RequestHeader(
            value = "X-API-Key",
            required = false
        ) String apiKey
    ) {

        apiKeyService.verify(apiKey);

        return Map.of(
            "status", "ok",
            "message", "Device API connection authenticated"
        );
    }
}
