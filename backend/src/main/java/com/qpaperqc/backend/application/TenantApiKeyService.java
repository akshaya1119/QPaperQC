package com.qpaperqc.backend.application;

import com.qpaperqc.backend.infrastructure.persistence.control.entity.TenantApiKey;
import com.qpaperqc.backend.infrastructure.persistence.control.repository.TenantApiKeyRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Issues and verifies per-tenant API keys for the external manuscript-receiving integration
 * (excel-generator-style plain hash, not a reversible {@link com.qpaperqc.backend.infrastructure.security.CryptoService}
 * encryption — an API key is already a high-entropy random token, so a fast SHA-256 lookup hash is
 * the right tool here, the same way GitHub/Stripe personal-access tokens are stored: we only ever
 * need to verify a match, never recover the plaintext).
 */
@Service
public class TenantApiKeyService {

    private static final String KEY_PREFIX = "qpk_";
    private static final int KEY_RANDOM_BYTES = 32;

    private final TenantApiKeyRepository repository;
    private final SecureRandom secureRandom = new SecureRandom();

    public TenantApiKeyService(TenantApiKeyRepository repository) {
        this.repository = repository;
    }

    /** Returns the plaintext key — shown once, never retrievable again (only its hash is stored). */
    @Transactional
    public String generate(UUID tenantId, String label) {
        byte[] randomBytes = new byte[KEY_RANDOM_BYTES];
        secureRandom.nextBytes(randomBytes);
        String plaintext = KEY_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);

        TenantApiKey entity = new TenantApiKey();
        entity.setTenantId(tenantId);
        entity.setLabel(label);
        entity.setKeyHash(hash(plaintext));
        entity.setActive(true);
        repository.save(entity);

        return plaintext;
    }

    public List<TenantApiKey> list(UUID tenantId) {
        return repository.findByTenantIdOrderByCreatedAtDesc(tenantId);
    }

    public Optional<UUID> resolveTenantId(String plaintextKey) {
        if (plaintextKey == null || plaintextKey.isBlank()) {
            return Optional.empty();
        }
        return repository.findByKeyHashAndActiveTrue(hash(plaintextKey)).map(TenantApiKey::getTenantId);
    }

    private String hash(String plaintext) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed = digest.digest(plaintext.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hashed);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}
