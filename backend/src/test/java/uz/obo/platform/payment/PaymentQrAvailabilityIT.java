package uz.obo.platform.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static uz.obo.platform.testing.ApiResults.assertError;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

/**
 * The public "do customers pay by QR?" answer, asked the way production asks it: with no
 * transaction around the request. The endpoint has to open its own, and one in which the row lock
 * on the setting is allowed. The test writes nothing.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(
    properties = "OBO_PAYMENT_QR_APPROVED_SHA256=" + PaymentQrAvailabilityIT.SOME_IMAGE)
class PaymentQrAvailabilityIT {

  static final String SOME_IMAGE =
      "cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc";

  @Autowired MockMvcTester mvc;

  @Test
  void answersWithoutASurroundingTransaction() {
    assertThat(mvc.get().uri("/api/payment-qr/availability"))
        .hasStatusOk()
        .hasHeader("Cache-Control", "no-store")
        .bodyJson()
        .isLenientlyEqualTo("{\"qrEnabled\":false}");
  }

  @Test
  void takesNoParameters() {
    assertError(
        mvc.get().uri("/api/payment-qr/availability?shop=1").exchange(),
        400,
        "INVALID_REQUEST",
        "The request is invalid");
  }
}
