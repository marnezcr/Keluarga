-- JagaKeluarga: jalankan seluruh file ini di Supabase > SQL Editor. Aman dijalankan ulang.
-- Semua tabel ditutup (RLS tanpa policy). Aplikasi hanya lewat fungsi di bawah.

drop function if exists public.set_rules(uuid, text, text, double precision, double precision, int, text);

create table if not exists public.devices (
  id uuid primary key default gen_random_uuid(),
  parent_id uuid not null references auth.users(id) on delete cascade,
  child_id uuid not null references auth.users(id) on delete cascade,
  name text not null,
  secret text not null,
  locked boolean not null default false,
  sleep_start text not null default '',
  sleep_end text not null default '',
  zones jsonb not null default '[]',
  bonus_until timestamptz,
  parent_phone text not null default '',
  lat double precision,
  lon double precision,
  acc real,
  loc_at timestamptz,
  battery int,
  charging boolean,
  admin_ok boolean,
  overlay_ok boolean,
  usage jsonb,
  last_seen timestamptz,
  created_at timestamptz not null default now()
);

alter table public.devices add column if not exists zones jsonb not null default '[]';
alter table public.devices add column if not exists bonus_until timestamptz;
alter table public.devices drop column if exists zone_lat;
alter table public.devices drop column if exists zone_lon;
alter table public.devices drop column if exists zone_radius;

create table if not exists public.pair_codes (
  code text primary key,
  parent_id uuid not null references auth.users(id) on delete cascade,
  expires_at timestamptz not null
);

create table if not exists public.locations (
  id bigserial primary key,
  device_id uuid not null references public.devices(id) on delete cascade,
  lat double precision not null,
  lon double precision not null,
  at timestamptz not null default now()
);
create index if not exists locations_dev_at on public.locations(device_id, at desc);

create table if not exists public.commands (
  id bigserial primary key,
  device_id uuid not null references public.devices(id) on delete cascade,
  type text not null check (type in ('ring','message')),
  body text not null default '',
  done boolean not null default false,
  at timestamptz not null default now()
);

create table if not exists public.alerts (
  id bigserial primary key,
  device_id uuid not null references public.devices(id) on delete cascade,
  kind text not null,
  body text not null default '',
  at timestamptz not null default now()
);

create table if not exists public.time_requests (
  id bigserial primary key,
  device_id uuid not null references public.devices(id) on delete cascade,
  status text not null default 'pending',
  at timestamptz not null default now()
);

alter table public.time_requests enable row level security;
alter table public.devices    enable row level security;
alter table public.pair_codes enable row level security;
alter table public.locations  enable row level security;
alter table public.commands   enable row level security;
alter table public.alerts     enable row level security;
revoke all on public.devices, public.pair_codes, public.locations, public.commands, public.alerts, public.time_requests from anon, authenticated;

-- ===== bantuan =====
create or replace function public._is_parent(p_id uuid) returns void
language plpgsql security definer set search_path = public as $$
begin
  if not exists (select 1 from devices where id = p_id and parent_id = auth.uid()) then
    raise exception 'akses ditolak';
  end if;
end $$;

create or replace function public._is_child(p_id uuid) returns void
language plpgsql security definer set search_path = public as $$
begin
  if not exists (select 1 from devices where id = p_id and child_id = auth.uid()) then
    raise exception 'akses ditolak';
  end if;
end $$;

-- ===== pairing =====
create or replace function public.create_pair_code() returns text
language plpgsql security definer set search_path = public as $$
declare c text;
begin
  if auth.uid() is null or coalesce((auth.jwt()->>'is_anonymous')::boolean, false) then
    raise exception 'hanya akun orang tua';
  end if;
  delete from pair_codes where parent_id = auth.uid() or expires_at < now();
  c := upper(substr(replace(gen_random_uuid()::text, '-', ''), 1, 10));
  insert into pair_codes values (c, auth.uid(), now() + interval '10 minutes');
  return c;
end $$;

