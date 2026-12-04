package br.com.radar.delivery;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Envio de emails pela API do Resend (https://resend.com/docs/api-reference/emails/send-email).
 *
 * <p>Ativo quando RESEND_API_KEY está definido; sem a chave, o worker usa o SMTP configurado.
 */
@Component
public class ResendClient {
  /** Falha de envio; o worker reagenda com backoff. */
  public static class Failure extends RuntimeException {
    Failure(String message) {
      super(message, null, false, false);
    }
  }

  private static final URI ENDPOINT = URI.create("https://api.resend.com/emails");
  private final HttpClient client =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
  private final ObjectMapper json;
  private final String apiKey;

  public ResendClient(ObjectMapper json, @Value("${radar.mail.resend-api-key:}") String apiKey) {
    this.json = json;
    this.apiKey = apiKey.strip();
  }

  public boolean configured() {
    return !apiKey.isBlank();
  }

  /**
   * Envia um email. {@code idempotencyKey} evita duplicar o envio quando o worker repete o job
   * depois de uma falha de rede.
   */
  public void send(
      String idempotencyKey, String from, String to, String subject, String text, String html) {
    if (!configured()) throw new Failure("not_configured");
    var body = new LinkedHashMap<String, Object>();
    body.put("from", from);
    body.put("to", List.of(to));
    body.put("subject", subject);
    body.put("text", text);
    if (html != null && !html.isBlank()) body.put("html", html);
    try {
      var request =
          HttpRequest.newBuilder(ENDPOINT)
              .timeout(Duration.ofSeconds(15))
              .header("Authorization", "Bearer " + apiKey)
              .header("Content-Type", "application/json")
              .header("Idempotency-Key", idempotencyKey)
              .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
              .build();
      var response = client.send(request, HttpResponse.BodyHandlers.discarding());
      if (response.statusCode() / 100 != 2)
        throw new Failure("resend_http_" + response.statusCode());
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new Failure("interrupted");
    } catch (java.io.IOException e) {
      throw new Failure("resend_io");
    }
  }
}
