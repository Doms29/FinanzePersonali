-- Import SQLite: esecuzione atomica, limitata all'utente autenticato e idempotente.
create or replace function public.import_legacy_sqlite(p_payload jsonb)
returns jsonb
language plpgsql
security invoker
set search_path = ''
as $$
declare
  v_user uuid := (select auth.uid());
  v_name text;
  v_hash text;
  v_import_id uuid;
  v_accounts jsonb;
  v_transactions jsonb;
  v_recurring jsonb;
  v_goals jsonb;
  v_account_map jsonb := '{}'::jsonb;
  v_recurring_map jsonb := '{}'::jsonb;
  v_item jsonb;
  v_id bigint;
  v_uuid uuid;
  v_type text;
  v_start date;
  v_end date;
  v_last date;
  v_next date;
  v_day integer;
  v_counts jsonb := '{"accounts":0,"transactions":0,"recurring":0,"goals":0,"skipped":0}'::jsonb;
begin
  if v_user is null then raise exception 'Autenticazione richiesta per importare il database.'; end if;
  if jsonb_typeof(p_payload) <> 'object' then raise exception 'Formato di importazione non valido.'; end if;
  v_name := coalesce(p_payload->>'source_name','database.sqlite');
  v_hash := p_payload->>'sha256';
  if v_hash is null or v_hash !~ '^[0-9a-f]{64}$' then raise exception 'Impronta SHA-256 mancante o non valida.'; end if;

  select id into v_import_id from public.legacy_imports where user_id=v_user and file_sha256=v_hash;
  if v_import_id is not null then
    select imported_counts into v_counts from public.legacy_imports where id=v_import_id;
    return jsonb_build_object('batch_id',v_import_id,'accounts',0,'transactions',0,'recurring',0,'goals',0,
      'skipped',coalesce((v_counts->>'accounts')::int,0)+coalesce((v_counts->>'transactions')::int,0)+
      coalesce((v_counts->>'recurring')::int,0)+coalesce((v_counts->>'goals')::int,0),'already_imported',true);
  end if;

  v_accounts := coalesce(p_payload->'accounts','[]'::jsonb);
  v_transactions := coalesce(p_payload->'transactions','[]'::jsonb);
  v_recurring := coalesce(p_payload->'recurring','[]'::jsonb);
  v_goals := coalesce(p_payload->'goals','[]'::jsonb);
  if jsonb_typeof(v_accounts)<>'array' or jsonb_typeof(v_transactions)<>'array' or
     jsonb_typeof(v_recurring)<>'array' or jsonb_typeof(v_goals)<>'array' then
    raise exception 'Una o più sezioni del database non sono array validi.';
  end if;

  for v_item in select value from jsonb_array_elements(v_accounts)
  loop
    v_id := (v_item->>'id')::bigint;
    insert into public.accounts(user_id,name,opening_balance,currency,notes,legacy_source_id)
    values(v_user,coalesce(v_item->>'name','Conto importato'),coalesce((v_item->>'opening')::numeric,0),'EUR',coalesce(v_item->>'notes',''),v_id)
    on conflict (user_id,legacy_source_id) where legacy_source_id is not null
    do update set name=excluded.name,opening_balance=excluded.opening_balance,notes=excluded.notes
    returning id into v_uuid;
    v_account_map := v_account_map || jsonb_build_object(v_id::text,v_uuid::text);
  end loop;

  for v_item in select value from jsonb_array_elements(v_recurring)
  loop
    v_id := (v_item->>'id')::bigint;
    v_type := case lower(coalesce(v_item->>'kind',''))
      when 'entrata' then 'income' when 'income' then 'income' when 'incasso' then 'income'
      when 'uscita' then 'expense' when 'expense' then 'expense' when 'spesa' then 'expense' when 'pagamento' then 'expense'
      when 'giroconto' then 'transfer' when 'trasferimento' then 'transfer' when 'transfer' then 'transfer' else null end;
    if v_type is null then raise exception 'Tipo ricorrenza non riconosciuto: %',v_item->>'kind'; end if;
    if v_type='transfer' then raise exception 'La ricorrenza % è un giroconto: il database desktop non registra un conto destinazione per le regole ricorrenti.',v_id; end if;
    v_start := ((v_item->>'start_month')||'-01')::date;
    v_end := case when coalesce(v_item->>'end_month','')='' then null else ((v_item->>'end_month')||'-01')::date end;
    v_last := case when coalesce(v_item->>'last_generated','')='' then null else ((v_item->>'last_generated')||'-01')::date end;
    v_day := greatest(1,least(31,coalesce((v_item->>'day')::integer,1)));
    if v_end is not null and v_end < v_start then raise exception 'La ricorrenza % ha un intervallo mensile non valido.',v_id; end if;
    -- Il desktop genera soltanto la rata del mese corrente all'avvio: non arretriamo
    -- generando retroattivamente tutte le mensilità non eseguite mentre era chiuso.
    if v_last = date_trunc('month',current_date)::date then
      v_next := (date_trunc('month',current_date)+interval '1 month')::date;
    elsif v_start > date_trunc('month',current_date)::date then
      v_next := v_start;
    else
      v_next := date_trunc('month',current_date)::date;
    end if;
    v_next := v_next+(least(v_day,extract(day from (date_trunc('month',v_next)+interval '1 month - 1 day'))::int)-1);

    insert into public.recurring_rules(user_id,account_id,to_account_id,description,amount,type,category,frequency,next_due,
      active,day_of_month,start_month,end_month,last_generated_month,start_date,end_date,last_generated_on,notes,legacy_source_id)
    values(v_user,case when coalesce(v_item->>'account_id','')='' then null else (v_account_map->>(v_item->>'account_id'))::uuid end,
      null,coalesce(v_item->>'description',''),(v_item->>'amount')::numeric,v_type,nullif(v_item->>'category',''),
      'monthly',v_next,coalesce((v_item->>'active')::boolean,true) and (v_end is null or date_trunc('month',v_next)::date<=v_end),v_day,v_start,v_end,v_last,v_start,case when v_end is null then null else (v_end + interval '1 month - 1 day')::date end,v_last,'',v_id)
    on conflict (user_id,legacy_source_id) where legacy_source_id is not null
    do update set account_id=excluded.account_id,description=excluded.description,amount=excluded.amount,type=excluded.type,
      category=excluded.category,next_due=excluded.next_due,active=excluded.active,day_of_month=excluded.day_of_month,
      start_month=excluded.start_month,end_month=excluded.end_month,last_generated_month=excluded.last_generated_month,
      start_date=excluded.start_date,end_date=excluded.end_date,last_generated_on=excluded.last_generated_on
    returning id into v_uuid;
    v_recurring_map := v_recurring_map || jsonb_build_object(v_id::text,v_uuid::text);
  end loop;

  for v_item in select value from jsonb_array_elements(v_transactions)
  loop
    v_id := (v_item->>'id')::bigint;
    v_type := case lower(coalesce(v_item->>'kind',''))
      when 'entrata' then 'income' when 'income' then 'income' when 'incasso' then 'income'
      when 'uscita' then 'expense' when 'expense' then 'expense' when 'spesa' then 'expense' when 'pagamento' then 'expense'
      when 'giroconto' then 'transfer' when 'trasferimento' then 'transfer' when 'transfer' then 'transfer' else null end;
    if v_type is null then raise exception 'Tipo movimento non riconosciuto: %',v_item->>'kind'; end if;
    if coalesce((v_item->>'amount')::numeric,0)<=0 then raise exception 'Importo non valido nel movimento %',v_id; end if;
    if v_type='transfer' and (coalesce(v_item->>'account_id','')='' or coalesce(v_item->>'to_account_id','')='' or v_item->>'account_id'=v_item->>'to_account_id') then
      raise exception 'Giroconto % privo di due conti distinti.',v_id;
    end if;

    insert into public.transactions(user_id,account_id,to_account_id,description,amount,type,category,occurred_on,notes,recurring_rule_id,legacy_source_id,created_at)
    values(v_user,
      case when coalesce(v_item->>'account_id','')='' then null else (v_account_map->>(v_item->>'account_id'))::uuid end,
      case when coalesce(v_item->>'to_account_id','')='' then null else (v_account_map->>(v_item->>'to_account_id'))::uuid end,
      coalesce(v_item->>'description',''),(v_item->>'amount')::numeric,v_type,nullif(v_item->>'category',''),
      (v_item->>'tx_date')::date,null,
      case when coalesce(v_item->>'recurring_id','')='' then null else (v_recurring_map->>(v_item->>'recurring_id'))::uuid end,
      v_id,case when coalesce(v_item->>'created_at','')='' then now() else (v_item->>'created_at')::timestamp at time zone 'UTC' end)
    on conflict (user_id,legacy_source_id) where legacy_source_id is not null
    do update set account_id=excluded.account_id,to_account_id=excluded.to_account_id,description=excluded.description,
      amount=excluded.amount,type=excluded.type,category=excluded.category,occurred_on=excluded.occurred_on,
      recurring_rule_id=excluded.recurring_rule_id
    returning id into v_uuid;
  end loop;

  for v_item in select value from jsonb_array_elements(v_goals)
  loop
    v_id := (v_item->>'id')::bigint;
    insert into public.savings_goals(user_id,name,target_amount,current_amount,target_date,notes,legacy_source_id)
    values(v_user,coalesce(v_item->>'name','Obiettivo importato'),(v_item->>'target')::numeric,
      coalesce((v_item->>'saved')::numeric,0),
      case when coalesce(v_item->>'deadline','')='' then null else (v_item->>'deadline')::date end,
      coalesce(v_item->>'notes',''),v_id)
    on conflict (user_id,legacy_source_id) where legacy_source_id is not null
    do update set name=excluded.name,target_amount=excluded.target_amount,current_amount=excluded.current_amount,
      target_date=excluded.target_date,notes=excluded.notes;
  end loop;

  insert into public.categories(user_id,name,kind)
  select distinct v_user,x.name,x.kind from (
    select nullif(btrim(item->>'category'),'') as name,
      case lower(coalesce(item->>'kind',''))
        when 'entrata' then 'income' when 'income' then 'income' when 'incasso' then 'income'
        when 'giroconto' then 'transfer' when 'trasferimento' then 'transfer' when 'transfer' then 'transfer'
        else 'expense' end as kind
    from (select value as item from jsonb_array_elements(v_transactions || v_recurring)) q
  ) x where x.name is not null
  on conflict do nothing;

  v_counts:=jsonb_build_object('accounts',jsonb_array_length(v_accounts),'transactions',jsonb_array_length(v_transactions),
    'recurring',jsonb_array_length(v_recurring),'goals',jsonb_array_length(v_goals),'skipped',0);
  insert into public.legacy_imports(user_id,file_name,file_sha256,imported_counts,status)
  values(v_user,v_name,v_hash,v_counts,'completed') returning id into v_import_id;

  return jsonb_build_object('batch_id',v_import_id,'accounts',jsonb_array_length(v_accounts),
    'transactions',jsonb_array_length(v_transactions),'recurring',jsonb_array_length(v_recurring),
    'goals',jsonb_array_length(v_goals),'skipped',0,'already_imported',false);
end;
$$;
revoke all on function public.import_legacy_sqlite(jsonb) from public,anon;
grant execute on function public.import_legacy_sqlite(jsonb) to authenticated;
