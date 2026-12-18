-- Carnet Mobile Money · modèles d'export Excel de l'utilisateur.
-- À exécuter UNE fois dans Supabase → SQL Editor, après epargne.sql. Peut être relancé sans danger.
-- Le fichier du modèle (.xlsx, 400 Ko au plus) est gardé en base64, commun à tous les téléphones du compte.
-- annule = 1 : supprimé (gardé pour la synchronisation, fichier vidé).

create table if not exists public.modele_export (
  user_id uuid not null default auth.uid() references auth.users (id) on delete cascade,
  id text not null,
  nom text,
  fichier text check (length(fichier) <= 600000),
  annule integer not null default 0,
  maj bigint not null default 0,
  primary key (user_id, id)
);
create index if not exists modele_export_maj on public.modele_export (user_id, maj);

alter table public.modele_export enable row level security;
drop policy if exists proprietaire on public.modele_export;
create policy proprietaire on public.modele_export for all to authenticated
  using (user_id = (select auth.uid())) with check (user_id = (select auth.uid()));
revoke all on public.modele_export from anon;
grant select, insert, update, delete on public.modele_export to authenticated;
