alter table public.recurring_rules
  add column if not exists interval_count smallint not null default 1;

alter table public.recurring_rules
  drop constraint if exists recurring_rules_interval_count_check;

alter table public.recurring_rules
  add constraint recurring_rules_interval_count_check
  check (interval_count between 1 and 999);