create or replace function public.pair_device(p_code text, p_name text) returns json
language plpgsql security definer set search_path = public as $$
declare par uuid; d devices;
begin
  if auth.uid() is null then raise exception 'belum masuk'; end if;
  delete from pair_codes
    where code = upper(trim(p_code)) and expires_at > now() and parent_id <> auth.uid()
    returning parent_id into par;
  if par is null then raise exception 'kode salah atau kedaluwarsa'; end if;
  insert into devices(parent_id, child_id, name, secret)
  values (par, auth.uid(), left(coalesce(nullif(trim(p_name), ''), 'Anak'), 40),
          replace(gen_random_uuid()::text || gen_random_uuid()::text, '-', ''))
  returning * into d;
  return json_build_object('id', d.id, 'secret', d.secret);
end $$;

-- ===== baca =====
create or replace function public.list_devices() returns json
language sql security definer set search_path = public as $$
  select coalesce(json_agg(d order by d.created_at), '[]'::json) from devices d where d.parent_id = auth.uid();
$$;

-- null = perangkat sudah dihapus / bukan milik pemanggil
create or replace function public.get_device(p_id uuid) returns json
language sql security definer set search_path = public as $$
  select (select (to_jsonb(d) || jsonb_build_object('bonus_left',
            greatest(0, coalesce(extract(epoch from d.bonus_until - now()), 0))::int))::json
          from devices d where d.id = p_id and (d.parent_id = auth.uid() or d.child_id = auth.uid()));
$$;

create or replace function public.get_history(p_id uuid, p_hours int) returns json
language plpgsql security definer set search_path = public as $$
begin
  perform _is_parent(p_id);
  return (select coalesce(json_agg(json_build_array(lat, lon) order by at), '[]'::json)
          from locations where device_id = p_id and at > now() - make_interval(hours => least(p_hours, 168)));
end $$;

create or replace function public.get_alerts(p_after bigint) returns json
language sql security definer set search_path = public as $$
  select coalesce(json_agg(x order by x.id), '[]'::json) from (
    select a.id, a.kind, a.body, a.at, d.name from alerts a join devices d on d.id = a.device_id
    where d.parent_id = auth.uid() and a.id > p_after order by a.id desc limit 30) x;
$$;

-- ===== orang tua =====
create or replace function public.set_lock(p_id uuid, p_locked boolean) returns void
language plpgsql security definer set search_path = public as $$
begin
  perform _is_parent(p_id);
  update devices set locked = p_locked where id = p_id;
end $$;

create or replace function public.send_command(p_id uuid, p_type text, p_body text) returns void
language plpgsql security definer set search_path = public as $$
begin
  perform _is_parent(p_id);
  insert into commands(device_id, type, body) values (p_id, p_type, left(coalesce(p_body, ''), 300));
end $$;

create or replace function public.set_rules(p_id uuid, p_sleep_start text, p_sleep_end text,
  p_zones jsonb, p_phone text) returns void
language plpgsql security definer set search_path = public as $$
begin
  perform _is_parent(p_id);
  if jsonb_typeof(p_zones) is distinct from 'array' or jsonb_array_length(p_zones) > 8 then
    raise exception 'zona tidak valid (maks. 8)';
  end if;
  update devices set sleep_start = p_sleep_start, sleep_end = p_sleep_end, zones = p_zones,
    parent_phone = left(p_phone, 30)
  where id = p_id;
end $$;

-- ===== tambahan waktu =====
create or replace function public.get_requests() returns json
language sql security definer set search_path = public as $$
  select coalesce(json_agg(x order by x.id), '[]'::json) from (
    select r.id, d.name, r.at from time_requests r join devices d on d.id = r.device_id
    where d.parent_id = auth.uid() and r.status = 'pending' and r.at > now() - interval '1 hour') x;
$$;

-- p_minutes = 0 berarti ditolak
create or replace function public.answer_time(p_req bigint, p_minutes int) returns void
language plpgsql security definer set search_path = public as $$
declare dev uuid; m int := least(greatest(p_minutes, 0), 240);
begin
  select r.device_id into dev from time_requests r join devices d on d.id = r.device_id
    where r.id = p_req and d.parent_id = auth.uid() and r.status = 'pending';
  if dev is null then raise exception 'permintaan tidak ditemukan'; end if;
  update time_requests set status = case when m > 0 then 'approved' else 'denied' end where id = p_req;
  if m > 0 then
    update devices set bonus_until = now() + make_interval(mins => m) where id = dev;
    insert into commands(device_id, type, body) values (dev, 'message', 'Orang tua memberi tambahan ' || m || ' menit');
  else
    insert into commands(device_id, type, body) values (dev, 'message', 'Permintaan tambahan waktu belum disetujui');
  end if;
