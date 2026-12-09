-- Importazione degli estratti conto bancari (es. Revolut).
-- external_id: impronta univoca della riga dell'estratto, per non importarla due volte.
-- source_label: provenienza mostrata nell'app (es. "Revolut · Conto corrente").

alter table public.transactions
  add column if not exists external_id text,
  add column if not exists source_label text;

alter table public.transactions
  drop constraint if exists transactions_external_id_length_check;
alter table public.transactions
  add constraint transactions_external_id_length_check check (external_id is null or length(external_id) between 8 and 200);

alter table public.transactions
  drop constraint if exists transactions_source_label_length_check;
alter table public.transactions
  add constraint transactions_source_label_length_check check (source_label is null or length(source_label) <= 80);

-- Vincolo unico (non parziale) così l'app può usare "on conflict do nothing";
-- i valori NULL dei movimenti inseriti a mano non entrano in conflitto tra loro.
alter table public.transactions
  drop constraint if exists transactions_user_external_id_key;
alter table public.transactions
  add constraint transactions_user_external_id_key unique (user_id, external_id);
