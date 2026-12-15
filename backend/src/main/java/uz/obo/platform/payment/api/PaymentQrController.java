package uz.obo.platform.payment.api;

import java.util.Map;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import uz.obo.platform.common.web.QueryParams;
import uz.obo.platform.payment.application.PaymentQr;

/** What anyone may know about the payment QR. Contract: {@code api/openapi/ordering.yaml}. */
@RestController
class PaymentQrController {

  private final PaymentQr paymentQr;

  PaymentQrController(PaymentQr paymentQr) {
    this.paymentQr = paymentQr;
  }

  /** Lets the shop front say, before sign-in, whether customers pay by QR. */
  @GetMapping("/api/payment-qr/availability")
  Map<String, Boolean> availability(@RequestParam MultiValueMap<String, String> query) {
    QueryParams.of(query);
    return Map.of("qrEnabled", paymentQr.isOn());
  }
}
