package de.iot.hub.telemetry.controller;

import de.iot.hub.telemetry.dto.DeviceKeyRequest;
import de.iot.hub.telemetry.dto.DeviceKeyResponse;
import de.iot.hub.telemetry.dto.IssuedDeviceKeyResponse;
import de.iot.hub.telemetry.service.DeviceKeyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/device-keys")
@RequiredArgsConstructor
@Tag(name = "Device keys", description = "Keys that let a device report readings of its sensor; administrators only")
public class DeviceKeyController {
    private final DeviceKeyService service;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Issue a key for one sensor", description = "The key is shown only in this response; the service stores just its hash")
    public IssuedDeviceKeyResponse issue(@Valid @RequestBody DeviceKeyRequest request) {
        return service.issue(request.sensorId());
    }

    @GetMapping
    @Operation(summary = "List issued keys", description = "Newest first, including revoked ones; never contains the keys themselves")
    public List<DeviceKeyResponse> list() {
        return service.list();
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Revoke a key", description = "Idempotent; the device's next request gets 401")
    public void revoke(@PathVariable Long id) {
        service.revoke(id);
    }
}
