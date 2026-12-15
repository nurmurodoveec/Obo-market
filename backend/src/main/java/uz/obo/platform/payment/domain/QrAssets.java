package uz.obo.platform.payment.domain;

import java.util.Optional;
import java.util.UUID;

public interface QrAssets {

  /**
   * The stored payment QR image, if it is switched on and its content hash is {@code approvedHash}.
   * Inside the caller's transaction; the setting stays as read until that transaction ends.
   */
  Optional<UUID> lockEnabledAsset(String approvedHash);
}
