-- Spese (o entrate) divise su più categorie.
-- splits: null = movimento con una sola categoria (come prima); altrimenti un elenco JSON di parti
--   [{"category": "Spesa", "category_id": "<uuid o null>", "amount": 40.00}, ...]
-- con 2-10 parti, importi positivi con al massimo 2 decimali e somma uguale all'importo del movimento.
-- Le colonne category/category_id restano valorizzate con la parte più grande (per le versioni vecchie delle app).
-- I giroconti non si dividono.

create or replace function public.valid_transaction_splits(p_splits jsonb, p_amount numeric, p_type text)
returns boolean
language sql
immutable
set search_path = ''
as $$
  select case
    when p_splits is null then true
    when p_type = 'transfer' or jsonb_typeof(p_splits) <> 'array' then false
    when jsonb_array_length(p_splits) not between 2 and 10 then false
    else coalesce((
      select bool_and(
               jsonb_typeof(part) = 'object'
               and jsonb_typeof(part -> 'amount') = 'number'
               and (part ->> 'amount')::numeric > 0
               and (part ->> 'amount')::numeric = round((part ->> 'amount')::numeric, 2)
               and jsonb_typeof(part -> 'category') = 'string'
               and length(btrim(part ->> 'category')) between 1 and 80
               and (part -> 'category_id' is null or jsonb_typeof(part -> 'category_id') in ('string', 'null'))
             )
             and sum((part ->> 'amount')::numeric) = p_amount
      from jsonb_array_elements(p_splits) as part
    ), false)
  end
$$;

alter table public.transactions
  add column if not exists splits jsonb;

alter table public.transactions
  drop constraint if exists transactions_splits_check;
alter table public.transactions
  add constraint transactions_splits_check check (public.valid_transaction_splits(splits, amount, type));

-- Se un'app che non conosce le parti cambia importo o tipo di un movimento diviso (senza toccare splits),
-- la divisione non è più valida: la si toglie invece di rifiutare la modifica.
create or replace function public.clear_stale_transaction_splits()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
  if new.splits is not null
     and new.splits is not distinct from old.splits
     and not public.valid_transaction_splits(new.splits, new.amount, new.type) then
    new.splits := null;
  end if;
  return new;
end;
$$;

drop trigger if exists transactions_clear_stale_splits on public.transactions;
create trigger transactions_clear_stale_splits
  before update on public.transactions
  for each row execute function public.clear_stale_transaction_splits();

revoke all on function public.valid_transaction_splits(jsonb, numeric, text) from public, anon;
grant execute on function public.valid_transaction_splits(jsonb, numeric, text) to authenticated, service_role;
revoke all on function public.clear_stale_transaction_splits() from public, anon;
