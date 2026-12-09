-- Foto degli scontrini allegate ai movimenti.
-- receipt_path: percorso del file nel bucket privato "receipts", sempre nella cartella dell'utente
-- ("<user_id>/<nome>.jpg"). Il file si apre solo con un accesso autenticato o un link firmato temporaneo.

alter table public.transactions
  add column if not exists receipt_path text;

alter table public.transactions
  drop constraint if exists transactions_receipt_path_check;
alter table public.transactions
  add constraint transactions_receipt_path_check check (
    receipt_path is null
    or (length(receipt_path) <= 200 and split_part(receipt_path, '/', 1) = user_id::text)
  );

-- Bucket privato: massimo 5 MB per file, solo immagini.
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('receipts', 'receipts', false, 5242880, array['image/jpeg', 'image/png', 'image/webp'])
on conflict (id) do update
  set public = false,
      file_size_limit = excluded.file_size_limit,
      allowed_mime_types = excluded.allowed_mime_types;

-- Ogni utente vede e modifica solo i file nella propria cartella (<user_id>/...).
drop policy if exists "receipts_select_own" on storage.objects;
create policy "receipts_select_own" on storage.objects
  for select to authenticated
  using (bucket_id = 'receipts' and (storage.foldername(name))[1] = (select auth.uid())::text);

drop policy if exists "receipts_insert_own" on storage.objects;
create policy "receipts_insert_own" on storage.objects
  for insert to authenticated
  with check (bucket_id = 'receipts' and (storage.foldername(name))[1] = (select auth.uid())::text);

drop policy if exists "receipts_update_own" on storage.objects;
create policy "receipts_update_own" on storage.objects
  for update to authenticated
  using (bucket_id = 'receipts' and (storage.foldername(name))[1] = (select auth.uid())::text)
  with check (bucket_id = 'receipts' and (storage.foldername(name))[1] = (select auth.uid())::text);

drop policy if exists "receipts_delete_own" on storage.objects;
create policy "receipts_delete_own" on storage.objects
  for delete to authenticated
  using (bucket_id = 'receipts' and (storage.foldername(name))[1] = (select auth.uid())::text);
