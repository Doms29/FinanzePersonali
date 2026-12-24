-- "Già ricevuto / Già pagato": gestisce in anticipo la prossima data di una ricorrenza.
-- Esempio: stipendio previsto il 27 ma arrivato il 24 per le feste.
-- - p_record = true: crea subito il movimento, con data e importo reali;
-- - p_record = false: nessun movimento (è già nel saldo), si salta solo questa volta.
-- In entrambi i casi la ricorrenza passa alla data successiva calcolata da quella prevista,
-- non da quella reale: il giorno abituale non cambia.
-- p_due è la data vista dall'utente: se nel frattempo è cambiata (doppio tocco, altro
-- dispositivo, job orario) la funzione si ferma e non crea doppioni.
-- Restituisce la nuova data prevista, oppure null se la ricorrenza è finita.
create or replace function public.settle_recurring_occurrence(
  p_rule_id uuid,
  p_due date,
  p_record boolean,
  p_date date default null,
  p_amount numeric default null
)
returns date
language plpgsql
security invoker
set search_path = ''
as $$
declare
  v_uid uuid := auth.uid();
  v_today date := (now() at time zone 'Europe/Rome')::date;
  v_date date := coalesce(p_date, (now() at time zone 'Europe/Rome')::date);
  v_rule public.recurring_rules%rowtype;
  v_amount numeric;
  v_category_id uuid;
  v_next date;
  v_active boolean;
begin
  if v_uid is null then
    raise exception 'Accesso richiesto.';
  end if;
  if p_record is null then
    raise exception 'Scegli se aggiungere il movimento o saltarlo.';
  end if;

  select r.* into v_rule
  from public.recurring_rules r
  where r.id = p_rule_id and r.user_id = v_uid
  for update;
  if not found then
    raise exception 'Ricorrenza non trovata: aggiorna i dati e riprova.';
  end if;
  if not v_rule.active then
    raise exception 'Questa ricorrenza è in pausa.';
  end if;
  if p_due is null or v_rule.next_due <> p_due then
    raise exception 'Questa data è già stata gestita: aggiorna i dati e controlla.';
  end if;

  v_next := public.recurring_next_date(v_rule.next_due, v_rule.frequency, v_rule.day_of_month, v_rule.interval_count);

  if p_record then
    v_amount := round(coalesce(p_amount, v_rule.amount), 2);
    if v_amount <= 0 then
      raise exception 'Inserisci un importo maggiore di zero.';
    end if;
    if v_date > v_today then
      raise exception 'La data non può essere futura.';
    end if;
    -- Una data uguale o successiva alla prossima prevista farebbe saltare anche quella.
    if v_date >= v_next then
      raise exception 'La data deve essere precedente alla prossima prevista.';
    end if;

    if v_rule.category is not null then
      select c.id into v_category_id
      from public.categories c
      where c.user_id = v_uid
        and lower(c.name) = lower(v_rule.category)
        and c.kind in (v_rule.type, 'both')
      order by c.kind = v_rule.type desc
      limit 1;
    end if;

    begin
      insert into public.transactions (
        user_id, description, amount, currency, type, category, category_id,
        account_id, to_account_id, recurring_rule_id, occurred_on
      ) values (
        v_uid, v_rule.description, v_amount, v_rule.currency, v_rule.type,
        v_rule.category, v_category_id, v_rule.account_id, v_rule.to_account_id, v_rule.id, v_date
      );
    exception when unique_violation then
      raise exception 'Esiste già un movimento di questa ricorrenza in quella data.';
    end;
  end if;

  v_active := v_rule.end_date is null or v_next <= v_rule.end_date;
  update public.recurring_rules
  set next_due = v_next,
      last_generated_on = v_today,
      active = v_active
  where id = v_rule.id;

  return case when v_active then v_next end;
end;
$$;

revoke all on function public.settle_recurring_occurrence(uuid, date, boolean, date, numeric) from public, anon;
grant execute on function public.settle_recurring_occurrence(uuid, date, boolean, date, numeric) to authenticated;
