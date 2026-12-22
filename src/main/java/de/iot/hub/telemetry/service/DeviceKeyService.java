package de.iot.hub.telemetry.service;

import de.iot.hub.telemetry.config.AccessProperties;
import de.iot.hub.telemetry.dto.DeviceKeyResponse;
import de.iot.hub.telemetry.dto.IssuedDeviceKeyResponse;
import de.iot.hub.telemetry.exception.DeviceKeyNotFoundException;
import de.iot.hub.telemetry.model.DeviceKey;
import de.iot.hub.telemetry.repository.DeviceKeyRepository;
import de.iot.hub.telemetry.security.Device;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Issues, checks and revokes the keys devices send with their readings. */
@Service
@RequiredArgsConstructor
public class DeviceKeyService {
    private static final int KEY_BYTES = 32;

    private final DeviceKeyRepository repository;
    private final AccessProperties access;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    @Transactional
    public IssuedDeviceKeyResponse issue(String sensorId) {
        byte[] secret = new byte[KEY_BYTES];
        random.nextBytes(secret);
        String key = "thk_" + Base64.getUrlEncoder().withoutPadding().encodeToString(secret);

        DeviceKey stored = new DeviceKey();
        stored.setSensorId(sensorId);
        stored.setKeyHash(hash(key));
        stored.setCreatedAt(clock.instant().truncatedTo(ChronoUnit.MICROS));
        repository.save(stored);
        return new IssuedDeviceKeyResponse(stored.getId(), sensorId, key);
    }

    @Transactional(readOnly = true)
    public List<DeviceKeyResponse> list() {
        return repository.findAllByOrderByIdDesc().stream()
                .map(key -> new DeviceKeyResponse(
                        key.getId(), key.getSensorId(), key.getCreatedAt(), key.getRevokedAt()))
                .toList();
    }

    /** Takes effect with the device's next request, because every request looks the key up. */
    @Transactional
    public void revoke(Long id) {
        DeviceKey key = repository.findById(id).orElseThrow(() -> new DeviceKeyNotFoundException(id));
        if (key.getRevokedAt() == null) {
            key.setRevokedAt(clock.instant().truncatedTo(ChronoUnit.MICROS));
        }
    }

    @Transactional(readOnly = true)
    public Optional<Device> authenticate(String key) {
        String hash = hash(key);
        if (!access.getIngestKey().isBlank() && hash.equals(hash(access.getIngestKey()))) {
            return Optional.of(new Device(null));
        }
        return repository.findByKeyHashAndRevokedAtIsNull(hash).map(stored -> new Device(stored.getSensorId()));
    }

    /**
     * A fast hash is enough here, unlike for passwords: 256 random bits cannot be guessed however quick a guess is.
     * It also lets the database find a key by its hash, which a salted password hash would not allow.
     */
    private static String hash(String key) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("Every Java runtime provides SHA-256", impossible);
        }
    }
}
