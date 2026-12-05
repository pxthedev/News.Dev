package br.com.radar.common;

import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Apaga credenciais vencidas e entregas expiradas (substitui o TTL do Firestore).
 *
 * <p>Cada renovação de acesso cria uma sessão nova e revoga a anterior, então a tabela de sessões
 * cresce rápido com muitos leitores. As sessões giradas só servem durante a janela de reuso da
 * troca de refresh token; depois disso saem junto com o refresh token delas, em lotes, até
 * acabarem.
 */
@Component
public class RetentionWorker {
  private static final Logger log = LoggerFactory.getLogger(RetentionWorker.class);
  private static final int BATCH = 1000;
  private static final int MAX_BATCHES = 200;

  private final JdbcTemplate jdbc;
  private final long rotatedRetentionSeconds;

  public RetentionWorker(
      JdbcTemplate jdbc, @Value("${radar.security.refresh-reuse-seconds:600}") long reuseSeconds) {
    this.jdbc = jdbc;
    // Margem sobre a janela de reuso: a sessão girada ainda responde a uma troca repetida.
    this.rotatedRetentionSeconds = Math.max(3600, reuseSeconds * 2);
  }

  @Scheduled(
      fixedDelayString = "${radar.maintenance.delay-ms:900000}",
      initialDelayString = "${radar.maintenance.initial-delay-ms:60000}")
  public void clean() {
    // Giradas/encerradas: índice parcial sessions_revoked_updated (V5).
    long rotated =
        drainSessions(
            "(data->>'revoked') = 'true' and updated_at < now() - ? * interval '1 second'",
            rotatedRetentionSeconds);
    // Vencidas: o texto ISO-8601 de largura fixa ordena como a data (índice sessions_expiry_c).
    long expired =
        drainSessions("(data->>'expiresAt') collate \"C\" < ?", PostgresStore.text(Instant.now()));
    for (String table : java.util.List.of("password_resets", "outbox"))
      drain(
          "delete from fionova."
              + table
              + " where (owner_id,id) in (select owner_id,id from fionova."
              + table
              + " where (data->>'expiresAt')::timestamptz < now() limit ?)");
    if (rotated + expired > 0)
      log.info("Limpeza de sessões: {} giradas/encerradas, {} vencidas.", rotated, expired);
  }

  /** Apaga sessões em lotes e, no mesmo comando, os refresh tokens delas. */
  private long drainSessions(String condition, Object parameter) {
    String sql =
        """
        with gone as (
          delete from fionova.sessions where (owner_id, id) in (
            select owner_id, id from fionova.sessions where owner_id = '' and (%s) limit ?)
          returning data->>'refreshHash' as refresh_hash),
        tokens as (
          delete from fionova.refresh_tokens
          where owner_id = '' and id in (select refresh_hash from gone))
        select count(*) from gone
        """
            .formatted(condition);
    long total = 0;
    for (int i = 0; i < MAX_BATCHES; i++) {
      Long n = jdbc.queryForObject(sql, Long.class, parameter, BATCH);
      total += n == null ? 0 : n;
      if (n == null || n < BATCH) break;
    }
    return total;
  }

  /**
   * Varre órfãos antigos (refresh tokens cuja sessão já foi apagada por versões anteriores). Roda
   * uma vez por dia para não varrer a tabela inteira a cada ciclo.
   */
  @Scheduled(
      fixedDelayString = "${radar.maintenance.orphans-delay-ms:86400000}",
      initialDelayString = "${radar.maintenance.orphans-initial-delay-ms:300000}")
  public void orphans() {
    drain(
        """
        delete from fionova.refresh_tokens where (owner_id, id) in (
          select r.owner_id, r.id from fionova.refresh_tokens r
          where r.owner_id = '' and not exists (
            select 1 from fionova.sessions s where s.owner_id = '' and s.id = r.data->>'sessionId')
          limit ?)
        """);
  }

  private long drain(String sql) {
    long total = 0;
    for (int i = 0; i < MAX_BATCHES; i++) {
      int n = jdbc.update(sql, BATCH);
      total += n;
      if (n < BATCH) break;
    }
    return total;
  }
}
