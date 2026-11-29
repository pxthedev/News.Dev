package br.com.radar.auth;

import br.com.radar.config.OwnerAccounts;
import br.com.radar.user.UserRepository;
import org.springframework.stereotype.Service;

@Service
public class SocialAuthService {
  private final SupabaseIdentityVerifier verifier;
  private final IdentityRepository users;
  private final AuthService auth;
  private final UserRepository data;
  private final OwnerAccounts owners;

  public SocialAuthService(
      SupabaseIdentityVerifier verifier,
      IdentityRepository users,
      AuthService auth,
      UserRepository data,
      OwnerAccounts owners) {
    this.verifier = verifier;
    this.users = users;
    this.auth = auth;
    this.data = data;
    this.owners = owners;
  }

  public AuthModels.Tokens login(String accessToken, String anonymous) {
    var identity = verifier.verify(accessToken);
    String user = users.social(identity.uid(), identity.email(), identity.name(), anonymous);
    data.mergeAnonymous(anonymous, user);
    owners.promoteIfOwner(user);
    return auth.issueFor(user);
  }

  public void link(String user, String accessToken) {
    var identity = verifier.verify(accessToken);
    users.linkSocial(user, identity.uid(), identity.email());
  }
}
