-- =====================================================================
--  MambaVision · Panel de tokens
--  Pega TODO este archivo en Supabase → SQL Editor → New query → Run.
--  Se puede correr otra vez sin borrar nada (sirve para actualizar).
--
--  El PRIMER usuario que se registre en el panel queda como ADMIN.
--  Los demás quedan como vendedores desactivados hasta que el admin los active.
-- =====================================================================

-- ---------- Tablas ----------
create table if not exists public.panel_users (
  id         uuid primary key references auth.users(id) on delete cascade,
  username   text unique not null,
  role       text not null default 'reseller' check (role in ('admin','reseller')),
  credits    int  not null default 0,
  active     boolean not null default false,
  created_at timestamptz not null default now()
);

create table if not exists public.clients (
  id          uuid primary key default gen_random_uuid(),
  token       text unique not null,
  name        text not null default '',
  note        text not null default '',
  created_by  uuid references public.panel_users(id) on delete set null,
  expires_at  timestamptz not null,
  max_devices int not null default 1 check (max_devices between 1 and 5),
  is_demo     boolean not null default false,
  active      boolean not null default true,
  created_at  timestamptz not null default now()
);
create index if not exists clients_created_by on public.clients(created_by);

create table if not exists public.client_devices (
  client_id   uuid references public.clients(id) on delete cascade,
  device_id   text not null,
  device_name text not null default '',
  first_seen  timestamptz not null default now(),
  last_seen   timestamptz not null default now(),
  primary key (client_id, device_id)
);

-- equipos que ya usaron su demo desde la app (una por equipo)
create table if not exists public.demo_devices (
  device_id  text primary key,
  created_at timestamptz not null default now()
);

create table if not exists public.credit_log (
  id         bigint generated always as identity primary key,
  user_id    uuid references public.panel_users(id) on delete cascade,
  delta      int  not null,
  reason     text not null,
  by_user    uuid,
  created_at timestamptz not null default now()
);

create table if not exists public.panel_settings (
  id                     int primary key default 1 check (id = 1),
  demo_hours             int  not null default 24,
  app_demos              boolean not null default true,
  reseller_demos_per_day int  not null default 10,
  message                text not null default ''
);
insert into public.panel_settings(id) values (1) on conflict do nothing;

-- Lista que recibe la app al activar el código (Xtream / M3U / add-ons / TMDB)
alter table public.clients        add column if not exists config jsonb not null default '{}';
alter table public.panel_settings add column if not exists config jsonb not null default '{}';

-- ---------- Ayudantes ----------
create or replace function public.is_admin() returns boolean
language sql stable security definer set search_path = public as $$
  select exists(select 1 from panel_users where id = auth.uid() and role = 'admin' and active);
$$;

-- Código tipo ABCD-EFGH-JKLM (sin 0/O ni 1/I para no confundir)
create or replace function public.gen_token() returns text
language plpgsql set search_path = public as $$
declare
  chars text := 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
  b bytea; t text; idx int[] := array[0,1,2,3,4,5,9,10,11,12,13,14]; i int;
begin
  loop
    b := uuid_send(gen_random_uuid());
    t := '';
    foreach i in array idx loop
      t := t || substr(chars, 1 + (get_byte(b, i) % 32), 1);
    end loop;
    t := substr(t,1,4) || '-' || substr(t,5,4) || '-' || substr(t,9,4);
    exit when not exists(select 1 from clients where token = t);
  end loop;
  return t;
end $$;

create or replace function public.norm_token(p text) returns text
language sql immutable as $$ select regexp_replace(upper(coalesce(p,'')), '[^A-Z0-9]', '', 'g') $$;

-- Busca el usuario del panel que hace la llamada y verifica que esté activo
create or replace function public.panel_me() returns public.panel_users
language plpgsql stable security definer set search_path = public as $$
declare v panel_users;
begin
  select * into v from panel_users where id = auth.uid();
  if v.id is null or not v.active then raise exception 'Tu cuenta no está activa. Pídele al admin que la active.'; end if;
  return v;
end $$;

-- ¿Puedo tocar este cliente?
create or replace function public.own_client(p_id uuid) returns public.clients
language plpgsql stable security definer set search_path = public as $$
declare me panel_users := panel_me(); c clients;
begin
  select * into c from clients where id = p_id;
  if c.id is null then raise exception 'Cliente no existe'; end if;
  if me.role <> 'admin' and c.created_by is distinct from me.id then raise exception 'Ese cliente no es tuyo'; end if;
  return c;
