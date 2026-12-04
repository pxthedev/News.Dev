package br.com.radar.config;

import static br.com.radar.common.PostgresStore.*;

import br.com.radar.auth.*;
import br.com.radar.common.PostgresStore.*;
import java.util.*;
import org.slf4j.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.*;
import org.springframework.stereotype.Component;

/**
 * Contas principais do app (donos). Recebem papel ADMIN e o selo de verificação.
 *
 * <p>A promoção acontece ao iniciar a API (contas já existentes) e no login social, em que o
 * provedor (Google/Apple) confirma o email. Cadastro por senha não promove sozinho, porque o email
 * não é confirmado nesse fluxo.
 */
@Component
public class OwnerAccounts implements ApplicationRunner {
  private static final Logger log = LoggerFactory.getLogger(OwnerAccounts.class);
  private final IdentityRepository identities;
  private final Set<String> emails;

  public OwnerAccounts(
      IdentityRepository identities, @Value("${radar.bootstrap.owner-emails:}") String emails) {
    this.identities = identities;
    var set = new LinkedHashSet<String>();
    for (var e : emails.split(",")) if (e.contains("@")) set.add(AuthService.normalize(e.strip()));
    this.emails = Set.copyOf(set);
  }

  public boolean isOwnerEmail(String email) {
    return email != null && emails.contains(AuthService.normalize(email));
  }

  public void run(ApplicationArguments args) {
    log.info("Contas principais configuradas: {}.", emails.size());
    for (var email : emails) {
      var user = identities.byEmail(email);
      if (user == null || !user.exists()) {
        log.info("Conta principal ainda não existe; será promovida no primeiro login social.");
        continue;
      }
      promote(user);
    }
  }

  /** Promove o usuário se o email confirmado dele for de uma conta principal. */
  public void promoteIfOwner(String userId) {
    var user = identities.user(userId);
    if (isOwnerEmail(user.getString("email"))) promote(user);
  }

  private void promote(DocumentSnapshot user) {
    if ("ADMIN".equals(user.getString("role")) && Boolean.TRUE.equals(user.getBoolean("verified")))
      return;
    await(identities.userRef(user.getId()).update(map("role", "ADMIN", "verified", true)));
    log.info("Conta principal promovida a ADMIN verificada.");
  }
}
