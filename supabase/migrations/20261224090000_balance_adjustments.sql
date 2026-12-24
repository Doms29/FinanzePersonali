-- "Allinea saldo": rettifiche del saldo di un conto.
-- is_adjustment = true: movimento creato dall'app per portare il saldo calcolato a quello reale.
-- Conta nei saldi, ma non in entrate/uscite, categorie e budget.
-- Il valore predefinito false lascia invariati i movimenti esistenti e le versioni vecchie delle app.

alter table public.transactions
  add column if not exists is_adjustment boolean not null default false;

-- Una rettifica riguarda un solo conto: non può essere un giroconto.
alter table public.transactions
  drop constraint if exists transactions_adjustment_type_check;
alter table public.transactions
  add constraint transactions_adjustment_type_check check (not is_adjustment or type in ('income', 'expense'));
