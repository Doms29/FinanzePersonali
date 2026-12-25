-- Versione 3.0. Migrazione solo additiva: le versioni vecchie di sito e app continuano a funzionare.
-- 1. Sottocategorie (due livelli) e icona della categoria.
-- 2. Rinominare una categoria aggiorna anche il nome scritto nei movimenti e nelle ricorrenze.
-- 3. Cestino: i movimenti eliminati restano recuperabili per 30 giorni.
-- 4. Soldi con le persone: debiti e crediti, con i movimenti che li saldano.
-- 5. Ricorrenze "a fette": la spesa annuale si mette da parte un po' alla volta.
-- 6. updated_at dei movimenti aggiornato davvero a ogni modifica.

-- 1. Sottocategorie -------------------------------------------------------------------------------
alter table public.categories
  add column if not exists parent_id uuid,
  add column if not exists icon text;

alter table public.categories drop constraint if exists categories_icon_length_check;
alter table public.categories
  add constraint categories_icon_length_check check (icon is null or length(icon) between 1 and 40);

-- La categoria madre è sempre dello stesso utente. Se viene eliminata, le figlie diventano principali.
alter table public.categories drop constraint if exists categories_parent_owner_fkey;
alter table public.categories
  add constraint categories_parent_owner_fkey foreign key (parent_id, user_id)
  references public.categories(id, user_id) on delete set null (parent_id);

create index if not exists categories_user_parent_idx on public.categories(user_id, parent_id);

create or replace function public.check_category_parent()
returns trigger
language plpgsql
set search_path = ''
as $$
declare
  v_grandparent uuid;
begin
  if new.parent_id is null then return new; end if;
  if new.parent_id = new.id then
    raise exception 'Una categoria non può contenere sé stessa.';
  end if;
  select c.parent_id into v_grandparent from public.categories c
  where c.id = new.parent_id and c.user_id = new.user_id;
  if v_grandparent is not null then
    raise exception 'Le sottocategorie non possono avere altre sottocategorie.';
  end if;
  if exists (select 1 from public.categories c where c.parent_id = new.id) then
    raise exception 'Questa categoria ha delle sottocategorie: spostale prima.';
  end if;
  return new;
end;
$$;

drop trigger if exists categories_check_parent on public.categories;
create trigger categories_check_parent
  before insert or update of parent_id on public.categories
  for each row execute function public.check_category_parent();

-- 2. Nome della categoria -------------------------------------------------------------------------
create or replace function public.propagate_category_name()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
  update public.transactions t set category = new.name
  where t.user_id = new.user_id and t.category_id = new.id and t.category is distinct from new.name;

  update public.transactions t
  set splits = (
    select jsonb_agg(case when part ->> 'category_id' = new.id::text
                          then jsonb_set(part, '{category}', to_jsonb(new.name)) else part end order by position)
    from jsonb_array_elements(t.splits) with ordinality as parts(part, position)
  )
  where t.user_id = new.user_id and t.splits is not null
    and t.splits @> jsonb_build_array(jsonb_build_object('category_id', new.id::text));

  update public.recurring_rules r set category = new.name
  where r.user_id = new.user_id and lower(r.category) = lower(old.name);
  return null;
end;
$$;

drop trigger if exists categories_propagate_name on public.categories;
create trigger categories_propagate_name
  after update of name on public.categories
  for each row when (old.name is distinct from new.name)
  execute function public.propagate_category_name();

-- 3. Cestino --------------------------------------------------------------------------------------
create table if not exists public.deleted_transactions (
  id uuid primary key,
  user_id uuid not null references auth.users(id) on delete cascade,
  payload jsonb not null,
  deleted_at timestamptz not null default now()
);
create index if not exists deleted_transactions_user_date_idx
  on public.deleted_transactions(user_id, deleted_at desc);

alter table public.deleted_transactions enable row level security;
drop policy if exists deleted_transactions_select_own on public.deleted_transactions;
create policy deleted_transactions_select_own on public.deleted_transactions
  for select to authenticated using ((select auth.uid()) = user_id);
drop policy if exists deleted_transactions_delete_own on public.deleted_transactions;
create policy deleted_transactions_delete_own on public.deleted_transactions
  for delete to authenticated using ((select auth.uid()) = user_id);
-- Nel cestino scrive solo il trigger qui sotto.
revoke all on public.deleted_transactions from anon, authenticated;
grant select, delete on public.deleted_transactions to authenticated;

create or replace function public.keep_deleted_transaction()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  -- Se si sta eliminando l'intero account non c'è niente da conservare.
  if exists (select 1 from auth.users u where u.id = old.user_id) then
    insert into public.deleted_transactions (id, user_id, payload, deleted_at)
    values (old.id, old.user_id, to_jsonb(old), now())
    on conflict (id) do update set payload = excluded.payload, deleted_at = excluded.deleted_at
      where public.deleted_transactions.user_id = excluded.user_id;
  end if;
  return null;
end;
$$;

-- "Annulla" reinserisce la stessa riga: in quel caso non deve restare anche nel cestino.
create or replace function public.forget_restored_transaction()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  delete from public.deleted_transactions d where d.id = new.id and d.user_id = new.user_id;
  return null;
