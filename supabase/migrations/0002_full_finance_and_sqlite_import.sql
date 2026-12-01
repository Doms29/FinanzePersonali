-- Finanze Personali Cloud: estensione funzionale e importazione idempotente SQLite.
-- Additiva: non elimina tabelle o dati già esistenti.

alter table public.accounts
  add column if not exists notes text not null default '',
  add column if not exists updated_at timestamptz not null default now();

alter table public.transactions
  add column if not exists to_account_id uuid references public.accounts(id) on delete set null,
  add column if not exists recurring_rule_id uuid references public.recurring_rules(id) on delete set null,
  add column if not exists updated_at timestamptz not null default now();

alter table public.transactions drop constraint if exists transactions_type_check;
alter table public.transactions
  add constraint transactions_type_check check (type in ('income','expense','transfer'));

create index if not exists transactions_user_account_date_idx
  on public.transactions(user_id, account_id, occurred_on desc);
create index if not exists transactions_user_type_date_idx
  on public.transactions(user_id, type, occurred_on desc);
create unique index if not exists transactions_recurring_once_idx
  on public.transactions(recurring_rule_id, occurred_on)
  where recurring_rule_id is not null;

alter table public.recurring_rules
  add column if not exists to_account_id uuid references public.accounts(id) on delete set null,
  add column if not exists day_of_month integer not null default 1,
  add column if not exists start_date date,
  add column if not exists end_date date,
  add column if not exists last_generated_on date,
  add column if not exists notes text not null default '';

alter table public.recurring_rules drop constraint if exists recurring_rules_type_check;
alter table public.recurring_rules add constraint recurring_rules_type_check check (type in ('income','expense','transfer'));
alter table public.recurring_rules
  drop constraint if exists recurring_rules_day_of_month_check;
alter table public.recurring_rules
  add constraint recurring_rules_day_of_month_check check (day_of_month between 1 and 31);

alter table public.savings_goals
  add column if not exists notes text not null default '';

create table if not exists public.categories (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  name text not null,
  kind text not null default 'both' check (kind in ('income','expense','transfer','both')),
  color text not null default '#9cafc8',
  created_at timestamptz not null default now(),
  unique(user_id, name, kind)
);

create table if not exists public.import_batches (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  source_name text not null,
  source_sha256 text not null,
  status text not null default 'completed' check (status in ('completed','partial','failed')),
  imported_accounts integer not null default 0,
  imported_transactions integer not null default 0,
  imported_recurring integer not null default 0,
  imported_goals integer not null default 0,
  skipped_records integer not null default 0,
  created_at timestamptz not null default now()
);

create table if not exists public.legacy_import_map (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  source_table text not null,
  source_id text not null,
  target_id uuid not null,
  created_at timestamptz not null default now(),
  unique(user_id, source_table, source_id)
);

create index if not exists recurring_user_due_idx
  on public.recurring_rules(user_id, active, next_due);
create index if not exists categories_user_idx on public.categories(user_id, name);
create index if not exists legacy_import_user_idx on public.legacy_import_map(user_id, source_table);

alter table public.categories enable row level security;
alter table public.import_batches enable row level security;
alter table public.legacy_import_map enable row level security;

drop policy if exists categories_all_own on public.categories;
create policy categories_all_own on public.categories
  for all using (auth.uid() = user_id) with check (auth.uid() = user_id);
drop policy if exists import_batches_select_own on public.import_batches;
create policy import_batches_select_own on public.import_batches
  for select using (auth.uid() = user_id);
drop policy if exists legacy_import_map_select_own on public.legacy_import_map;
create policy legacy_import_map_select_own on public.legacy_import_map
  for select using (auth.uid() = user_id);

grant usage on schema public to authenticated;
grant select, insert, update, delete on public.accounts, public.transactions,
  public.recurring_rules, public.savings_goals, public.categories to authenticated;
grant select on public.import_batches, public.legacy_import_map to authenticated;

create or replace function public.import_legacy_sqlite(p_payload jsonb)
returns jsonb
language plpgsql
security definer
set search_path = pg_catalog, public
as $$
declare
  v_user uuid := auth.uid();
  v_batch uuid;
  v_item jsonb;
  v_source_id text;
  v_target uuid;
  v_account uuid;
  v_to_account uuid;
  v_rule uuid;
  v_kind text;
  v_name text;
  v_day integer;
  v_start date;
  v_end date;
  v_ref date;
  v_next date;
  v_last date;
  v_added_accounts integer := 0;
  v_added_transactions integer := 0;
  v_added_recurring integer := 0;
  v_added_goals integer := 0;
  v_skipped integer := 0;
  v_hash text;
  v_source text;
