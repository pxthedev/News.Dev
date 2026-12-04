-- Lista de espera da Comunidade. Os primeiros inscritos (limite em WAITLIST_LIMIT, padrão 1000)
-- ganham o selo de fundador ao criar a conta no app com o mesmo email.
create table if not exists fionova.waitlist (
  owner_id text not null default '',
  id text not null check (length(id) between 1 and 1500 and position('/' in id) = 0),
  data jsonb not null check (jsonb_typeof(data) = 'object'),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  primary key (owner_id, id)
);
alter table fionova.waitlist enable row level security;
revoke all on fionova.waitlist from public;
