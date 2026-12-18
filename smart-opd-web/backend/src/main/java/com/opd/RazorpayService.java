package com.opd;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;

/** Razorpay: creates an order (server to server) and verifies the payment signature. The key SECRET never leaves the backend. */
@Service
public class RazorpayService {
    private final String keyId, keySecret;
    private final HttpClient http = HttpClient.newHttpClient();
    private final ObjectMapper om = new ObjectMapper();

    public RazorpayService(@Value("${razorpay.key-id:}") String keyId, @Value("${razorpay.key-secret:}") String keySecret) {
        this.keyId = keyId.trim();
        this.keySecret = keySecret.trim();
    }

    public boolean enabled() { return !keyId.isEmpty() && !keySecret.isEmpty(); }
    public String keyId() { return keyId; }

    /** Creates a Razorpay order for the amount (in paise) and returns the order id. */
    public String createOrder(long amountPaise, String receipt) {
        if (!enabled()) throw new IllegalStateException("Online payment is not set up yet. Please contact the clinic.");
        try {
            String body = om.writeValueAsString(Map.of("amount", amountPaise, "currency", "INR", "receipt", receipt));
            String auth = Base64.getEncoder().encodeToString((keyId + ":" + keySecret).getBytes(StandardCharsets.UTF_8));
            HttpRequest req = HttpRequest.newBuilder(URI.create("https://api.razorpay.com/v1/orders"))
                    .header("Content-Type", "application/json").header("Authorization", "Basic " + auth)
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() / 100 != 2) throw new IllegalStateException("Could not start the payment. Please try again.");
            return om.readTree(res.body()).get("id").asText();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Could not start the payment. Please try again.");
        } catch (java.io.IOException e) {
            throw new IllegalStateException("Could not reach Razorpay. Please try again.");
        }
    }

    /** signature = HMAC_SHA256(orderId + "|" + paymentId, keySecret) */
    public boolean verify(String orderId, String paymentId, String signature) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(keySecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            String expected = HexFormat.of().formatHex(mac.doFinal((orderId + "|" + paymentId).getBytes(StandardCharsets.UTF_8)));
            return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), signature.trim().getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            return false;
        }
    }
}