begin
  if v_user is null then
    raise exception 'Autenticazione richiesta per importare il database';
  end if;
  if jsonb_typeof(p_payload) <> 'object' then
    raise exception 'Formato di importazione non valido';
  end if;

  v_hash := coalesce(p_payload->>'sha256', 'not-provided');
  v_source := coalesce(nullif(p_payload->>'source_name',''), 'database SQLite');
  insert into public.import_batches(user_id, source_name, source_sha256, status)
  values(v_user, v_source, v_hash, 'completed')
  returning id into v_batch;

  -- 1) Conti, così i riferimenti dei movimenti e delle ricorrenze possono essere rimappati.
  for v_item in select value from jsonb_array_elements(coalesce(p_payload->'accounts','[]'::jsonb))
  loop
    v_source_id := v_item->>'id';
    if v_source_id is null or nullif(trim(v_item->>'name'),'') is null then
      raise exception 'Conto SQLite privo di ID o nome';
    end if;
    if exists(select 1 from public.legacy_import_map where user_id=v_user and source_table='accounts' and source_id=v_source_id) then
      v_skipped := v_skipped + 1;
      continue;
    end if;

    select id into v_target from public.accounts
      where user_id=v_user and lower(name)=lower(trim(v_item->>'name'))
      order by created_at limit 1;
    if v_target is null then
      insert into public.accounts(user_id, name, opening_balance, currency, notes)
      values(v_user, trim(v_item->>'name'), coalesce(nullif(v_item->>'opening','')::numeric,0), 'EUR', coalesce(v_item->>'notes',''))
      returning id into v_target;
      v_added_accounts := v_added_accounts + 1;
    else
      v_skipped := v_skipped + 1;
    end if;
    insert into public.legacy_import_map(user_id, source_table, source_id, target_id)
    values(v_user,'accounts',v_source_id,v_target);
  end loop;

  -- 2) Regole ricorrenti mensili della vecchia applicazione (giorno, inizio/fine e ultimo mese generato).
  for v_item in select value from jsonb_array_elements(coalesce(p_payload->'recurring','[]'::jsonb))
  loop
    v_source_id := v_item->>'id';
    if v_source_id is null then raise exception 'Ricorrenza SQLite priva di ID'; end if;
    if exists(select 1 from public.legacy_import_map where user_id=v_user and source_table='recurring' and source_id=v_source_id) then
      v_skipped := v_skipped + 1; continue;
    end if;

    v_account := null;
    if nullif(v_item->>'account_id','') is not null then
      select target_id into v_account from public.legacy_import_map
        where user_id=v_user and source_table='accounts' and source_id=v_item->>'account_id';
      if v_account is null then raise exception 'Conto non trovato per la ricorrenza %', v_source_id; end if;
    end if;

    v_kind := case lower(coalesce(v_item->>'kind',''))
      when 'entrata' then 'income' when 'income' then 'income' when 'incasso' then 'income'
      when 'uscita' then 'expense' when 'expense' then 'expense' when 'spesa' then 'expense' when 'pagamento' then 'expense'
      when 'giroconto' then 'transfer' when 'trasferimento' then 'transfer' when 'transfer' then 'transfer'
      else null end;
    if v_kind is null then raise exception 'Tipo ricorrenza non riconosciuto: %', coalesce(v_item->>'kind','(vuoto)'); end if;

    v_day := greatest(1, least(coalesce(nullif(v_item->>'day','')::integer,1),31));
    v_start := to_date(coalesce(v_item->>'start_month',to_char(current_date,'YYYY-MM')) || '-01','YYYY-MM-DD');
    v_end := case when coalesce(v_item->>'end_month','') ~ '^\d{4}-\d{2}$'
      then (to_date(v_item->>'end_month' || '-01','YYYY-MM-DD') + interval '1 month - 1 day')::date else null end;
    if coalesce(v_item->>'last_generated','') ~ '^\d{4}-\d{2}$' then
      v_ref := (to_date(v_item->>'last_generated' || '-01','YYYY-MM-DD') + interval '1 month')::date;
    else
      v_ref := v_start;
    end if;
    v_next := date_trunc('month',v_ref)::date
      + (least(v_day, extract(day from (date_trunc('month',v_ref) + interval '1 month - 1 day'))::integer)-1);

    insert into public.recurring_rules(user_id, account_id, to_account_id, description, amount, type, category,
      frequency, next_due, active, day_of_month, start_date, end_date, last_generated_on, notes)
    values(v_user, v_account, null, coalesce(v_item->>'description',''), (v_item->>'amount')::numeric,
      v_kind, coalesce(v_item->>'category','Altro'), 'monthly', v_next,
      coalesce((v_item->>'active')::boolean,true) and (v_end is null or v_next <= v_end), v_day, v_start, v_end,
      case when coalesce(v_item->>'last_generated','') ~ '^\d{4}-\d{2}$'
        then (to_date(v_item->>'last_generated' || '-01','YYYY-MM-DD') + interval '1 month - 1 day')::date else null end,
      '')
    returning id into v_target;
    insert into public.legacy_import_map(user_id, source_table, source_id, target_id)
    values(v_user,'recurring',v_source_id,v_target);
    v_added_recurring := v_added_recurring + 1;
    if nullif(v_item->>'category','') is not null then
      insert into public.categories(user_id,name,kind)
      values(v_user,trim(v_item->>'category'),case when v_kind='transfer' then 'transfer' else v_kind end)
      on conflict(user_id,name,kind) do nothing;
    end if;
  end loop;

  -- 3) Obiettivi.
  for v_item in select value from jsonb_array_elements(coalesce(p_payload->'goals','[]'::jsonb))
  loop
    v_source_id := v_item->>'id';
    if v_source_id is null then raise exception 'Obiettivo SQLite privo di ID'; end if;
    if exists(select 1 from public.legacy_import_map where user_id=v_user and source_table='goals' and source_id=v_source_id) then
      v_skipped := v_skipped + 1; continue;
    end if;
    insert into public.savings_goals(user_id,name,target_amount,current_amount,target_date,notes)
    values(v_user,trim(v_item->>'name'),(v_item->>'target')::numeric,
      coalesce(nullif(v_item->>'saved','')::numeric,0),
      case when coalesce(v_item->>'deadline','') ~ '^\d{4}-\d{2}-\d{2}$' then (v_item->>'deadline')::date else null end,
      coalesce(v_item->>'notes',''))
    returning id into v_target;
    insert into public.legacy_import_map(user_id,source_table,source_id,target_id)
    values(v_user,'goals',v_source_id,v_target);
    v_added_goals := v_added_goals + 1;
  end loop;

  -- 4) Movimenti: vengono conservate data, descrizione, categoria, conto, trasferimento e collegamento ricorrenza.
  for v_item in select value from jsonb_array_elements(coalesce(p_payload->'transactions','[]'::jsonb))
  loop
    v_source_id := v_item->>'id';
    if v_source_id is null then raise exception 'Movimento SQLite privo di ID'; end if;
    if exists(select 1 from public.legacy_import_map where user_id=v_user and source_table='transactions' and source_id=v_source_id) then
      v_skipped := v_skipped + 1; continue;
    end if;

    v_kind := case lower(coalesce(v_item->>'kind',''))
      when 'entrata' then 'income' when 'income' then 'income' when 'incasso' then 'income'
      when 'uscita' then 'expense' when 'expense' then 'expense' when 'spesa' then 'expense' when 'pagamento' then 'expense'
      when 'giroconto' then 'transfer' when 'trasferimento' then 'transfer' when 'transfer' then 'transfer'
      else null end;
    if v_kind is null then raise exception 'Tipo movimento non riconosciuto: %', coalesce(v_item->>'kind','(vuoto)'); end if;

    v_account := null; v_to_account := null; v_rule := null;
    if nullif(v_item->>'account_id','') is not null then
      select target_id into v_account from public.legacy_import_map
        where user_id=v_user and source_table='accounts' and source_id=v_item->>'account_id';
      if v_account is null then raise exception 'Conto origine non trovato per il movimento %', v_source_id; end if;
    end if;
    if nullif(v_item->>'to_account_id','') is not null then
      select target_id into v_to_account from public.legacy_import_map
        where user_id=v_user and source_table='accounts' and source_id=v_item->>'to_account_id';
      if v_to_account is null then raise exception 'Conto destinazione non trovato per il movimento %', v_source_id; end if;
    end if;
    if nullif(v_item->>'recurring_id','') is not null then
      select target_id into v_rule from public.legacy_import_map
        where user_id=v_user and source_table='recurring' and source_id=v_item->>'recurring_id';
    end if;

    insert into public.transactions(user_id, account_id, to_account_id, recurring_rule_id,
      description, amount, type, category, occurred_on, created_at)
    values(v_user, v_account, v_to_account, v_rule, coalesce(v_item->>'description',''),
      (v_item->>'amount')::numeric, v_kind, coalesce(v_item->>'category','Altro'),
      (v_item->>'tx_date')::date,
      case when coalesce(v_item->>'created_at','') <> '' then (v_item->>'created_at')::timestamptz else now() end)
    returning id into v_target;
    insert into public.legacy_import_map(user_id,source_table,source_id,target_id)
    values(v_user,'transactions',v_source_id,v_target);
    v_added_transactions := v_added_transactions + 1;

    if nullif(v_item->>'category','') is not null then
      insert into public.categories(user_id,name,kind)
      values(v_user,trim(v_item->>'category'),case when v_kind='transfer' then 'transfer' else v_kind end)
      on conflict(user_id,name,kind) do nothing;
    end if;
  end loop;

  update public.import_batches set
    imported_accounts=v_added_accounts, imported_transactions=v_added_transactions,
    imported_recurring=v_added_recurring, imported_goals=v_added_goals,
    skipped_records=v_skipped
  where id=v_batch;

  return jsonb_build_object(
    'batch_id',v_batch,
    'accounts',v_added_accounts,
    'transactions',v_added_transactions,
    'recurring',v_added_recurring,
    'goals',v_added_goals,
    'skipped',v_skipped
  );
end;
$$;

revoke all on function public.import_legacy_sqlite(jsonb) from public;
grant execute on function public.import_legacy_sqlite(jsonb) to authenticated;
