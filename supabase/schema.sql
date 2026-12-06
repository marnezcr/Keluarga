-- JagaKeluarga: jalankan seluruh file ini di Supabase > SQL Editor. Aman dijalankan ulang.
-- Semua tabel ditutup (RLS tanpa policy). Aplikasi hanya lewat fungsi di bawah.

drop function if exists public.set_rules(uuid, text, text, double precision, double precision, int, text);

create table if not exists public.devices (
  id uuid primary key default gen_random_uuid(),
  parent_id uuid not null references auth.users(id) on delete cascade,
  child_id uuid not null references auth.users(id) on delete cascade,
  name text not null,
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
alter table public.devices add column if not exists watch_until timestamptz;   -- v1.4: orang tua sedang melihat sampai waktu ini
alter table public.devices add column if not exists last_media_kind text;      -- v1.10: 'photo' atau 'audio'
alter table public.devices add column if not exists last_media_path text;      -- v1.10: path di bucket storage 'media'
alter table public.devices add column if not exists last_media_at timestamptz;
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
  type text not null check (type in ('ring','message','photo','audio')),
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
  insert into devices(parent_id, child_id, name)
  values (par, auth.uid(), left(coalesce(nullif(trim(p_name), ''), 'Anak'), 40))
  returning * into d;
  return json_build_object('id', d.id);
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
    select a.id, a.device_id, a.kind, a.body, a.at, d.name from alerts a join devices d on d.id = a.device_id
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

-- tabel perintah lama hanya mengizinkan 'ring' dan 'message': izinkan juga 'photo' dan 'audio'
alter table public.commands drop constraint if exists commands_type_check;
alter table public.commands add constraint commands_type_check check (type in ('ring','message','photo','audio'));

-- ===== v1.10: foto & rekaman suara jarak jauh (sengaja tidak diam-diam: Android menampilkan ikon
-- kamera/mikrofon yang tak bisa disembunyikan, dan HP anak menampilkan notifikasi selama proses) =====
insert into storage.buckets (id, name, public) values ('media', 'media', false)
  on conflict (id) do nothing;

-- Tabel devices ditutup untuk akun biasa, jadi kebijakan Storage tidak boleh membacanya langsung
-- (error "permission denied for table devices"). Pemeriksaan dipindah ke fungsi security definer.
create or replace function public.media_can_write(p_folder text) returns boolean
language sql stable security definer set search_path = public as $$
  select exists (select 1 from devices d where d.id::text = p_folder and d.child_id = auth.uid());
$$;

create or replace function public.media_can_read(p_folder text) returns boolean
language sql stable security definer set search_path = public as $$
  select exists (select 1 from devices d where d.id::text = p_folder
    and (d.child_id = auth.uid() or d.family_id in (select family_id from family_members where user_id = auth.uid())));
$$;

revoke all on function public.media_can_write(text), public.media_can_read(text) from public, anon;
grant execute on function public.media_can_write(text), public.media_can_read(text) to authenticated;

-- Hanya HP anak sendiri yang boleh mengunggah, ke folder bernama id perangkatnya sendiri
drop policy if exists "jaga: anak unggah media sendiri" on storage.objects;
create policy "jaga: anak unggah media sendiri" on storage.objects for insert to authenticated
  with check (bucket_id = 'media' and public.media_can_write((storage.foldername(name))[1]));

-- Hanya orang tua/keluarga pemilik perangkat itu yang boleh membaca
drop policy if exists "jaga: keluarga baca media" on storage.objects;
create policy "jaga: keluarga baca media" on storage.objects for select to authenticated
  using (bucket_id = 'media' and public.media_can_read((storage.foldername(name))[1]));

-- HP anak melapor setelah berhasil mengunggah
create or replace function public.report_media(p_id uuid, p_kind text, p_path text) returns void
language plpgsql security definer set search_path = public as $$
begin
  perform _is_child(p_id);
  if p_kind not in ('photo', 'audio') then raise exception 'jenis media tidak dikenal'; end if;
  update devices set last_media_kind = p_kind, last_media_path = p_path, last_media_at = now() where id = p_id;
  insert into alerts(device_id, kind, body) values (p_id, p_kind,
    case when p_kind = 'photo' then '📷 Foto baru dari HP anak' else '🎤 Rekaman suara baru dari HP anak' end);
end $$;

-- ===== pairing v2: HP anak menampilkan QR + kode, orang tua memindai / mengetik =====
create table if not exists public.child_pairs (
  code text primary key,
  child_id uuid not null references auth.users(id) on delete cascade,
  expires_at timestamptz not null,
  device_id uuid
);
alter table public.child_pairs enable row level security;
revoke all on public.child_pairs from anon, authenticated;

-- HP anak (akun anonim) meminta kode 8 karakter, berlaku 10 menit
create or replace function public.child_start_pair() returns text
language plpgsql security definer set search_path = public as $$
declare
  c text; i int; b bytea;
  alpha text := 'ABCDEFGHJKMNPQRSTUVWXYZ23456789';
  pos int[] := array[0,1,2,3,4,5,9,10];
begin
  if auth.uid() is null or not coalesce((auth.jwt()->>'is_anonymous')::boolean, false) then
    raise exception 'hanya HP anak';
  end if;
  delete from child_pairs where child_id = auth.uid() or expires_at < now() - interval '1 hour';
  loop
    b := decode(replace(gen_random_uuid()::text, '-', ''), 'hex');
    c := '';
    for i in 1..8 loop
      c := c || substr(alpha, (get_byte(b, pos[i]) % length(alpha)) + 1, 1);
    end loop;
    begin
      insert into child_pairs(code, child_id, expires_at) values (c, auth.uid(), now() + interval '10 minutes');
      exit;
    exception when unique_violation then null;
    end;
  end loop;
  return c;
end $$;

-- HP anak memeriksa apakah kodenya sudah dipakai orang tua
create or replace function public.child_pair_status(p_code text) returns json
language plpgsql security definer set search_path = public as $$
declare r child_pairs;
begin
  select * into r from child_pairs where code = upper(trim(p_code)) and child_id = auth.uid();
  if r.code is null then return json_build_object('state', 'none'); end if;
  if r.device_id is not null then
    return json_build_object('state', 'done', 'id', r.device_id);
  end if;
  if r.expires_at < now() then return json_build_object('state', 'expired'); end if;
  return json_build_object('state', 'waiting');
end $$;

-- HP orang tua memindai / mengetik kode milik anak
create or replace function public.claim_child(p_code text, p_name text) returns json
language plpgsql security definer set search_path = public as $$
declare r child_pairs; d devices;
begin
  if auth.uid() is null or coalesce((auth.jwt()->>'is_anonymous')::boolean, false) then
    raise exception 'hanya akun orang tua';
  end if;
  select * into r from child_pairs
    where code = upper(trim(p_code)) and device_id is null and expires_at > now() for update;
  if r.code is null or r.child_id = auth.uid() then raise exception 'kode salah atau kedaluwarsa'; end if;
  insert into devices(parent_id, child_id, name)
  values (auth.uid(), r.child_id, left(coalesce(nullif(trim(p_name), ''), 'Anak'), 40))
  returning * into d;
  update child_pairs set device_id = d.id where code = r.code;
  return json_build_object('id', d.id, 'name', d.name);
end $$;

-- ===== v1.3: keluarga (banyak orang tua) =====
create table if not exists public.families (
  id uuid primary key default gen_random_uuid(),
  created_by uuid not null references auth.users(id) on delete cascade,
  created_at timestamptz not null default now()
);
create table if not exists public.family_members (
  user_id uuid primary key references auth.users(id) on delete cascade,   -- satu akun hanya di satu keluarga
  family_id uuid not null references public.families(id) on delete cascade,
  role text not null default 'parent',
  joined_at timestamptz not null default now()
);
create table if not exists public.family_invites (
  code text primary key,
  family_id uuid not null references public.families(id) on delete cascade,
  created_by uuid not null references auth.users(id) on delete cascade,
  expires_at timestamptz not null
);
alter table public.families        enable row level security;
alter table public.family_members  enable row level security;
alter table public.family_invites  enable row level security;
revoke all on public.families, public.family_members, public.family_invites from anon, authenticated;

alter table public.devices add column if not exists family_id uuid references public.families(id) on delete cascade;

-- pindahkan data lama: tiap orang tua lama menjadi satu keluarga
do $$
declare p record; f uuid;
begin
  for p in select distinct parent_id from public.devices where family_id is null loop
    select family_id into f from public.family_members where user_id = p.parent_id;
    if f is null then
      insert into public.families(created_by) values (p.parent_id) returning id into f;
      insert into public.family_members(family_id, user_id, role) values (f, p.parent_id, 'owner');
    end if;
    update public.devices set family_id = f where parent_id = p.parent_id and family_id is null;
  end loop;
end $$;

drop function if exists public.create_pair_code();
drop function if exists public.pair_device(text, text);

-- keluarga milik pemanggil; dibuat otomatis bila belum punya
create or replace function public._my_family() returns uuid
language plpgsql security definer set search_path = public as $$
declare f uuid;
begin
  if auth.uid() is null or coalesce((auth.jwt()->>'is_anonymous')::boolean, false) then
    raise exception 'hanya akun orang tua';
  end if;
  select family_id into f from family_members where user_id = auth.uid();
  if f is null then
    insert into families(created_by) values (auth.uid()) returning id into f;
    insert into family_members(family_id, user_id, role) values (f, auth.uid(), 'owner');
  end if;
  return f;
end $$;

create or replace function public._gen_code() returns text
language plpgsql security definer set search_path = public as $$
declare
  c text := ''; i int; b bytea;
  alpha text := 'ABCDEFGHJKMNPQRSTUVWXYZ23456789';
  pos int[] := array[0,1,2,3,4,5,9,10];
begin
  b := decode(replace(gen_random_uuid()::text, '-', ''), 'hex');
  for i in 1..8 loop
    c := c || substr(alpha, (get_byte(b, pos[i]) % length(alpha)) + 1, 1);
  end loop;
  return c;
end $$;

-- semua anggota keluarga boleh mengelola anak di keluarganya
create or replace function public._is_parent(p_id uuid) returns void
language plpgsql security definer set search_path = public as $$
begin
  if not exists (select 1 from devices d join family_members m
                   on m.family_id = d.family_id and m.user_id = auth.uid()
                 where d.id = p_id) then
    raise exception 'akses ditolak';
  end if;
end $$;

create or replace function public.list_devices() returns json
language sql security definer set search_path = public as $$
  select coalesce(json_agg(d order by d.created_at), '[]'::json) from devices d
  where d.family_id in (select family_id from family_members where user_id = auth.uid());
$$;

create or replace function public.get_device(p_id uuid) returns json
language sql security definer set search_path = public as $$
  select (select ((to_jsonb(d) - 'watch_until') || jsonb_build_object(
            'bonus_left', greatest(0, coalesce(extract(epoch from d.bonus_until - now()), 0))::int,
            'watching', coalesce(d.watch_until > now(), false)))::json
          from devices d where d.id = p_id and (d.child_id = auth.uid()
            or d.family_id in (select family_id from family_members where user_id = auth.uid())));
$$;

create or replace function public.get_alerts(p_after bigint) returns json
language sql security definer set search_path = public as $$
  select coalesce(json_agg(x order by x.id), '[]'::json) from (
    select a.id, a.device_id, a.kind, a.body, a.at, d.name from alerts a join devices d on d.id = a.device_id
    where d.family_id in (select family_id from family_members where user_id = auth.uid())
      and a.id > p_after order by a.id desc limit 30) x;
$$;

create or replace function public.get_requests() returns json
language sql security definer set search_path = public as $$
  select coalesce(json_agg(x order by x.id), '[]'::json) from (
    select r.id, d.name, r.at from time_requests r join devices d on d.id = r.device_id
    where d.family_id in (select family_id from family_members where user_id = auth.uid())
      and r.status = 'pending' and r.at > now() - interval '1 hour') x;
$$;

create or replace function public.answer_time(p_req bigint, p_minutes int) returns void
language plpgsql security definer set search_path = public as $$
declare dev uuid; m int := least(greatest(p_minutes, 0), 240);
begin
  select r.device_id into dev from time_requests r join devices d on d.id = r.device_id
    where r.id = p_req and r.status = 'pending'
      and d.family_id in (select family_id from family_members where user_id = auth.uid());
  if dev is null then raise exception 'permintaan tidak ditemukan'; end if;
  update time_requests set status = case when m > 0 then 'approved' else 'denied' end where id = p_req;
  if m > 0 then
    update devices set bonus_until = now() + make_interval(mins => m) where id = dev;
    insert into commands(device_id, type, body) values (dev, 'message', 'Orang tua memberi tambahan ' || m || ' menit');
  else
    insert into commands(device_id, type, body) values (dev, 'message', 'Permintaan tambahan waktu belum disetujui');
  end if;
end $$;

-- HP anak: status kode
create or replace function public.child_pair_status(p_code text) returns json
language plpgsql security definer set search_path = public as $$
declare r child_pairs;
begin
  select * into r from child_pairs where code = upper(trim(p_code)) and child_id = auth.uid();
  if r.code is null then return json_build_object('state', 'none'); end if;
  if r.device_id is not null then
    return json_build_object('state', 'done', 'id', r.device_id);
  end if;
  if r.expires_at < now() then return json_build_object('state', 'expired'); end if;
  return json_build_object('state', 'waiting');
end $$;

-- orang tua memindai / mengetik kode anak: anak masuk ke keluarga pemanggil
create or replace function public.claim_child(p_code text, p_name text) returns json
language plpgsql security definer set search_path = public as $$
declare r child_pairs; d devices; fam uuid;
begin
  fam := _my_family();
  select * into r from child_pairs
    where code = upper(trim(p_code)) and device_id is null and expires_at > now() for update;
  if r.code is null or r.child_id = auth.uid() then raise exception 'kode salah atau kedaluwarsa'; end if;
  insert into devices(parent_id, family_id, child_id, name)
  values (auth.uid(), fam, r.child_id, left(coalesce(nullif(trim(p_name), ''), 'Anak'), 40))
  returning * into d;
  update child_pairs set device_id = d.id where code = r.code;
  return json_build_object('id', d.id, 'name', d.name, 'family_id', fam);
end $$;

-- ===== undang orang tua lain =====
create or replace function public.create_family_invite() returns text
language plpgsql security definer set search_path = public as $$
declare fam uuid; c text;
begin
  fam := _my_family();
  delete from family_invites where created_by = auth.uid() or expires_at < now();
  loop
    c := _gen_code();
    begin
      insert into family_invites(code, family_id, created_by, expires_at)
      values (c, fam, auth.uid(), now() + interval '10 minutes');
      exit;
    exception when unique_violation then null;
    end;
  end loop;
  return c;
end $$;

-- bergabung ke keluarga lain; anak milik keluarga lama pemanggil ikut pindah
create or replace function public.join_family(p_code text) returns json
language plpgsql security definer set search_path = public as $$
declare inv family_invites; old uuid;
begin
  if auth.uid() is null or coalesce((auth.jwt()->>'is_anonymous')::boolean, false) then
    raise exception 'hanya akun orang tua';
  end if;
  select * into inv from family_invites where code = upper(trim(p_code)) and expires_at > now() for update;
  if inv.code is null then raise exception 'kode salah atau kedaluwarsa'; end if;
  select family_id into old from family_members where user_id = auth.uid();
  if old = inv.family_id then raise exception 'Anda sudah berada di keluarga ini'; end if;
  if old is not null then
    update devices set family_id = inv.family_id where family_id = old;
    delete from family_members where user_id = auth.uid();
    if not exists (select 1 from family_members where family_id = old) then
      delete from families where id = old;
    end if;
  end if;
  insert into family_members(family_id, user_id, role) values (inv.family_id, auth.uid(), 'parent');
  delete from family_invites where code = inv.code;
  return json_build_object('family_id', inv.family_id);
end $$;

create or replace function public.family_info() returns json
language plpgsql security definer set search_path = public as $$
declare fam uuid;
begin
  fam := _my_family();
  return json_build_object('id', fam, 'members', (
    select coalesce(json_agg(json_build_object('email', u.email, 'me', u.id = auth.uid()) order by m.joined_at), '[]'::json)
    from family_members m join auth.users u on u.id = m.user_id where m.family_id = fam));
end $$;

-- keluar dari keluarga (tidak bisa bila satu-satunya anggota)
create or replace function public.leave_family() returns void
language plpgsql security definer set search_path = public as $$
declare fam uuid;
begin
  fam := _my_family();
  if (select count(*) from family_members where family_id = fam) < 2 then
    raise exception 'Anda satu-satunya anggota keluarga';
  end if;
  delete from family_members where user_id = auth.uid();
end $$;

-- ===== v1.4: hanya Supabase (tanpa MQTT/EMQX, hook token, dan kunci per anak) =====
-- Upgrade dari 1.3: MATIKAN dulu hook di Dashboard > Authentication > Hooks > Customize Access Token (JWT) Claims,
-- baru (opsional) hapus fungsinya dengan baris di bawah. Jangan dihapus selagi hook masih aktif, nanti login gagal.
-- drop function if exists public.custom_access_token_hook(jsonb);
alter table public.devices     drop column if exists secret;
alter table public.child_pairs drop column if exists secret;

-- Orang tua membuka layar anak: panggil tiap 3-5 detik. Menandai "sedang dilihat" selama 20 detik
-- (HP anak membaca penanda ini dari get_device lalu melapor tiap ~5 detik) dan mengembalikan data terbaru.
create or replace function public.watch_device(p_id uuid) returns json
language plpgsql security definer set search_path = public as $$
begin
  perform _is_parent(p_id);
  update devices set watch_until = now() + interval '20 seconds'
    where id = p_id and (watch_until is null or watch_until < now() + interval '12 seconds');
  return get_device(p_id);
end $$;

-- ===== v1.14: menu izin HP anak bisa disembunyikan (anak/orang tua) dan hanya orang tua yang menampilkan lagi =====
alter table public.devices add column if not exists perms_hidden boolean not null default false;

create or replace function public.set_perms_hidden(p_id uuid, p_hidden boolean) returns void
language plpgsql security definer set search_path = public as $$
begin
  if p_hidden then
    if not exists (select 1 from devices d where d.id = p_id and (d.child_id = auth.uid()
        or d.family_id in (select family_id from family_members where user_id = auth.uid()))) then
      raise exception 'akses ditolak';
    end if;
  else
    perform _is_parent(p_id);
  end if;
  update devices set perms_hidden = p_hidden where id = p_id;
end $$;

-- ===== v1.15: ruang keluarga (chat bersama orang tua + semua anak dalam satu keluarga) =====
create table if not exists public.family_chat (
  id bigserial primary key,
  family_id uuid not null references public.families(id) on delete cascade,
  sender uuid not null,
  sender_name text not null,
  role text not null check (role in ('parent', 'child')),
  urgent boolean not null default false,
  body text not null,
  at timestamptz not null default now()
);
create index if not exists family_chat_fam on public.family_chat(family_id, id);
alter table public.family_chat enable row level security;
revoke all on public.family_chat from anon, authenticated;
do $$ begin
  if exists (select 1 from pg_class where relname = 'family_chat_id_seq') then
    execute 'revoke all on sequence public.family_chat_id_seq from anon, authenticated';
  end if;
end $$;

-- keluarga + nama + peran pemanggil (orang tua = anggota keluarga; anak = HP anak yang terpasang)
create or replace function public._chat_ctx() returns json
language plpgsql security definer set search_path = public as $$
declare f uuid; n text; r text;
begin
  if auth.uid() is null then raise exception 'belum masuk'; end if;
  select m.family_id, split_part(u.email, '@', 1) into f, n
    from family_members m join auth.users u on u.id = m.user_id where m.user_id = auth.uid() limit 1;
  if f is not null then r := 'parent';
  else
    select d.family_id, d.name into f, n from devices d where d.child_id = auth.uid() and d.family_id is not null limit 1;
    r := 'child';
  end if;
  if f is null then raise exception 'belum tergabung keluarga'; end if;
  return json_build_object('f', f, 'n', coalesce(nullif(n, ''), '?'), 'r', r);
end $$;

create or replace function public.chat_send(p_body text, p_urgent boolean default false) returns void
language plpgsql security definer set search_path = public as $$
declare c json := _chat_ctx(); b text := left(btrim(coalesce(p_body, '')), 300);
begin
  if b = '' then raise exception 'pesan kosong'; end if;
  if (select count(*) from family_chat where sender = auth.uid() and at > now() - interval '1 minute') >= 20 then
    raise exception 'terlalu cepat, tunggu sebentar';
  end if;
  insert into family_chat(family_id, sender, sender_name, role, urgent, body)
    values ((c->>'f')::uuid, auth.uid(), c->>'n', c->>'r', coalesce(p_urgent, false), b);
  delete from family_chat where family_id = (c->>'f')::uuid and at < now() - interval '30 days';
end $$;

-- p_after = 0: 50 pesan terakhir; selain itu pesan dengan id lebih besar (maks. 100)
create or replace function public.chat_fetch(p_after bigint default 0) returns json
language plpgsql security definer set search_path = public as $$
declare c json := _chat_ctx(); fam uuid; base bigint;
begin
  fam := (c->>'f')::uuid;
  base := case when coalesce(p_after, 0) > 0 then p_after
               else coalesce((select max(id) from family_chat where family_id = fam), 0) - 50 end;
  return (select coalesce(json_agg(x order by x.id), '[]'::json) from (
    select m.id, m.sender_name as name, m.role, m.urgent, m.body, m.at, (m.sender = auth.uid()) as mine
    from family_chat m where m.family_id = fam and m.id > base order by m.id limit 100) x);
end $$;

-- ===== v1.20: aplikasi yang boleh dibuka anak saat HP terkunci (dipilih orang tua dari daftar aplikasi di HP anak) =====
alter table public.devices add column if not exists allowed_apps jsonb not null default '[]'::jsonb;

create table if not exists public.device_apps (
  device_id uuid primary key references public.devices(id) on delete cascade,
  apps jsonb not null default '[]'::jsonb,   -- [{"p":"com.whatsapp","n":"WhatsApp"}, ...]
  updated_at timestamptz not null default now()
);
alter table public.device_apps enable row level security;
revoke all on public.device_apps from anon, authenticated;

-- HP anak melaporkan daftar aplikasi terpasang
create or replace function public.report_apps(p_id uuid, p_apps jsonb) returns void
language plpgsql security definer set search_path = public as $$
begin
  perform _is_child(p_id);
  if jsonb_typeof(p_apps) <> 'array' or octet_length(p_apps::text) > 200000 then raise exception 'daftar aplikasi tidak valid'; end if;
  insert into device_apps(device_id, apps, updated_at) values (p_id, p_apps, now())
    on conflict (device_id) do update set apps = excluded.apps, updated_at = now();
end $$;

-- Orang tua membaca daftar aplikasi di HP anak
create or replace function public.get_apps(p_id uuid) returns json
language plpgsql security definer set search_path = public as $$
begin
  perform _is_parent(p_id);
  return coalesce((select json_build_object('apps', a.apps, 'at', a.updated_at) from device_apps a where a.device_id = p_id),
                  json_build_object('apps', '[]'::json, 'at', null));
end $$;

-- Orang tua menentukan aplikasi yang boleh dibuka saat terkunci (daftar nama paket)
create or replace function public.set_allowed_apps(p_id uuid, p_apps jsonb) returns void
language plpgsql security definer set search_path = public as $$
begin
  perform _is_parent(p_id);
  if jsonb_typeof(p_apps) <> 'array' or jsonb_array_length(p_apps) > 60 or octet_length(p_apps::text) > 8000 then
    raise exception 'daftar aplikasi tidak valid (maks. 60)';
  end if;
  update devices set allowed_apps = p_apps where id = p_id;
end $$;

-- ===== v1.24: kunci otomatis bila HP anak offline (anak mematikan data/Wi-Fi/mode pesawat agar tidak bisa dikunci jarak jauh) =====
alter table public.devices add column if not exists offline_lock_min int not null default 0;

create or replace function public.set_offline_lock(p_id uuid, p_min int) returns void
language plpgsql security definer set search_path = public as $$
begin
  perform _is_parent(p_id);
  if p_min < 0 or p_min > 1440 then raise exception 'menit tidak valid'; end if;
  update devices set offline_lock_min = p_min where id = p_id;
end $$;

-- ===== v1.25: kode buka kunci offline (rahasia per HP anak; kode 6 angka dihitung di aplikasi, tanpa internet) =====
alter table public.devices add column if not exists unlock_secret text not null default replace(gen_random_uuid()::text, '-', '');

-- hanya pengguna yang sudah masuk yang boleh memanggil
do $$
declare f record;
begin
  for f in select p.oid::regprocedure as sig, p.proname from pg_proc p join pg_namespace n on n.oid = p.pronamespace
    where n.nspname = 'public' and p.proname in ('_is_parent','_is_child','create_pair_code','pair_device',
      'list_devices','get_device','get_history','get_alerts','set_lock','send_command','set_rules',
      'remove_device','watch_device','report_state','report_media','fetch_commands','add_alert','get_requests','answer_time','request_time',
      'child_start_pair','child_pair_status','claim_child','set_perms_hidden','media_can_write','media_can_read','report_apps','get_apps','set_allowed_apps','set_offline_lock','chat_send','chat_fetch','_chat_ctx',
      'create_family_invite','join_family','family_info','leave_family','_my_family','_gen_code')
  loop
    execute format('revoke all on function %s from public, anon, authenticated', f.sig);
    if f.proname not like '\_%' then execute format('grant execute on function %s to authenticated', f.sig); end if;
  end loop;
end $$;


-- ===== v1.26: hemat baterai HP anak — satu panggilan menggantikan get_device + report_state + fetch_commands =====
-- (aplikasi otomatis memakai 3 panggilan lama bila fungsi ini belum ada, jadi aman dijalankan kapan saja)
create or replace function public.child_sync(p_id uuid, p_lat double precision, p_lon double precision,
  p_acc real, p_loc_age int, p_battery int, p_charging boolean, p_admin boolean, p_overlay boolean, p_usage jsonb)
returns json language plpgsql security definer set search_path = public as $$
declare dev json; cmds json;
begin
  dev := get_device(p_id);   -- null bila perangkat sudah dihapus / bukan milik pemanggil
  if dev is null then return json_build_object('device', null, 'commands', '[]'::json); end if;
  perform report_state(p_id, p_lat, p_lon, p_acc, p_loc_age, p_battery, p_charging, p_admin, p_overlay, p_usage);
  cmds := fetch_commands(p_id);
  return json_build_object('device', dev, 'commands', cmds);
end $$;

revoke all on function public.child_sync(uuid, double precision, double precision, real, int, int, boolean, boolean, boolean, jsonb) from public, anon, authenticated;
grant execute on function public.child_sync(uuid, double precision, double precision, real, int, int, boolean, boolean, boolean, jsonb) to authenticated;


-- ===== v1.26: tangkap layar HP anak atas permintaan orang tua (lewat Aksesibilitas; HP anak menampilkan notifikasi) =====
alter table public.commands drop constraint if exists commands_type_check;
alter table public.commands add constraint commands_type_check check (type in ('ring','message','photo','audio','screenshot'));

create or replace function public.report_media(p_id uuid, p_kind text, p_path text) returns void
language plpgsql security definer set search_path = public as $$
begin
  perform _is_child(p_id);
  if p_kind not in ('photo', 'audio', 'screenshot') then raise exception 'jenis media tidak dikenal'; end if;
  update devices set last_media_kind = p_kind, last_media_path = p_path, last_media_at = now() where id = p_id;
  insert into alerts(device_id, kind, body) values (p_id, p_kind,
    case when p_kind = 'photo' then '📷 Foto baru dari HP anak'
         when p_kind = 'screenshot' then '📸 Tangkapan layar baru dari HP anak'
         else '🎤 Rekaman suara baru dari HP anak' end);
end $$;

revoke all on function public.report_media(uuid, text, text) from public, anon, authenticated;
grant execute on function public.report_media(uuid, text, text) to authenticated;


-- ===== v1.26: orang tua boleh menghapus media keluarganya (dipakai otomatis setelah media disimpan ke HP orang tua) =====
drop policy if exists "jaga: keluarga hapus media" on storage.objects;
create policy "jaga: keluarga hapus media" on storage.objects for delete to authenticated
  using (bucket_id = 'media' and public.media_can_read((storage.foldername(name))[1]));


-- ===== v1.26: izin aksi jarak jauh dari HP anak (alarm, foto, tangkapan layar, rekam suara) =====
-- Anak mencentang/mencabut di menu izin HP anak (ikut disembunyikan/ditampilkan orang tua bersama menu izin).
-- Bila dicabut: send_command menolak di server, dan HP anak sendiri juga tidak menjalankannya.
alter table public.devices add column if not exists allow_ring boolean not null default true;
alter table public.devices add column if not exists allow_photo boolean not null default true;
alter table public.devices add column if not exists allow_screenshot boolean not null default true;
alter table public.devices add column if not exists allow_audio boolean not null default true;

create or replace function public.set_remote_allow(p_id uuid, p_ring boolean, p_photo boolean, p_screenshot boolean, p_audio boolean)
returns void language plpgsql security definer set search_path = public as $$
begin
  perform _is_child(p_id);
  update devices set allow_ring = p_ring, allow_photo = p_photo, allow_screenshot = p_screenshot, allow_audio = p_audio
    where id = p_id;
end $$;

revoke all on function public.set_remote_allow(uuid, boolean, boolean, boolean, boolean) from public, anon, authenticated;
grant execute on function public.set_remote_allow(uuid, boolean, boolean, boolean, boolean) to authenticated;

create or replace function public.send_command(p_id uuid, p_type text, p_body text) returns void
language plpgsql security definer set search_path = public as $$
declare d devices%rowtype;
begin
  perform _is_parent(p_id);
  select * into d from devices where id = p_id;
  if (p_type = 'ring' and not d.allow_ring) or (p_type = 'photo' and not d.allow_photo)
     or (p_type = 'screenshot' and not d.allow_screenshot) or (p_type = 'audio' and not d.allow_audio) then
    raise exception 'tidak diizinkan di HP anak';
  end if;
  insert into commands(device_id, type, body) values (p_id, p_type, left(coalesce(p_body, ''), 300));
end $$;

revoke all on function public.send_command(uuid, text, text) from public, anon, authenticated;
grant execute on function public.send_command(uuid, text, text) to authenticated;