end $$;

-- Cobra créditos (el admin no paga)
create or replace function public.charge(me public.panel_users, p_amount int, p_reason text) returns void
language plpgsql security definer set search_path = public as $$
begin
  if me.role = 'admin' or p_amount <= 0 then return; end if;
  update panel_users set credits = credits - p_amount where id = me.id and credits >= p_amount;
  if not found then raise exception 'No tienes créditos suficientes (necesitas %)', p_amount; end if;
  insert into credit_log(user_id, delta, reason, by_user) values (me.id, -p_amount, p_reason, me.id);
end $$;

-- ---------- Registro automático al crear usuario ----------
create or replace function public.on_new_user() returns trigger
language plpgsql security definer set search_path = public as $$
declare is_first boolean;
begin
  select not exists(select 1 from panel_users) into is_first;
  insert into panel_users(id, username, role, active)
  values (new.id,
          lower(coalesce(nullif(new.raw_user_meta_data->>'username',''), split_part(new.email,'@',1))),
          case when is_first then 'admin' else 'reseller' end,
          is_first);
  return new;
end $$;
drop trigger if exists trg_panel_new_user on auth.users;
create trigger trg_panel_new_user after insert on auth.users
  for each row execute function public.on_new_user();

-- ---------- Clientes (panel) ----------
create or replace function public.create_client(p_name text, p_months int, p_devices int default 1, p_note text default '')
returns public.clients language plpgsql security definer set search_path = public as $$
declare me panel_users := panel_me(); c clients;
begin
  if p_months not in (1,3,6,12) then raise exception 'Meses inválidos'; end if;
  if p_devices not between 1 and 5 then raise exception 'Dispositivos: de 1 a 5'; end if;
  perform charge(me, p_months, 'Cliente nuevo: ' || coalesce(p_name,'') || ' (' || p_months || ' mes)');
  insert into clients(token, name, note, created_by, expires_at, max_devices)
  values (gen_token(), coalesce(p_name,''), coalesce(p_note,''), me.id, now() + make_interval(months => p_months), p_devices)
  returning * into c;
  return c;
end $$;

create or replace function public.create_demo(p_name text default 'Demo')
returns public.clients language plpgsql security definer set search_path = public as $$
declare me panel_users := panel_me(); s panel_settings; n int; c clients;
begin
  select * into s from panel_settings where id = 1;
  if me.role <> 'admin' then
    select count(*) into n from clients
      where created_by = me.id and is_demo and created_at > now() - interval '1 day';
    if n >= s.reseller_demos_per_day then raise exception 'Llegaste al límite de % demos por día', s.reseller_demos_per_day; end if;
  end if;
  insert into clients(token, name, created_by, expires_at, max_devices, is_demo)
  values (gen_token(), coalesce(nullif(p_name,''),'Demo'), me.id, now() + make_interval(hours => s.demo_hours), 1, true)
  returning * into c;
  return c;
end $$;

create or replace function public.renew_client(p_id uuid, p_months int)
returns public.clients language plpgsql security definer set search_path = public as $$
declare me panel_users := panel_me(); c clients := own_client(p_id);
begin
  if p_months not in (1,3,6,12) then raise exception 'Meses inválidos'; end if;
  perform charge(me, p_months, 'Renovación: ' || c.name || ' (' || p_months || ' mes)');
  update clients set expires_at = greatest(expires_at, now()) + make_interval(months => p_months),
                     is_demo = false, active = true
   where id = p_id returning * into c;
  return c;
end $$;

create or replace function public.update_client(p_id uuid, p_name text, p_note text, p_devices int)
returns public.clients language plpgsql security definer set search_path = public as $$
declare c clients := own_client(p_id);
begin
  if p_devices not between 1 and 5 then raise exception 'Dispositivos: de 1 a 5'; end if;
  update clients set name = coalesce(p_name,''), note = coalesce(p_note,''), max_devices = p_devices
   where id = p_id returning * into c;
  return c;
end $$;

create or replace function public.set_client_active(p_id uuid, p_active boolean)
returns void language plpgsql security definer set search_path = public as $$
declare c clients := own_client(p_id);
begin update clients set active = p_active where id = c.id; end $$;