end $$;

create or replace function public.remove_device(p_id uuid) returns void
language plpgsql security definer set search_path = public as $$
begin
  perform _is_parent(p_id);
  delete from devices where id = p_id;
end $$;

-- ===== anak =====
create or replace function public.report_state(p_id uuid, p_lat double precision, p_lon double precision,
  p_acc real, p_loc_age int, p_battery int, p_charging boolean, p_admin boolean, p_overlay boolean, p_usage jsonb)
returns void language plpgsql security definer set search_path = public as $$
declare fix timestamptz; last locations;
begin
  perform _is_child(p_id);
  fix := now() - make_interval(secs => greatest(coalesce(p_loc_age, 0), 0));
  update devices set
    lat = coalesce(p_lat, lat), lon = coalesce(p_lon, lon), acc = coalesce(p_acc, acc),
    loc_at = case when p_lat is null then loc_at else fix end,
    battery = p_battery, charging = p_charging, admin_ok = p_admin, overlay_ok = p_overlay,
    usage = coalesce(p_usage, usage), last_seen = now()
  where id = p_id;
  if p_lat is not null and p_lon is not null and coalesce(p_loc_age, 0) < 120 then
    select * into last from locations where device_id = p_id order by at desc, id desc limit 1;
    -- simpan jejak bila pindah > ~30 m atau sudah 5 menit
    if last.id is null or abs(last.lat - p_lat) > 0.0003 or abs(last.lon - p_lon) > 0.0003
       or last.at < now() - interval '5 minutes' then
      insert into locations(device_id, lat, lon) values (p_id, p_lat, p_lon);
      delete from locations where device_id = p_id and at < now() - interval '7 days';
    end if;
  end if;
end $$;

create or replace function public.fetch_commands(p_id uuid) returns json
language plpgsql security definer set search_path = public as $$
declare r json;
begin
  perform _is_child(p_id);
  with x as (update commands set done = true where device_id = p_id and not done returning id, type, body, at)
  select coalesce(json_agg(json_build_object('type', type, 'body', body) order by id), '[]'::json)
    into r from x where at > now() - interval '1 day';
  return r;
end $$;

create or replace function public.request_time(p_id uuid) returns void
language plpgsql security definer set search_path = public as $$
begin
  perform _is_child(p_id);
  if exists (select 1 from time_requests where device_id = p_id and status = 'pending' and at > now() - interval '1 hour') then
    return;
  end if;
  insert into time_requests(device_id) values (p_id);
  insert into alerts(device_id, kind, body) values (p_id, 'time_req', '⏰ Anak meminta tambahan waktu. Buka aplikasi untuk menjawab.');
  delete from time_requests where device_id = p_id and at < now() - interval '7 days';
end $$;

create or replace function public.add_alert(p_id uuid, p_kind text, p_body text) returns void
language plpgsql security definer set search_path = public as $$
begin
  perform _is_child(p_id);
  insert into alerts(device_id, kind, body) values (p_id, left(p_kind, 20), left(p_body, 200));
  delete from alerts where device_id = p_id and at < now() - interval '30 days';
end $$;

-- hanya pengguna yang sudah masuk yang boleh memanggil
do $$
declare f record;
begin
  for f in select p.oid::regprocedure as sig, p.proname from pg_proc p join pg_namespace n on n.oid = p.pronamespace
    where n.nspname = 'public' and p.proname in ('_is_parent','_is_child','create_pair_code','pair_device',
      'list_devices','get_device','get_history','get_alerts','set_lock','send_command','set_rules',
      'remove_device','report_state','fetch_commands','add_alert','get_requests','answer_time','request_time')
  loop
    execute format('revoke all on function %s from public, anon, authenticated', f.sig);
    if f.proname not like '\_%' then execute format('grant execute on function %s to authenticated', f.sig); end if;
  end loop;
end $$;
