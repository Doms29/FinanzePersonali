-- Preserve the existing category text while adding an owner-safe relationship.
alter table public.transactions
  add column if not exists category_id uuid;

create unique index if not exists categories_id_user_id_uidx
  on public.categories(id, user_id);

update public.transactions as transactions
set category_id = categories.id
from public.categories as categories
where transactions.category_id is null
  and transactions.category is not null
  and lower(trim(transactions.category)) = lower(trim(categories.name))
  and transactions.user_id = categories.user_id;

alter table public.transactions
  add constraint transactions_category_owner_fkey
  foreign key (category_id, user_id)
  references public.categories(id, user_id)
  on delete set null (category_id);

create index if not exists transactions_user_category_date_idx
  on public.transactions(user_id, category_id, occurred_on desc);
