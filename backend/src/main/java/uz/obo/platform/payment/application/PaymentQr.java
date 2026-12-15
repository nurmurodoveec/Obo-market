package uz.obo.platform.payment.application;

import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import uz.obo.platform.payment.domain.QrAssets;

/**
 * The shop's static payment QR: one image customers scan to pay, after which an administrator
 * records the payment by hand. It is offered only while it is switched on and the stored image is
 * the very one the owner approved, so a swapped image can never be shown to customers.
 */
@Service
public class PaymentQr {

  private final QrAssets assets;
  private final PaymentSettings settings;

  public PaymentQr(QrAssets assets, PaymentSettings settings) {
    this.assets = assets;
    this.settings = settings;
  }

  /**
   * The image to pay with, if the payment step is on. Must be called inside a transaction; the
   * setting cannot change until that transaction ends.
   */
  public Optional<UUID> activeAssetId() {
    return settings.approvedQrHash().flatMap(assets::lockEnabledAsset);
  }
}
