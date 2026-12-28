package uz.obo.platform.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.payment.application.PaymentQr;
import uz.obo.platform.payment.application.PaymentQr.ActiveQr;
import uz.obo.platform.payment.application.PaymentQr.State;
import uz.obo.platform.payment.application.PaymentSettings;
import uz.obo.platform.payment.domain.QrAsset;
import uz.obo.platform.payment.domain.QrAssets;

/** When the payment QR counts as on, and the check its image must pass before it is shown. */
class PaymentQrTest {

  private static final byte[] PNG = {(byte) 137, 80, 78, 71, 13, 10, 26, 10, 1, 2, 3};
  private static final String APPROVED = sha256(PNG);
  private static final QrAsset STORED =
      new QrAsset(
          UUID.randomUUID(),
          "k.png",
          APPROVED,
          PNG.length,
          600,
          600,
          Instant.parse("2026-12-01T00:00:00Z"));

  @Test
  void isOnOnlyWithAnApprovedImageThatTheShopHasEnabled() {
    assertThat(qr(APPROVED, Optional.of(STORED), true, PNG).active())
        .hasValueSatisfying(active -> assertThat(active.id()).isEqualTo(STORED.id()));
    assertThat(qr(APPROVED, Optional.of(STORED), false, PNG).active()).isEmpty();
    assertThat(qr(APPROVED, Optional.empty(), true, PNG).active()).isEmpty();
    assertThat(qr("", Optional.of(STORED), true, PNG).active()).isEmpty();
    assertThat(qr("f".repeat(64), Optional.of(STORED), true, PNG).active()).isEmpty();
  }

  @Test
  void saysWhyItCannotBeShown() {
    assertThat(qr(APPROVED, Optional.empty(), true, PNG).status().state())
        .isEqualTo(State.NOT_CONFIGURED);
    assertThat(qr("f".repeat(64), Optional.of(STORED), true, PNG).status().state())
        .isEqualTo(State.UNVERIFIED);
    assertThat(qr("", Optional.of(STORED), true, PNG).status().state()).isEqualTo(State.UNVERIFIED);
    assertThat(qr(APPROVED, Optional.of(STORED), false, PNG).status().state())
        .isEqualTo(State.DISABLED);
    assertThat(qr(APPROVED, Optional.of(STORED), true, PNG).status())
        .satisfies(status -> {
          assertThat(status.state()).isEqualTo(State.ACTIVE);
          assertThat(status.qr()).isPresent();
        });
    assertThat(qr(APPROVED, Optional.of(STORED), false, PNG).status().qr()).isEmpty();
  }

  @Test
  void aSettingWithNoRowAtAllIsRefusedAndNeverReadAsSwitchedOff() {
    PaymentQr withoutARow =
        new PaymentQr(Optional::empty, new PaymentSettings(APPROVED), key -> Optional.of(PNG));

    assertThatThrownBy(withoutARow::status)
        .isInstanceOfSatisfying(
            ApplicationException.class,
            refused -> {
              assertThat(refused.code()).isEqualTo(ErrorCode.PAYMENT_QR_NOT_FOUND);
              assertThat(refused.getMessage()).isEqualTo("The payment QR is not available");
            });
    assertThatThrownBy(withoutARow::active).isInstanceOf(ApplicationException.class);
    assertThatThrownBy(withoutARow::isOn).isInstanceOf(ApplicationException.class);
  }

  @Test
  void withNoApprovedImageThePaymentStepIsOffWhateverTheDatabaseHolds() {
    PaymentQr switchedOff =
        new PaymentQr(
            () -> {
              throw new AssertionError("the setting is not read");
            },
            new PaymentSettings(""),
            key -> Optional.of(PNG));

    assertThat(switchedOff.active()).isEmpty();
    assertThat(switchedOff.isOn()).isFalse();
  }

  @Test
  void theImageIsHandedOutOnlyWhenItIsByteForByteTheRecordedOne() {
    ActiveQr active = qr(APPROVED, Optional.of(STORED), true, PNG).active().orElseThrow();

    assertThat(qr(APPROVED, Optional.of(STORED), true, PNG).image(active)).isEqualTo(PNG);

    byte[] altered = PNG.clone();
    altered[9] ^= 1;
    byte[] notPng = PNG.clone();
    notPng[0] = 0;
    for (byte[] file : new byte[][] {altered, new byte[PNG.length - 1], null}) {
      assertIntegrityFailure(() -> qr(APPROVED, Optional.of(STORED), true, file).image(active));
    }
    QrAsset recordedAsNotPng =
        new QrAsset(STORED.id(), "k.png", sha256(notPng), notPng.length, 1, 1, STORED.createdAt());
    PaymentQr odd = qr(sha256(notPng), Optional.of(recordedAsNotPng), true, notPng);
    assertIntegrityFailure(() -> odd.image(odd.active().orElseThrow()));
  }

  private static void assertIntegrityFailure(Runnable reading) {
    assertThatThrownBy(reading::run)
        .isInstanceOfSatisfying(
            ApplicationException.class,
            failure -> assertThat(failure.code()).isEqualTo(ErrorCode.PAYMENT_QR_INTEGRITY));
  }

  /**
   * A payment QR whose database holds {@code stored} and whose image storage holds {@code file}.
   */
  private static PaymentQr qr(
      String approvedHash, Optional<QrAsset> stored, boolean enabled, byte[] file) {
    return new PaymentQr(
        () -> Optional.of(new QrAssets.Setting(stored, enabled)),
        new PaymentSettings(approvedHash),
        key -> Optional.ofNullable(file));
  }

  private static String sha256(byte[] bytes) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (java.security.NoSuchAlgorithmException impossible) {
      throw new IllegalStateException(impossible);
    }
  }
}
