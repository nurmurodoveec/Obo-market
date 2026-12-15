package uz.obo.platform.payment.domain;

import java.util.Optional;

public interface QrAssets {

  /**
   * The stored payment QR image, if it is switched on and its content hash is {@code approvedHash}.
   * Inside the caller's transaction; the setting stays as read until that transaction ends.
   */
  Optional<QrAsset> lockEnabledAsset(String approvedHash);
}
