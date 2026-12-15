package uz.obo.platform.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import uz.obo.platform.payment.application.PaymentSettings;

class PaymentSettingsTest {

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"", "  "})
  void withoutAnApprovedImageThePaymentStepIsOff(String unset) {
    assertThat(new PaymentSettings(unset).approvedQrHash()).isEmpty();
  }

  @Test
  void anApprovedImageIsNamedByItsSha256() {
    assertThat(new PaymentSettings("0f".repeat(32)).approvedQrHash()).contains("0f".repeat(32));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"abc", "0F0F0F0F0F0F0F0F0F0F0F0F0F0F0F0F0F0F0F0F0F0F0F0F0F0F0F0F0F0F0F0F"})
  void anythingElseStopsTheApplicationFromStarting(String malformed) {
    assertThatThrownBy(() -> new PaymentSettings(malformed))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("OBO_PAYMENT_QR_APPROVED_SHA256");
  }
}
