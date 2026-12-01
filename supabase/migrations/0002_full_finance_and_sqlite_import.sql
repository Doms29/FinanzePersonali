-- Finanze Personali Cloud v2: schema completo e compatibile con SQLite desktop 3.x.
-- Migrazione additiva: preserva tabelle e movimenti già presenti.

alter table public.accounts
  add column if not exists notes text not null default '',
  add column if not exists legacy_source_id bigint;
create unique index if not exists accounts_user_legacy_source_uidx
  on public.accounts(user_id, legacy_source_id) where legacy_source_id is not null;
create unique index if not exists accounts_user_name_lower_uidx
  on public.accounts(user_id,lower(name));

alter table public.transactions
  add column if not exists to_account_id uuid references public.accounts(id) on delete set null,
  add column if not exists recurring_rule_id uuid references public.recurring_rules(id) on delete set null,
  add column if not exists legacy_source_id bigint;
alter table public.transactions drop constraint if exists transactions_type_check;
alter table public.transactions add constraint transactions_type_check check (type in ('income','expense','transfer'));
alter table public.transactions drop constraint if exists transactions_transfer_accounts_check;
alter table public.transactions add constraint transactions_transfer_accounts_check check (
  (type='transfer' and account_id is not null and to_account_id is not null and account_id<>to_account_id)
  or (type in ('income','expense') and to_account_id is null)
);
create unique index if not exists transactions_user_legacy_source_uidx
  on public.transactions(user_id, legacy_source_id) where legacy_source_id is not null;
create index if not exists transactions_user_account_date_idx
  on public.transactions(user_id,account_id,occurred_on desc);
create unique index if not exists transactions_recurring_once_uidx
  on public.transactions(recurring_rule_id,occurred_on) where recurring_rule_id is not null;

alter table public.recurring_rules
  add column if not exists to_account_id uuid references public.accounts(id) on delete set null,
  add column if not exists day_of_month smallint not null default 1,
  add column if not exists start_month date not null default date_trunc('month',current_date)::date,
  add column if not exists end_month date,
  add column if not exists last_generated_month date,
  add column if not exists start_date date,
  add column if not exists end_date date,
  add column if not exists last_generated_on date,
  add column if not exists notes text not null default '',
  add column if not exists legacy_source_id bigint;
alter table public.recurring_rules drop constraint if exists recurring_rules_frequency_check;
alter table public.recurring_rules add constraint recurring_rules_frequency_check check (frequency in ('weekly','monthly','yearly'));
alter table public.recurring_rules drop constraint if exists recurring_rules_type_check;
alter table public.recurring_rules add constraint recurring_rules_type_check check (type in ('income','expense','transfer'));
alter table public.recurring_rules drop constraint if exists recurring_rules_day_of_month_check;
alter table public.recurring_rules add constraint recurring_rules_day_of_month_check check (day_of_month between 1 and 31);
alter table public.recurring_rules drop constraint if exists recurring_rules_transfer_accounts_check;
alter table public.recurring_rules add constraint recurring_rules_transfer_accounts_check check (
  (type='transfer' and account_id is not null and to_account_id is not null and account_id<>to_account_id)
  or (type in ('income','expense') and to_account_id is null)
);
create unique index if not exists recurring_rules_user_legacy_source_uidx
  on public.recurring_rules(user_id,legacy_source_id) where legacy_source_id is not null;

alter table public.savings_goals
  add column if not exists notes text not null default '',
  add column if not exists legacy_source_id bigint;
create unique index if not exists savings_goals_user_legacy_source_uidx
  on public.savings_goals(user_id,legacy_source_id) where legacy_source_id is not null;

create table if not exists public.categories (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  name text not null,
  kind text not null default 'both' check (kind in ('income','expense','transfer','both')),
  color text not null default '#9aa7b8',
  created_at timestamptz not null default now()
);
create unique index if not exists categories_user_name_lower_uidx
  on public.categories(user_id,lower(name));

create table if not exists public.legacy_imports (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  file_name text not null,
  file_sha256 text not null,
  imported_counts jsonb not null default '{}'::jsonb,
  status text not null default 'completed' check (status in ('in_progress','completed','failed')),
  created_at timestamptz not null default now(),
  unique(user_id,file_sha256)
);

alter table public.profiles enable row level security;
alter table public.accounts enable row level security;
alter table public.transactions enable row level security;
alter table public.recurring_rules enable row level security;
alter table public.savings_goals enable row level security;
alter table public.categories enable row level security;
alter table public.legacy_imports enable row level security;

drop policy if exists profiles_select_own on public.profiles;
drop policy if exists profiles_insert_own on public.profiles;
drop policy if exists profiles_update_own on public.profiles;
create policy profiles_select_own on public.profiles for select to authenticated using ((select auth.uid())=id);
create policy profiles_insert_own on public.profiles for insert to authenticated with check ((select auth.uid())=id);
create policy profiles_update_own on public.profiles for update to authenticated using ((select auth.uid())=id) with check ((select auth.uid())=id);

drop policy if exists accounts_all_own on public.accounts;
create policy accounts_all_own on public.accounts for all to authenticated using ((select auth.uid())=user_id) with check ((select auth.uid())=user_id);
drop policy if exists transactions_all_own on public.transactions;
create policy transactions_all_own on public.transactions for all to authenticated using ((select auth.uid())=user_id) with check ((select auth.uid())=user_id);
drop policy if exists recurring_all_own on public.recurring_rules;
create policy recurring_all_own on public.recurring_rules for all to authenticated using ((select auth.uid())=user_id) with check ((select auth.uid())=user_id);
drop policy if exists goals_all_own on public.savings_goals;
create policy goals_all_own on public.savings_goals for all to authenticated using ((select auth.uid())=user_id) with check ((select auth.uid())=user_id);
drop policy if exists categories_all_own on public.categories;
create policy categories_all_own on public.categories for all to authenticated using ((select auth.uid())=user_id) with check ((select auth.uid())=user_id);
drop policy if exists legacy_imports_select_own on public.legacy_imports;
drop policy if exists legacy_imports_insert_own on public.legacy_imports;
drop policy if exists legacy_imports_update_own on public.legacy_imports;
create policy legacy_imports_select_own on public.legacy_imports for select to authenticated using ((select auth.uid())=user_id);
create policy legacy_imports_insert_own on public.legacy_imports for insert to authenticated with check ((select auth.uid())=user_id);
create policy legacy_imports_update_own on public.legacy_imports for update to authenticated using ((select auth.uid())=user_id) with check ((select auth.uid())=user_id);

revoke all on table public.profiles,public.accounts,public.transactions,public.recurring_rules,public.savings_goals,public.categories,public.legacy_imports from anon;
grant usage on schema public to authenticated;
grant select,insert,update on public.profiles to authenticated;
grant select,insert,update,delete on public.accounts,public.transactions,public.recurring_rules,public.savings_goals,public.categories to authenticated;
grant select,insert,update on public.legacy_imports to authenticated;

revoke execute on function public.handle_new_user() from public,anon,authenticated;
