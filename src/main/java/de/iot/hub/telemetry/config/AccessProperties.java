package de.iot.hub.telemetry.config;

import de.iot.hub.telemetry.security.Role;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Accounts of people and the shared ingestion key. Explained in docs/security.md. */
@Getter
@Setter
@Validated
@ConfigurationProperties(prefix = "telemetry.access")
public class AccessProperties {

    /** Accepted for every sensor; blank switches it off. */
    @NotNull
    @Pattern(regexp = "|\\S{16,}", message = "must be blank or at least 16 characters without spaces")
    private String ingestKey = "";

    /** User name to account. */
    @Valid
    private final Map<String, Account> accounts = new LinkedHashMap<>();

    @Getter
    @Setter
    public static class Account {
        @NotNull private Role role;
        /** Blank switches the account off. */
        private String password = "";
    }
}
