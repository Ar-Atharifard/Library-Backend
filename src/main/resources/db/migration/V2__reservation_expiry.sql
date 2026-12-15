alter table reservation add column expires_at timestamptz;
update reservation set expires_at = current_timestamp + interval '48 hours' where assigned;
alter table reservation add check (assigned = (expires_at is not null));
create index reservation_expiry on reservation(expires_at) where assigned;
