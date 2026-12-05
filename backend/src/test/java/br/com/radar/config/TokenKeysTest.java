package br.com.radar.config;

import static org.assertj.core.api.Assertions.*;

import java.util.HexFormat;
import org.junit.jupiter.api.Test;

class TokenKeysTest {
  static final String SECRET = "um-segredo-de-teste-com-mais-de-32-bytes";

  @Test
  void derivesSeparate512BitKeysDeterministically() {
    var a = new TokenKeys(SECRET);
    var b = new TokenKeys(SECRET);
    assertThat(a.access().getEncoded()).hasSize(64).isEqualTo(b.access().getEncoded());
    assertThat(a.refresh().getEncoded()).hasSize(64).isEqualTo(b.refresh().getEncoded());
    assertThat(a.access().getEncoded()).isNotEqualTo(a.refresh().getEncoded());
    assertThat(a.access().getEncoded()).isNotEqualTo(a.legacy().getEncoded());
    assertThat(a.access().getAlgorithm()).isEqualTo("HmacSHA512");
    assertThat(new TokenKeys(SECRET + "x").access().getEncoded())
        .isNotEqualTo(a.access().getEncoded());
  }

  @Test
  void rejectsShortSecrets() {
    assertThatThrownBy(() -> new TokenKeys("curto")).isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> new TokenKeys(null)).isInstanceOf(IllegalStateException.class);
  }

  /** HKDF-Expand com SHA-512 conferido contra a implementação de referência (Python hmac). */
  @Test
  void expandMatchesReferenceOutput() {
    byte[] prk = new byte[64];
    for (int i = 0; i < prk.length; i++) prk[i] = (byte) i;
    assertThat(HexFormat.of().formatHex(TokenKeys.expand(prk, "info", 80))).isEqualTo(REFERENCE);
  }

  static final String REFERENCE =
      "3cb647d2d2c424e185201a85c73a729ca9496b114c8f3752d6819f60b1bd5da03e3834c1728ebce89f8f9d40c6838a86aed857389ea8cb24aedbb87b66a27fd80dcebd3b0738fe78268087c46ea29193";
}
