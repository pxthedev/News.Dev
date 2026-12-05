package br.com.radar.config;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Chaves do servidor derivadas do {@code JWT_SECRET}.
 *
 * <p>Cada uso tem a própria chave, derivada por HKDF-SHA-512 (RFC 5869) com um rótulo diferente:
 * assinar o JWT de acesso e derivar o sucessor do refresh token nunca compartilham chave. As chaves
 * têm 512 bits; algoritmos simétricos com chaves desse tamanho mantêm margem de segurança mesmo
 * contra computadores quânticos (o algoritmo de Grover reduz a força à metade: 256 bits).
 *
 * <p>A chave legada (o segredo cru, HS256) só confere tokens emitidos antes da troca, para ninguém
 * ser deslogado no deploy.
 */
public final class TokenKeys {
  /** Identificador ({@code kid}) da geração atual de chaves no cabeçalho do JWT. */
  public static final String KEY_ID = "v2";

  private static final byte[] SALT = "radar-api/token-keys/v2".getBytes(StandardCharsets.UTF_8);

  private final SecretKeySpec access, refresh, legacy;

  public TokenKeys(String secret) {
    if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32)
      throw new IllegalStateException("JWT_SECRET precisa ter pelo menos 32 bytes");
    byte[] ikm = secret.getBytes(StandardCharsets.UTF_8);
    byte[] prk = hmac(SALT, ikm);
    access = new SecretKeySpec(expand(prk, "jwt-access-hs512", 64), "HmacSHA512");
    refresh = new SecretKeySpec(expand(prk, "refresh-successor", 64), "HmacSHA512");
    Arrays.fill(prk, (byte) 0);
    legacy = new SecretKeySpec(ikm, "HmacSHA256");
  }

  /** Assina e confere o JWT de acesso (HS512). */
  public SecretKeySpec access() {
    return access;
  }

  /** Deriva o sucessor determinístico do refresh token (HMAC-SHA-512). */
  public SecretKeySpec refresh() {
    return refresh;
  }

  /** Segredo cru: só confere JWT HS256 e sucessores emitidos antes desta versão. */
  public SecretKeySpec legacy() {
    return legacy;
  }

  private static byte[] hmac(byte[] key, byte[] data) {
    try {
      var mac = Mac.getInstance("HmacSHA512");
      mac.init(new SecretKeySpec(key, "HmacSHA512"));
      return mac.doFinal(data);
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
  }

  /** HKDF-Expand (RFC 5869) com HMAC-SHA-512. */
  static byte[] expand(byte[] prk, String info, int length) {
    try {
      var mac = Mac.getInstance("HmacSHA512");
      mac.init(new SecretKeySpec(prk, "HmacSHA512"));
      byte[] out = new byte[length], block = new byte[0];
      byte[] label = info.getBytes(StandardCharsets.UTF_8);
      for (int done = 0, i = 1; done < length; i++) {
        mac.update(block);
        mac.update(label);
        mac.update((byte) i);
        block = mac.doFinal();
        int n = Math.min(block.length, length - done);
        System.arraycopy(block, 0, out, done, n);
        done += n;
      }
      return out;
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
  }
}