end;
$$;

revoke all on function public.keep_deleted_transaction() from public, anon, authenticated;
revoke all on function public.forget_restored_transaction() from public, anon, authenticated;

drop trigger if exists transactions_keep_deleted on public.transactions;
create trigger transactions_keep_deleted
  after delete on public.transactions
  for each row execute function public.keep_deleted_transaction();
drop trigger if exists transactions_forget_restored on public.transactions;
create trigger transactions_forget_restored
  after insert on public.transactions
  for each row execute function public.forget_restored_transaction();

-- 4. Soldi con le persone -------------------------------------------------------------------------
create table if not exists public.person_debts (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null default auth.uid() references auth.users(id) on delete cascade,
  person text not null check (length(btrim(person)) between 1 and 80),
  -- i_owe: devo io dei soldi; they_owe: li devono a me.
  direction text not null check (direction in ('i_owe', 'they_owe')),
  amount numeric(14,2) not null check (amount > 0),
  currency char(3) not null default 'EUR' check (currency in ('EUR', 'USD')),
  notes text not null default '',
  created_at timestamptz not null default now(),
  constraint person_debts_id_user_key unique (id, user_id)
);
create index if not exists person_debts_user_idx on public.person_debts(user_id, created_at desc);

alter table public.person_debts enable row level security;
drop policy if exists person_debts_all_own on public.person_debts;
create policy person_debts_all_own on public.person_debts
  for all to authenticated
  using ((select auth.uid()) = user_id)
  with check ((select auth.uid()) = user_id);
revoke all on public.person_debts from anon;
grant select, insert, update, delete on public.person_debts to authenticated;

-- Il movimento che restituisce (in tutto o in parte) quei soldi.
alter table public.transactions add column if not exists person_debt_id uuid;
alter table public.transactions drop constraint if exists transactions_person_debt_owner_fkey;
alter table public.transactions
  add constraint transactions_person_debt_owner_fkey foreign key (person_debt_id, user_id)
  references public.person_debts(id, user_id) on delete set null (person_debt_id);
create index if not exists transactions_person_debt_idx
  on public.transactions(person_debt_id) where person_debt_id is not null;

-- Recupero dal cestino. I collegamenti a cose eliminate nel frattempo vengono tolti.
create or replace function public.restore_transaction(p_id uuid)
returns void
language plpgsql
security invoker
set search_path = ''
as $$
declare
  v_uid uuid := auth.uid();
  v_payload jsonb;
  v_row public.transactions%rowtype;
begin
  if v_uid is null then raise exception 'Accesso richiesto.'; end if;
  select d.payload into v_payload from public.deleted_transactions d where d.id = p_id and d.user_id = v_uid;
  if not found then raise exception 'Movimento non più nel cestino.'; end if;

  v_row := jsonb_populate_record(null::public.transactions, v_payload);
  v_row.user_id := v_uid;
  v_row.is_adjustment := coalesce(v_row.is_adjustment, false);
  if not exists (select 1 from public.accounts a where a.id = v_row.account_id and a.user_id = v_uid) then v_row.account_id := null; end if;
  if not exists (select 1 from public.accounts a where a.id = v_row.to_account_id and a.user_id = v_uid) then v_row.to_account_id := null; end if;
  if not exists (select 1 from public.categories c where c.id = v_row.category_id and c.user_id = v_uid) then v_row.category_id := null; end if;
  if not exists (select 1 from public.recurring_rules r where r.id = v_row.recurring_rule_id and r.user_id = v_uid) then v_row.recurring_rule_id := null; end if;
  if not exists (select 1 from public.person_debts p where p.id = v_row.person_debt_id and p.user_id = v_uid) then v_row.person_debt_id := null; end if;
  if v_row.type = 'transfer' and (v_row.account_id is null or v_row.to_account_id is null) then
    raise exception 'Uno dei due conti non esiste più: questo giroconto non si può recuperare.';
  end if;

  begin
    insert into public.transactions select v_row.*;
  exception when unique_violation then
    raise exception 'Questo movimento è già presente.';
  end;
end;
$$;
revoke all on function public.restore_transaction(uuid) from public, anon;
grant execute on function public.restore_transaction(uuid) to authenticated;

-- 5. Ricorrenze "a fette" -------------------------------------------------------------------------
alter table public.recurring_rules
  add column if not exists spread_monthly boolean not null default false;

-- 6. Data dell'ultima modifica --------------------------------------------------------------------
create or replace function public.touch_transaction_updated_at()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
  new.updated_at := now();
  return new;
end;
$$;
drop trigger if exists transactions_touch_updated_at on public.transactions;
create trigger transactions_touch_updated_at
  before update on public.transactions
  for each row execute function public.touch_transaction_updated_at();

-- Pulizia giornaliera. Sito e app mostrano 30 giorni; qualche giorno in più lascia loro il tempo
-- di cancellare anche la foto dello scontrino.
select cron.unschedule(jobid) from cron.job where jobname = 'purge-deleted-transactions';
select cron.schedule('purge-deleted-transactions', '20 3 * * *',
  $job$delete from public.deleted_transactions where deleted_at < now() - interval '40 days'$job$);
