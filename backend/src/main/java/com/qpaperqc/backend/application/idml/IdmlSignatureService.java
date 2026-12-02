package com.qpaperqc.backend.application.idml;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * Signs and verifies the {@code QPaperQCMeta} provenance block every generated IDML carries —
 * proof a file genuinely came from this system, bound to one specific manuscript so a real signed
 * file from one manuscript can't be passed off as another's. HMAC-SHA256 over
 * {@code manuscriptId + "|" + manuscriptName + "|" + generatedAt}, hex-encoded — the exact shape
 * (manuscriptId/generatedAt/signature as XMLAttributes on an unplaced QPaperQCMeta XMLElement in
 * BackingStory.xml) is a real, InDesign-round-tripped pattern confirmed against a reference file
 * this session, not a new guess.
 */
@Component
public class IdmlSignatureService {

    private static final String ALGORITHM = "HmacSHA256";

    private final String signingKey;

    public IdmlSignatureService(@Value("${idml.signing-key}") String signingKey) {
        if (signingKey == null || signingKey.isBlank()) {
            throw new IllegalStateException("idml.signing-key (IDML_SIGNING_KEY) must be set — "
                    + "a blank signing key would make IDML provenance signatures meaningless");
        }
        this.signingKey = signingKey;
    }

    public String sign(String manuscriptId, String manuscriptName, String generatedAt) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(signingKey.getBytes(StandardCharsets.UTF_8), ALGORITHM));
            byte[] digest = mac.doFinal(canonicalPayload(manuscriptId, manuscriptName, generatedAt)
                    .getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Failed to compute IDML signature", e);
        }
    }

    /** Constant-time comparison — this is a security check, not a data-equality check. */
    public boolean verify(String manuscriptId, String manuscriptName, String generatedAt, String signature) {
        if (signature == null) {
            return false;
        }
        String expected = sign(manuscriptId, manuscriptName, generatedAt);
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8), signature.getBytes(StandardCharsets.UTF_8));
    }

    private static String canonicalPayload(String manuscriptId, String manuscriptName, String generatedAt) {
        return manuscriptId + "|" + manuscriptName + "|" + generatedAt;
    }
}