create or replace function public.reset_devices(p_id uuid)
returns void language plpgsql security definer set search_path = public as $$
declare c clients := own_client(p_id);
begin delete from client_devices where client_id = c.id; end $$;

create or replace function public.delete_client(p_id uuid)
returns void language plpgsql security definer set search_path = public as $$
declare c clients := own_client(p_id);
begin delete from clients where id = c.id; end $$;

-- ---------- Vendedores (solo admin) ----------
create or replace function public.set_user_active(p_id uuid, p_active boolean)
returns void language plpgsql security definer set search_path = public as $$
begin
  if not is_admin() then raise exception 'Solo el admin'; end if;
  if p_id = auth.uid() then raise exception 'No puedes desactivarte a ti mismo'; end if;
  update panel_users set active = p_active where id = p_id;
end $$;

create or replace function public.add_credits(p_id uuid, p_amount int, p_reason text default '')
returns int language plpgsql security definer set search_path = public as $$
declare v int;
begin
  if not is_admin() then raise exception 'Solo el admin'; end if;
  update panel_users set credits = greatest(0, credits + p_amount) where id = p_id returning credits into v;
  if v is null then raise exception 'Vendedor no existe'; end if;
  insert into credit_log(user_id, delta, reason, by_user)
  values (p_id, p_amount, coalesce(nullif(p_reason,''), case when p_amount >= 0 then 'Recarga' else 'Ajuste' end), auth.uid());
  return v;
end $$;

create or replace function public.save_settings(p_demo_hours int, p_app_demos boolean, p_per_day int, p_message text)
returns void language plpgsql security definer set search_path = public as $$
begin
  if not is_admin() then raise exception 'Solo el admin'; end if;
  update panel_settings set demo_hours = greatest(1, least(p_demo_hours, 168)), app_demos = p_app_demos,
         reseller_demos_per_day = greatest(0, p_per_day), message = coalesce(p_message,'') where id = 1;
end $$;

-- Lista propia de un cliente (sus datos de Xtream, su M3U…). Vacío = usa la lista general.
create or replace function public.set_client_config(p_id uuid, p_config jsonb)
returns void language plpgsql security definer set search_path = public as $$
declare c clients := own_client(p_id);
begin
  update clients set config = coalesce(p_config, '{}'::jsonb) where id = c.id;
end $$;

-- Lista general: la reciben todos los clientes (lo que el cliente tenga propio la reemplaza)
create or replace function public.save_default_config(p_config jsonb)
returns void language plpgsql security definer set search_path = public as $$
begin
  if not is_admin() then raise exception 'Solo el admin'; end if;
  update panel_settings set config = coalesce(p_config, '{}'::jsonb) where id = 1;
end $$;

-- ---------- Lo que llama la APP (sin login) ----------
create or replace function public.validate_token(p_token text, p_device text, p_device_name text default '')
returns json language plpgsql security definer set search_path = public as $$
declare c clients; s panel_settings; n int;
begin
  if length(coalesce(p_device,'')) not between 4 and 80 then
    return json_build_object('ok', false, 'reason', 'device', 'msg', 'Equipo no reconocido');
  end if;
  select * into s from panel_settings where id = 1;
  select * into c from clients where norm_token(token) = norm_token(p_token);
  if c.id is null then
    return json_build_object('ok', false, 'reason', 'invalid', 'msg', 'Ese código no existe. Revísalo bien.');
  end if;
  if not c.active then
    return json_build_object('ok', false, 'reason', 'disabled', 'msg', 'Tu código está desactivado. Habla con tu vendedor.');
  end if;
  if c.expires_at < now() then
    return json_build_object('ok', false, 'reason', 'expired',
      'msg', case when c.is_demo then 'Tu demo terminó. Pide tu código para seguir viendo.'
                  else 'Tu código venció. Habla con tu vendedor para renovar.' end);
  end if;
  if exists(select 1 from client_devices where client_id = c.id and device_id = p_device) then
    update client_devices set last_seen = now(), device_name = left(coalesce(p_device_name,''), 60)
     where client_id = c.id and device_id = p_device;
  else
    select count(*) into n from client_devices where client_id = c.id;
    if n >= c.max_devices then
      return json_build_object('ok', false, 'reason', 'devices',
        'msg', 'Este código ya se usa en ' || n || ' equipo(s), que es el máximo. Pide a tu vendedor que lo libere.');
    end if;
    insert into client_devices(client_id, device_id, device_name) values (c.id, p_device, left(coalesce(p_device_name,''), 60));
  end if;
  return json_build_object('ok', true, 'token', c.token, 'name', c.name, 'demo', c.is_demo,
    'expires', (extract(epoch from c.expires_at) * 1000)::bigint, 'message', s.message,
    'config', s.config || c.config);
