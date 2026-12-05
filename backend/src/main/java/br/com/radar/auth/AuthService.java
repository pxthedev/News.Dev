package br.com.radar.auth;

import static br.com.radar.auth.AuthModels.*;
import static br.com.radar.common.PostgresStore.*;

import br.com.radar.common.*;
import br.com.radar.config.TokenKeys;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;
import javax.crypto.Mac;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;

@Service
public class AuthService {
  private final IdentityRepository identities;
  private final PasswordEncoder passwords;
  private final JwtEncoder encoder;
  private final String issuer;
  private final long accessSeconds, anonymousSeconds, refreshDays;
  private final String dummy;
  private final TokenKeys keys;
  private final Duration maxLifetime;
  private static final SecureRandom RANDOM = new SecureRandom();
  private final Duration refreshReuse;
  private final int bcryptStrength;
  private static final java.util.regex.Pattern BCRYPT_COST =
      java.util.regex.Pattern.compile("^\\$2[aby]?\\$(\\d{2})\\$");

  public AuthService(
      IdentityRepository identities,
      PasswordEncoder passwords,
      JwtEncoder encoder,
      @Value("${radar.security.issuer}") String issuer,
      @Value("${radar.security.access-seconds}") long accessSeconds,
      @Value("${radar.security.anonymous-seconds}") long anonymousSeconds,
      @Value("${radar.security.refresh-days}") long refreshDays,
      @Value("${radar.security.refresh-reuse-seconds:600}") long refreshReuseSeconds,
      @Value("${radar.security.bcrypt-strength:10}") int bcryptStrength,
      @Value("${radar.security.session-max-days:365}") long sessionMaxDays,
      TokenKeys keys) {
    this.identities = identities;
    this.passwords = passwords;
    this.encoder = encoder;
    this.issuer = issuer;
    this.accessSeconds = accessSeconds;
    this.anonymousSeconds = anonymousSeconds;
    this.refreshDays = refreshDays;
    this.refreshReuse = Duration.ofSeconds(refreshReuseSeconds);
    this.bcryptStrength = bcryptStrength;
    this.keys = keys;
    this.maxLifetime = sessionMaxDays <= 0 ? null : Duration.ofDays(sessionMaxDays);
    dummy = passwords.encode(UUID.randomUUID().toString());
  }

  public Tokens anonymous(String platform) {
    String id = UUID.randomUUID().toString();
    identities.create(id, null, null, "Leitor", "USER", platform);
    return issue(id, "USER", true);
  }

  public Tokens register(Register r) {
    validatePassword(r.password());
    String id = UUID.randomUUID().toString();
    identities.create(
        id, normalize(r.email()), passwords.encode(r.password()), r.name().trim(), "USER", "other");
    return issue(id, "USER", false);
  }

  public Tokens upgrade(String id, Register r) {
    validatePassword(r.password());
    identities.upgrade(id, normalize(r.email()), passwords.encode(r.password()), r.name().trim());
    return issue(id, "USER", false);
  }

  public Tokens login(Login r) {
    if (r.password().getBytes(StandardCharsets.UTF_8).length > 72)
      throw ApiException.unauthorized();
    var u = identities.byEmail(normalize(r.email()));
    String stored = u == null ? null : u.getString("passwordHash");
    if (!passwords.matches(r.password(), stored == null ? dummy : stored)
        || u == null
        || stored == null) throw ApiException.unauthorized();
    rehashIfNeeded(u.getId(), stored, r.password());
    return issue(u.getId(), u.getString("role"), false);
  }

  /**
   * Troca o refresh token por um novo (uso único). O sucessor é derivado do token anterior, então
   * repetir a troca logo depois (resposta perdida na rede, app suspenso no meio da chamada, duas
   * abas) devolve o mesmo sucessor em vez de derrubar a sessão da pessoa.
   */
  /** Senhas gravadas com custo maior que o atual são regravadas no login, que já tem a senha. */
  private void rehashIfNeeded(String user, String stored, String password) {
    var m = BCRYPT_COST.matcher(stored);
    if (!m.find() || Integer.parseInt(m.group(1)) <= bcryptStrength) return;
    try {
      identities.rehashPassword(user, stored, passwords.encode(password));
    } catch (RuntimeException e) {
      // Nunca impede o login; tenta de novo na próxima vez.
    }
  }

  public Tokens refresh(String token) {
    String refresh = successor(token);
    Instant now = Instant.now();
    var r =
        identities.consumeRefresh(
            token,
            UUID.randomUUID().toString(),
            hash(refresh),
            hash(legacySuccessor(token)),
            Duration.ofDays(refreshDays),
            maxLifetime,
            now.minus(refreshReuse));
    var u = r.user();
    // Troca repetida logo após o deploy: devolve o mesmo sucessor que a versão anterior entregou.
    if (r.legacySuccessor()) refresh = legacySuccessor(token);
    return encode(
        u.getId(), u.getString("role"), u.getString("email") == null, r.sessionId(), refresh, now);
  }

  /** Sucessor determinístico do refresh token: HMAC-SHA-512 com a chave derivada própria. */
  private String successor(String token) {
    return mac(keys.refresh(), "refresh-successor/v2:" + token);
  }

  /** Sucessor da versão anterior (HS256 com o segredo cru): só para trocas repetidas no deploy. */
  private String legacySuccessor(String token) {
    return mac(keys.legacy(), "refresh-successor:" + token);
  }

  private static String mac(javax.crypto.SecretKey key, String data) {
    try {
      var mac = Mac.getInstance(key.getAlgorithm());
      mac.init(key);
      byte[] out = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
      return Base64.getUrlEncoder().withoutPadding().encodeToString(out);
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
  }

  public void logout(String sid) {
    identities.revoke(sid);
  }

  public String userIdForEmail(String email) {
    var user = identities.byEmail(normalize(email));
    if (user == null) throw ApiException.unauthorized();
    return user.getId();
  }

  public Tokens issueFor(String user) {
    var u = identities.user(user);
    return issue(user, u.getString("role"), u.getString("email") == null);
  }

  private Tokens issue(String user, String role, boolean anonymous) {
    String sid = UUID.randomUUID().toString(), refresh = randomToken();
    Instant now = Instant.now();
    identities.session(sid, user, hash(refresh), now.plus(Duration.ofDays(refreshDays)));
    return encode(user, role, anonymous, sid, refresh, now);
  }

  private Tokens encode(
      String user, String role, boolean anonymous, String sid, String refresh, Instant now) {
    long seconds = anonymous ? anonymousSeconds : accessSeconds;
    var claims =
        JwtClaimsSet.builder()
            .issuer(issuer)
            .subject(user)
            .issuedAt(now)
            .expiresAt(now.plusSeconds(seconds))
            .claim("sid", sid)
            .claim("roles", List.of(role))
            .build();
    return new Tokens(
        encoder
            .encode(
                JwtEncoderParameters.from(
                    JwsHeader.with(MacAlgorithm.HS512).keyId(TokenKeys.KEY_ID).build(), claims))
            .getTokenValue(),
        refresh,
        seconds);
  }

  public static String randomToken() {
    byte[] bytes = new byte[48];
    RANDOM.nextBytes(bytes);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }

  public static String normalize(String email) {
    return email.trim().toLowerCase(Locale.ROOT);
  }

  public static void validatePassword(String password) {
    if (password.length() < 8 || password.getBytes(StandardCharsets.UTF_8).length > 72)
      throw ApiException.invalid("Use uma senha de pelo menos 8 caracteres e até 72 bytes.");
  }
}
