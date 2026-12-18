-- Carnet Mobile Money · réinitialisation du code secret d'un client par le superadmin.
-- À exécuter UNE fois dans Supabase → SQL Editor, après modeles.sql. Peut être relancé sans danger.
-- La réinitialisation elle-même passe par la fonction Edge « admin-compte » (seule la clé de service peut changer
-- un mot de passe) ; chaque action du superadmin est notée ici.

create table if not exists public.admin_journal (
  id bigserial primary key,
  admin_id uuid not null references auth.users (id) on delete cascade,
  action text not null,
  user_id uuid references auth.users (id) on delete set null,
  detail text not null default '',
  cree timestamptz not null default now()
);
create index if not exists admin_journal_user on public.admin_journal (user_id, cree desc);
create index if not exists admin_journal_admin on public.admin_journal (admin_id, cree desc);

alter table public.admin_journal enable row level security;
revoke all on public.admin_journal from anon, authenticated;
revoke all on sequence public.admin_journal_id_seq from anon, authenticated;

-- Superadmin : actions notées sur un compte (ou les 100 dernières).
create or replace function public.admin_journal(p_user uuid default null) returns json
language plpgsql security definer set search_path = public as $$
begin
  perform public.verifier_admin();
  return (select coalesce(json_agg(json_build_object('action', j.action, 'user_id', j.user_id, 'detail', j.detail, 'cree', j.cree,
            'telephone', (select telephone from public.profil p where p.user_id = j.user_id)) order by j.cree desc), '[]'::json)
          from (select * from public.admin_journal where p_user is null or user_id = p_user order by cree desc limit 100) j);
end $$;

revoke all on function public.admin_journal(uuid) from public, anon, authenticated;
grant execute on function public.admin_journal(uuid) to authenticated;
