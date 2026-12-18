// Carnet Mobile Money · actions du superadmin sur un compte client.
//
// Appelée par le tableau de bord avec le jeton du superadmin :
//   { action: "reinitialiser_code", user_id } → nouveau code secret provisoire (8 caractères), renvoyé une seule fois.
// Le client devra choisir son propre code à sa prochaine connexion (user_metadata.code_provisoire).
// Chaque action est notée dans public.admin_journal.

import { createClient } from "jsr:@supabase/supabase-js@2";

const URL = Deno.env.get("SUPABASE_URL")!;
const SERVICE = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
const admin = createClient(URL, SERVICE, { auth: { persistSession: false } });

/** Sans caractères faciles à confondre à l'oral ou à l'écrit (0/O, 1/I/L). */
const ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
const LIMITE_HEURE = 20;

const CORS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { ...CORS, "Content-Type": "application/json" } });
}

function codeProvisoire(n = 8): string {
  const out: string[] = [];
  const buf = new Uint8Array(1);
  while (out.length < n) {
    crypto.getRandomValues(buf);
    // Rejet des valeurs hors du plus grand multiple de la taille de l'alphabet : tirage uniforme.
    if (buf[0] < 256 - (256 % ALPHABET.length)) out.push(ALPHABET[buf[0] % ALPHABET.length]);
  }
  return out.join("");
}

Deno.serve(async (req) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: CORS });
  if (req.method !== "POST") return json({ erreur: "POST attendu." }, 405);
  const jwt = (req.headers.get("Authorization") ?? "").replace(/^Bearer\s+/i, "");
  const { data: u, error: ue } = await admin.auth.getUser(jwt);
  if (ue || !u?.user) return json({ erreur: "Connectez-vous d'abord." }, 401);
  const { data: estAdmin } = await admin.from("admin").select("user_id").eq("user_id", u.user.id).maybeSingle();
  if (!estAdmin) return json({ erreur: "Réservé au superadmin." }, 403);

  let b: Record<string, unknown> = {};
  try { b = await req.json(); } catch { /* vide */ }

  try {
    if (b.action === "reinitialiser_code") {
      const cible = String(b.user_id ?? "");
      if (!/^[0-9a-f-]{36}$/i.test(cible)) return json({ erreur: "Compte invalide." }, 400);
      const { data: cibleAdmin } = await admin.from("admin").select("user_id").eq("user_id", cible).maybeSingle();
      if (cibleAdmin) return json({ erreur: "Le code d'un superadmin se change dans Supabase (Authentication → Users)." }, 400);
      const depuis = new Date(Date.now() - 3600_000).toISOString();
      const { count } = await admin.from("admin_journal").select("id", { count: "exact", head: true })
        .eq("admin_id", u.user.id).eq("action", "reinitialiser_code").gte("cree", depuis);
      if ((count ?? 0) >= LIMITE_HEURE) return json({ erreur: "Trop de réinitialisations en une heure. Réessayez plus tard." }, 429);

      const { data: cu, error: ce } = await admin.auth.admin.getUserById(cible);
      if (ce || !cu?.user) return json({ erreur: "Compte introuvable." }, 404);
      const code = codeProvisoire();
      const meta = { ...(cu.user.user_metadata ?? {}), code_provisoire: true };
      const { error: me } = await admin.auth.admin.updateUserById(cible, { password: code, user_metadata: meta });
      if (me) throw new Error(me.message);
      const telephone = String(meta.telephone ?? (cu.user.email ?? "").split("@")[0].replace(/^237/, ""));
      await admin.from("admin_journal").insert({ admin_id: u.user.id, action: "reinitialiser_code", user_id: cible, detail: "Code provisoire" });
      return json({ ok: true, code, telephone });
    }
    return json({ erreur: "Action inconnue." }, 400);
  } catch (x) {
    return json({ erreur: String(x instanceof Error ? x.message : x) }, 500);
  }
});
