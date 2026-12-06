
package com.biometric.biometric_web;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class DeviceApiKeyService {

    private final byte[] expectedKey;

    public DeviceApiKeyService(
            @Value("${PI_API_KEY:}") String apiKey) {

        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException(
                "PI_API_KEY is missing from the environment."
            );
        }

        this.expectedKey =
            apiKey.getBytes(StandardCharsets.UTF_8);
    }

    // Reject requests without the correct API key.
    public void verify(String providedKey) {

        if (providedKey == null ||
            !MessageDigest.isEqual(
                expectedKey,
                providedKey.getBytes(StandardCharsets.UTF_8)
            )) {

            throw new ResponseStatusException(
                HttpStatus.UNAUTHORIZED,
                "Invalid or missing API key"
            );
        }
    }
}
