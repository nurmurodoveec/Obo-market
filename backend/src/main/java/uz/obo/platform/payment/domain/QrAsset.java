package uz.obo.platform.payment.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * A stored payment QR image. Images are never changed: a new upload is a new asset.
 *
 * @param storageKey names the file in image storage
 * @param sha256 lower-case hex SHA-256 of the file's bytes
 */
public record QrAsset(
    UUID id,
    String storageKey,
    String sha256,
    int sizeBytes,
    int width,
    int height,
    Instant createdAt) {}
