package uz.obo.platform.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static uz.obo.platform.testing.ApiResults.assertError;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.transaction.annotation.Transactional;

/**
 * A database without the single row of the payment QR's settings. The migrations insert that row,
 * so this is a damaged database; the running system refuses to answer then, and so does this
 * backend, instead of reading the absence as "customers do not pay by QR" and making orders without
 * the payment step.
 *
 * <p>Transactional: the row is removed inside the test's transaction, which the request joins, and
 * is back when the test ends.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
@TestPropertySource(
    properties = "OBO_PAYMENT_QR_APPROVED_SHA256=" + PaymentQrAvailabilityIT.SOME_IMAGE)
class PaymentQrSettingRowIT {

  @Autowired MockMvcTester mvc;
  @Autowired JdbcClient jdbc;

  @Test
  void withoutItsRowThePaymentQrIsNotAvailableRatherThanSwitchedOff() {
    assertThat(jdbc.sql("DELETE FROM payment_qr_configuration WHERE id = 'obo'").update())
        .isEqualTo(1);

    assertError(
        mvc.get().uri("/api/payment-qr/availability").exchange(),
        404,
        "PAYMENT_QR_UNAVAILABLE",
        "The payment QR is not available");
  }

  @Test
  void withItsRowAndNoImageCustomersSimplyDoNotPayByQr() {
    assertThat(mvc.get().uri("/api/payment-qr/availability"))
        .hasStatusOk()
        .bodyJson()
        .isLenientlyEqualTo("{\"qrEnabled\":false}");
  }
}