end $$;

create or replace function public.request_demo(p_device text, p_device_name text default '')
returns json language plpgsql security definer set search_path = public as $$
declare s panel_settings; c clients;
begin
  if length(coalesce(p_device,'')) not between 4 and 80 then
    return json_build_object('ok', false, 'reason', 'device', 'msg', 'Equipo no reconocido');
  end if;
  select * into s from panel_settings where id = 1;
  if not s.app_demos then
    return json_build_object('ok', false, 'reason', 'off', 'msg', 'Las pruebas gratis están apagadas. Pide tu código a un vendedor.');
  end if;
  begin
    insert into demo_devices(device_id) values (p_device);
  exception when unique_violation then
    return json_build_object('ok', false, 'reason', 'used', 'msg', 'Este equipo ya usó su prueba gratis.');
  end;
  insert into clients(token, name, note, expires_at, max_devices, is_demo)
  values (gen_token(), 'Demo app', left(coalesce(p_device_name,''), 60), now() + make_interval(hours => s.demo_hours), 1, true)
  returning * into c;
  insert into client_devices(client_id, device_id, device_name) values (c.id, p_device, left(coalesce(p_device_name,''), 60));
  return json_build_object('ok', true, 'token', c.token, 'name', c.name, 'demo', true,
    'expires', (extract(epoch from c.expires_at) * 1000)::bigint, 'message', s.message,
    'config', s.config);
end $$;

-- ---------- Seguridad (RLS) ----------
alter table public.panel_users    enable row level security;
alter table public.clients        enable row level security;
alter table public.client_devices enable row level security;
alter table public.demo_devices   enable row level security;
alter table public.credit_log     enable row level security;
alter table public.panel_settings enable row level security;

drop policy if exists pu_read on public.panel_users;
create policy pu_read on public.panel_users for select to authenticated using (id = auth.uid() or is_admin());
drop policy if exists cl_read on public.clients;
create policy cl_read on public.clients for select to authenticated using (created_by = auth.uid() or is_admin());
drop policy if exists cd_read on public.client_devices;
create policy cd_read on public.client_devices for select to authenticated
  using (exists(select 1 from clients c where c.id = client_id and (c.created_by = auth.uid() or is_admin())));
drop policy if exists log_read on public.credit_log;
create policy log_read on public.credit_log for select to authenticated using (user_id = auth.uid() or is_admin());
drop policy if exists set_read on public.panel_settings;
create policy set_read on public.panel_settings for select to authenticated using (true);
-- Nadie escribe directo en las tablas: todo pasa por las funciones de arriba.
grant usage on schema public to anon, authenticated;
grant select on public.panel_users, public.clients, public.client_devices,
  public.credit_log, public.panel_settings to authenticated;

-- ---------- Permisos de las funciones ----------
revoke execute on all functions in schema public from public, anon;
grant execute on function public.validate_token(text, text, text) to anon, authenticated;
grant execute on function public.request_demo(text, text)         to anon, authenticated;
grant execute on function public.is_admin()                        to authenticated;
grant execute on function public.create_client(text, int, int, text) to authenticated;
grant execute on function public.create_demo(text)                  to authenticated;
grant execute on function public.renew_client(uuid, int)            to authenticated;
grant execute on function public.update_client(uuid, text, text, int) to authenticated;
grant execute on function public.set_client_active(uuid, boolean)   to authenticated;
grant execute on function public.reset_devices(uuid)                to authenticated;
grant execute on function public.delete_client(uuid)                to authenticated;
grant execute on function public.set_user_active(uuid, boolean)     to authenticated;
grant execute on function public.add_credits(uuid, int, text)       to authenticated;
grant execute on function public.save_settings(int, boolean, int, text) to authenticated;
grant execute on function public.set_client_config(uuid, jsonb)     to authenticated;
grant execute on function public.save_default_config(jsonb)         to authenticated;
revoke execute on function public.gen_token(), public.panel_me(), public.own_client(uuid),
  public.charge(public.panel_users, int, text) from authenticated;
