-- Add supported currencies without changing the amount or currency of saved data.
alter table public.accounts
  drop constraint if exists accounts_currency_supported_check;
alter table public.accounts
  add constraint accounts_currency_supported_check check (currency in ('EUR', 'USD'));

alter table public.transactions
  add column if not exists currency char(3) not null default 'EUR';
update public.transactions t
set currency = a.currency
from public.accounts a
where t.account_id = a.id and t.currency = 'EUR' and a.currency = 'USD';
alter table public.transactions
  drop constraint if exists transactions_currency_supported_check;
alter table public.transactions
  add constraint transactions_currency_supported_check check (currency in ('EUR', 'USD'));

alter table public.recurring_rules
  add column if not exists currency char(3) not null default 'EUR';
update public.recurring_rules r
set currency = a.currency
from public.accounts a
where r.account_id = a.id and r.currency = 'EUR' and a.currency = 'USD';
alter table public.recurring_rules
  drop constraint if exists recurring_rules_currency_supported_check;
alter table public.recurring_rules
  add constraint recurring_rules_currency_supported_check check (currency in ('EUR', 'USD'));

alter table public.savings_goals
  add column if not exists currency char(3) not null default 'EUR';
alter table public.savings_goals
  drop constraint if exists savings_goals_currency_supported_check;
alter table public.savings_goals
  add constraint savings_goals_currency_supported_check check (currency in ('EUR', 'USD'));

create or replace function public.sync_financial_record_currency()
returns trigger
language plpgsql
set search_path = ''
as $$
declare
  source_currency char(3);
  destination_currency char(3);
begin
  if new.account_id is not null then
    select a.currency into source_currency
    from public.accounts a
    where a.id = new.account_id and a.user_id = new.user_id;
    if source_currency is not null then
      new.currency := source_currency;
    end if;
  end if;

  if new.type = 'transfer' and new.to_account_id is not null then
    select a.currency into destination_currency
    from public.accounts a
    where a.id = new.to_account_id and a.user_id = new.user_id;
    if source_currency is distinct from destination_currency then
      raise exception 'Transfers between different currencies are not supported yet.';
    end if;
  end if;
  return new;
end;
$$;

drop trigger if exists transactions_sync_currency on public.transactions;
create trigger transactions_sync_currency
before insert or update of account_id, to_account_id, currency, type on public.transactions
for each row execute function public.sync_financial_record_currency();

drop trigger if exists recurring_rules_sync_currency on public.recurring_rules;
create trigger recurring_rules_sync_currency
before insert or update of account_id, to_account_id, currency, type on public.recurring_rules
for each row execute function public.sync_financial_record_currency();
