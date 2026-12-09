-- Generazione dei movimenti ricorrenti lato server.
-- Un'unica logica usata dal job orario (pg_cron), dal sito e dall'app Android:
-- prima ogni client aveva la propria copia del calcolo delle date.

-- Prossima data di una ricorrenza. Stesse regole di src/lib/recurringDates.ts (addInterval)
-- e di RecurringDates.kt: settimanale +7×N giorni; mensile/annuale +N mesi/anni
-- sul giorno richiesto, limitato all'ultimo giorno del mese (31 → 28/29 febbraio).
create or replace function public.recurring_next_date(
  p_date date,
  p_frequency text,
  p_day integer,
  p_interval integer
)
returns date
language sql
immutable
set search_path = ''
as $$
  select case
    when p_frequency = 'weekly' then p_date + 7 * greatest(coalesce(p_interval, 1), 1)
    else (
      select first_day + (least(
               greatest(coalesce(p_day, 1), 1),
               extract(day from (first_day + interval '1 month' - interval '1 day'))::integer
             ) - 1)
      from (
        select (date_trunc('month', p_date) + case
                  when p_frequency = 'yearly' then make_interval(years => greatest(coalesce(p_interval, 1), 1))
                  else make_interval(months => greatest(coalesce(p_interval, 1), 1))
                end)::date as first_day
      ) as m
    )
  end
$$;

-- Crea i movimenti ricorrenti scaduti e aggiorna la prossima scadenza.
-- - Chiamata da un utente (sito/app): SECURITY INVOKER + RLS limitano tutto ai suoi dati.
-- - Chiamata dal job pg_cron (nessun utente): elabora tutti gli utenti.
-- Restituisce il numero di movimenti creati.
create or replace function public.generate_due_recurring(p_today date default null)
returns integer
language plpgsql
security invoker
set search_path = ''
as $$
declare
  v_uid uuid := auth.uid();
  v_today date := (now() at time zone 'Europe/Rome')::date;
  v_rule record;
  v_due date;
  v_steps integer;
  v_category_id uuid;
  v_inserted integer;
  v_total integer := 0;
begin
  -- Solo il job di sistema può indicare una data diversa da oggi.
  if p_today is not null and v_uid is null then
    v_today := p_today;
  end if;

  for v_rule in
    select r.*
    from public.recurring_rules r
    where r.active
      and r.next_due <= v_today
      and (v_uid is null or r.user_id = v_uid)
    order by r.next_due
    for update skip locked
  loop
    begin
      v_due := v_rule.next_due;
      v_steps := 0;

      v_category_id := null;
      if v_rule.category is not null then
        select c.id into v_category_id
        from public.categories c
        where c.user_id = v_rule.user_id
          and lower(c.name) = lower(v_rule.category)
          and c.kind in (v_rule.type, 'both')
        order by c.kind = v_rule.type desc
        limit 1;
      end if;

      while v_due <= v_today
        and v_steps < 36
        and (v_rule.end_date is null or v_due <= v_rule.end_date)
      loop
        insert into public.transactions (
          user_id, description, amount, currency, type, category, category_id,
          account_id, to_account_id, recurring_rule_id, occurred_on
        ) values (
          v_rule.user_id, v_rule.description, v_rule.amount, v_rule.currency, v_rule.type,
          v_rule.category, v_category_id, v_rule.account_id, v_rule.to_account_id, v_rule.id, v_due
        )
        on conflict (recurring_rule_id, occurred_on) where recurring_rule_id is not null do nothing;

        get diagnostics v_inserted = row_count;
        v_total := v_total + v_inserted;
        v_due := public.recurring_next_date(v_due, v_rule.frequency, v_rule.day_of_month, v_rule.interval_count);
        v_steps := v_steps + 1;
      end loop;

      update public.recurring_rules
      set next_due = v_due,
          last_generated_on = v_today,
          active = (v_rule.end_date is null or v_due <= v_rule.end_date)
      where id = v_rule.id;
    exception when others then
      -- Una regola non valida (es. conto eliminato) non blocca le altre.
      raise warning 'Ricorrenza % non generata: %', v_rule.id, sqlerrm;
    end;
  end loop;

  return v_total;
end;
$$;

revoke all on function public.recurring_next_date(date, text, integer, integer) from public, anon;
grant execute on function public.recurring_next_date(date, text, integer, integer) to authenticated, service_role;
revoke all on function public.generate_due_recurring(date) from public, anon;
grant execute on function public.generate_due_recurring(date) to authenticated, service_role;

-- Job orario: crea i movimenti in scadenza anche se nessuno apre l'app.
-- Ogni ora (al minuto 5) perché la funzione è idempotente e il fuso è Europe/Rome.
create extension if not exists pg_cron with schema pg_catalog;
grant usage on schema cron to postgres;

select cron.unschedule(jobid) from cron.job where jobname = 'generate-due-recurring';
select cron.schedule('generate-due-recurring', '5 * * * *', 'select public.generate_due_recurring()');
