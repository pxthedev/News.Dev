-- Limpeza de sessões sem varrer a tabela: cada renovação de acesso gira (revoga) a sessão
-- anterior, então a maior parte das linhas é de sessões giradas.
create index if not exists sessions_revoked_updated
  on fionova.sessions (updated_at) where (data->>'revoked') = 'true';
-- expiresAt é gravado em ISO-8601 UTC de largura fixa (9 casas): com collation "C" a ordem do
-- texto é a ordem da data, e o índice atende "vencidas antes de agora".
create index if not exists sessions_expiry_c
  on fionova.sessions (((data->>'expiresAt') collate "C"));
