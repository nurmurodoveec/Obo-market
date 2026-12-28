package uz.obo.platform.payment.domain;

import java.util.Optional;

public interface QrAssets {

  /**
   * The shop's payment QR setting.
   *
   * @param asset the stored image, if one was ever uploaded
   * @param enabled whether the administrator has switched the payment QR on
   */
  record Setting(Optional<QrAsset> asset, boolean enabled) {}

  /**
   * Reads the setting inside the caller's transaction; it stays as read until that transaction
   * ends. Empty when the database has no row for it at all: the schema's migrations insert that
   * row, so its absence is a fault of the database and not "no image yet".
   */
  Optional<Setting> lock();
}
