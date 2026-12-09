-- Budget mensili per categoria di uscita.
-- Un budget per categoria e per utente; l'importo vale per ogni mese di calendario.

create table if not exists public.budgets (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null default auth.uid() references auth.users(id) on delete cascade,
  category_id uuid not null,
  amount numeric(14,2) not null check (amount > 0),
  currency char(3) not null default 'EUR' check (currency in ('EUR', 'USD')),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  -- La categoria deve appartenere allo stesso utente; se viene eliminata, sparisce anche il budget.
  constraint budgets_category_owner_fkey foreign key (category_id, user_id)
    references public.categories(id, user_id) on delete cascade,
  constraint budgets_user_category_key unique (user_id, category_id)
);

create or replace function public.touch_budget_updated_at()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
  new.updated_at := now();
  return new;
end;
$$;

drop trigger if exists budgets_touch_updated_at on public.budgets;
create trigger budgets_touch_updated_at
before update on public.budgets
for each row execute function public.touch_budget_updated_at();

alter table public.budgets enable row level security;
drop policy if exists budgets_all_own on public.budgets;
create policy budgets_all_own on public.budgets
  for all to authenticated
  using ((select auth.uid()) = user_id)
  with check ((select auth.uid()) = user_id);

revoke all on public.budgets from anon;
grant select, insert, update, delete on public.budgets to authenticated;
