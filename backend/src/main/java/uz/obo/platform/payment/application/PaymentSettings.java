package uz.obo.platform.payment.application;

import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Payment settings ({@code obo.payment.*}).
 *
 * @param qrApprovedSha256 lower-case hex SHA-256 of the payment QR image the owner approved, or
 *     blank when the payment step is switched off
 */
@ConfigurationProperties("obo.payment")
public record PaymentSettings(String qrApprovedSha256) {

  private static final Pattern SHA256 = Pattern.compile("[a-f0-9]{64}");

  public PaymentSettings {
    if (qrApprovedSha256 != null
        && !qrApprovedSha256.isBlank()
        && !SHA256.matcher(qrApprovedSha256).matches()) {
      throw new IllegalArgumentException(
          "obo.payment.qr-approved-sha256 (OBO_PAYMENT_QR_APPROVED_SHA256) must be 64 hex digits");
    }
  }

  public Optional<String> approvedQrHash() {
    return Optional.ofNullable(qrApprovedSha256).filter(hash -> !hash.isBlank());
  }
}
