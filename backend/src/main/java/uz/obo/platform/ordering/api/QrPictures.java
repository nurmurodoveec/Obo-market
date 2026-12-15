package uz.obo.platform.ordering.api;

import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.payment.application.PaymentQr;
import uz.obo.platform.payment.application.PaymentQr.ActiveQr;

/** How the payment QR is sent to a customer's browser, for a payment step and for an order. */
@Component
class QrPictures {

  private static final DateTimeFormatter TIMESTAMP =
      DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

  private final PaymentQr paymentQr;

  QrPictures(PaymentQr paymentQr) {
    this.paymentQr = paymentQr;
  }

  /**
   * The PNG, verified against its record, inline or as an attachment.
   *
   * @param allowed decides whether this customer may see the image and which one; a malformed
   *     request it reports is answered as an invalid payment QR request
   */
  ResponseEntity<byte[]> picture(Supplier<ActiveQr> allowed, boolean download) {
    ActiveQr qr;
    try {
      qr = allowed.get();
    } catch (ApplicationException failure) {
      if (failure.code() == ErrorCode.INVALID_REQUEST) {
        throw new ApplicationException(
            ErrorCode.INVALID_REQUEST, "The payment QR request is invalid");
      }
      throw failure;
    }
    ContentDisposition disposition =
        (download ? ContentDisposition.attachment() : ContentDisposition.inline())
            .filename("obo-payment-qr.png")
            .build();
    return ResponseEntity.ok()
        .contentType(MediaType.IMAGE_PNG)
        .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
        .eTag("\"" + qr.sha256() + "\"")
        .body(paymentQr.image(qr));
  }

  /** What a browser is told about the image before it loads it. */
  static Map<String, Object> describe(ActiveQr qr) {
    Map<String, Object> asset = new LinkedHashMap<>();
    asset.put("id", qr.id());
    asset.put("sha256", qr.sha256());
    asset.put("sizeBytes", qr.sizeBytes());
    asset.put("width", qr.width());
    asset.put("height", qr.height());
    asset.put("createdAt", TIMESTAMP.format(qr.createdAt()));
    return asset;
  }
}
