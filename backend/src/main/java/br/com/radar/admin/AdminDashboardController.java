package br.com.radar.admin;

import br.com.radar.auth.AuthService;
import br.com.radar.auth.IdentityRepository;
import br.com.radar.common.ApiException;
import br.com.radar.waitlist.WaitlistService;
import java.time.Instant;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

/**
 * Dados do painel de administração: métricas do app e a lista de espera de fundadores.
 *
 * <p>Além do papel ADMIN, a conta precisa estar em {@code radar.admin.dashboard-emails} (padrão: as
 * contas principais). Os emails da lista de espera nunca saem por outra rota.
 */
@RestController
@RequestMapping("/v1/admin")
@PreAuthorize("hasRole('ADMIN')")
public class AdminDashboardController {
  public record Count(String name, long count) {}

  public record Users(
      long total,
      long accounts,
      long anonymous,
      long admins,
      long founders,
      long new24h,
      long new7d,
      long active24h,
      long active7d,
      List<Count> platforms) {}

  public record Articles(long total, long new24h, long new7d, List<Count> categories) {}

  public record Comments(long total, long new24h) {}

  public record Waitlist(int limit, long taken, long remaining, long claimed) {}

  public record Metrics(
      Instant generatedAt,
      Users users,
      Articles articles,
      Comments comments,
      Waitlist waitlist,
      long readerEvents24h,
      long pushTokens) {}

  public record Entry(
      long position, String email, Instant joinedAt, boolean claimed, Instant claimedAt) {}

  public record WaitlistPage(int limit, long taken, long claimed, List<Entry> entries) {}

  private final JdbcTemplate jdbc;
  private final WaitlistService waitlist;

  private final IdentityRepository identities;
  private final Set<String> allowed;

  public AdminDashboardController(
      JdbcTemplate jdbc,
      WaitlistService waitlist,
      IdentityRepository identities,
      @Value("${radar.admin.dashboard-emails:${radar.bootstrap.owner-emails:}}") String emails) {
    this.jdbc = jdbc;
    this.waitlist = waitlist;
    this.identities = identities;
    var set = new HashSet<String>();
    for (var e : emails.split(",")) if (e.contains("@")) set.add(AuthService.normalize(e.strip()));
    this.allowed = Set.copyOf(set);
  }

  /** Só as contas liberadas para o painel; outro ADMIN recebe 403. */
  private void requireDashboard(Jwt jwt) {
    String email = jwt == null ? null : identities.user(jwt.getSubject()).getString("email");
    if (email == null || !allowed.contains(AuthService.normalize(email)))
      throw new ApiException(
          HttpStatus.FORBIDDEN, "forbidden", "Essa conta não tem acesso ao painel.");
  }

  @GetMapping("/metrics")
  Metrics metrics(@AuthenticationPrincipal Jwt jwt) {
    requireDashboard(jwt);
    var u =
        jdbc.queryForMap(
            """
        select count(*) as total,
          count(*) filter (where data->>'email' is not null) as accounts,
          count(*) filter (where data->>'email' is null) as anonymous,
          count(*) filter (where data->>'role' = 'ADMIN') as admins,
          count(*) filter (where data->>'founder' = 'true') as founders,
          count(*) filter (where created_at > now() - interval '24 hours') as new24h,
          count(*) filter (where created_at > now() - interval '7 days') as new7d
        from fionova.users
        where owner_id = '' and coalesce(data->>'deleted', 'false') <> 'true'
        """);
    // Sessões nascem no login e a cada renovação (acesso dura 1 h): bom indicador de uso.
    var active =
        jdbc.queryForMap(
            """
        select
          count(distinct data->>'userId') filter (where created_at > now() - interval '24 hours')
            as d1,
          count(distinct data->>'userId') filter (where created_at > now() - interval '7 days')
            as d7
        from fionova.sessions
        where owner_id = '' and created_at > now() - interval '7 days'
        """);
    var platforms =
        counts(
            """
        select coalesce(data->>'platform', 'other') as name, count(*) as count
        from fionova.users
        where owner_id = '' and coalesce(data->>'deleted', 'false') <> 'true'
        group by 1 order by 2 desc
        """);
    var a =
        jdbc.queryForMap(
            """
        select count(*) as total,
          count(*) filter (where created_at > now() - interval '24 hours') as new24h,
          count(*) filter (where created_at > now() - interval '7 days') as new7d
        from fionova.articles where owner_id = ''
        """);
    var categories =
        counts(
            """
        select coalesce(data->>'category', 'sem categoria') as name, count(*) as count
        from fionova.articles where owner_id = ''
        group by 1 order by 2 desc limit 12
        """);
    var c =
        jdbc.queryForMap(
            """
        select count(*) as total,
          count(*) filter (where created_at > now() - interval '24 hours') as new24h
        from fionova.article_comments
        """);
    long events =
        number(
            jdbc.queryForObject(
                "select count(*) from fionova.reader_events"
                    + " where created_at > now() - interval '24 hours'",
                Long.class));
    long push = number(jdbc.queryForObject("select count(*) from fionova.push_tokens", Long.class));
    var status = waitlist.status();
    return new Metrics(
        Instant.now(),
        new Users(
            number(u.get("total")),
            number(u.get("accounts")),
            number(u.get("anonymous")),
            number(u.get("admins")),
            number(u.get("founders")),
            number(u.get("new24h")),
            number(u.get("new7d")),
            number(active.get("d1")),
            number(active.get("d7")),
            platforms),
        new Articles(
            number(a.get("total")), number(a.get("new24h")), number(a.get("new7d")), categories),
        new Comments(number(c.get("total")), number(c.get("new24h"))),
        new Waitlist(status.limit(), status.taken(), status.remaining(), claimed()),
        events,
        push);
  }

  /** Lista de espera em ordem de inscrição. A posição define quem tem direito ao selo. */
  @GetMapping("/waitlist")
  WaitlistPage waitlist(
      @RequestParam(required = false) String q, @AuthenticationPrincipal Jwt jwt) {
    requireDashboard(jwt);
    String filter = q == null ? "" : q.strip().toLowerCase(Locale.ROOT);
    var entries =
        jdbc.query(
            """
        select data->>'email' as email, (data->>'position')::bigint as position,
          data->>'joinedAt' as joined_at, data->>'claimedAt' as claimed_at,
          data->>'claimedBy' is not null as claimed
        from fionova.waitlist
        where owner_id = '' and (? = '' or position(? in data->>'email') > 0)
        order by (data->>'position')::bigint
        """,
            (rs, i) ->
                new Entry(
                    rs.getLong("position"),
                    rs.getString("email"),
                    instant(rs.getString("joined_at")),
                    rs.getBoolean("claimed"),
                    instant(rs.getString("claimed_at"))),
            filter,
            filter);
    var status = waitlist.status();
    return new WaitlistPage(status.limit(), status.taken(), claimed(), entries);
  }

  private long claimed() {
    return number(
        jdbc.queryForObject(
            "select count(*) from fionova.waitlist"
                + " where owner_id = '' and data->>'claimedBy' is not null",
            Long.class));
  }

  private List<Count> counts(String sql) {
    return jdbc.query(sql, (rs, i) -> new Count(rs.getString("name"), rs.getLong("count")));
  }

  private static long number(Object value) {
    return value instanceof Number n ? n.longValue() : 0;
  }

  private static Instant instant(String value) {
    if (value == null || value.isBlank()) return null;
    try {
      return Instant.parse(value);
    } catch (java.time.format.DateTimeParseException e) {
      return null;
    }
  }
}
