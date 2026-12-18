package cm.carnet.mobilemoney;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Import et export des catégories de l'utilisateur, gratuits.
 *  - Fichier Excel ou CSV : colonnes « Nom » et « Type » (Recette, Charge, Hors résultat), « Sens » facultatif pour
 *    Hors résultat (Entrée, Sortie, Les deux). Sans ligne de titres : 1re colonne = nom, 2e = type.
 *  - Listes prêtes par métier.
 *  - Export dans le même format, pour réimporter ailleurs.
 * Les doublons (nom déjà pris par une catégorie fournie ou créée) sont ignorés.
 * Classe Java pure, testable sur ordinateur.
 */
public final class ImportCategories {
    private ImportCategories() {}

    public static final class Proposee {
        public String nom;
        /** +1 recette, -1 charge, 0 hors résultat. */
        public int type;
        /** Hors résultat : +1 entrées, -1 sorties, 0 les deux. */
        public int sens;
        public boolean masquee;

        public Proposee(String nom, int type, int sens) {
            this.nom = nom;
            this.type = type;
            this.sens = sens;
        }

        public String typeTexte() {
            return type > 0 ? "Recette" : type < 0 ? "Charge" : "Hors résultat" + (sens > 0 ? " (entrées)" : sens < 0 ? " (sorties)" : "");
        }

        /** Catégorie prête à enregistrer. */
        public Caisse.Perso perso() {
            Caisse.Perso p = new Caisse.Perso();
            p.code = Caisse.nouveauCode(type);
            p.nom = nom;
            p.sens = type > 0 ? 1 : type < 0 ? -1 : sens;
            p.masquee = masquee;
            p.maj = System.currentTimeMillis();
            return p;
        }
    }

    public static final class Resultat {
        public final List<Proposee> nouvelles = new ArrayList<>();
        /** Lignes ignorées, avec la raison. */
        public final List<String> ignorees = new ArrayList<>();
    }

    /** Lit un fichier .xlsx ou .csv (détecté par son contenu). */
    public static Resultat lire(byte[] fichier) throws IOException {
        List<List<String>> lignes = fichier.length > 1 && fichier[0] == 'P' && fichier[1] == 'K'
                ? Xlsx.tableau(Xlsx.lire(fichier)) : Xlsx.csv(fichier);
        return depuis(lignes, existants());
    }

    /** Noms déjà pris (catégories fournies et créées), normalisés. */
    public static Set<String> existants() {
        Set<String> s = new HashSet<>();
        for (String c : Caisse.CATEGORIES) { s.add(cle(Caisse.categorieNom(c))); s.add(cle(Caisse.court(c))); }
        for (Caisse.Perso p : Caisse.creees()) if (p.nom != null) s.add(cle(p.nom));
        return s;
    }

    public static Resultat depuis(List<List<String>> lignes, Set<String> pris) {
        Resultat r = new Resultat();
        int colNom = 0, colType = 1, colSens = -1, colMasquee = -1, debut = 0;
        // Ligne de titres dans les 5 premières lignes.
        for (int i = 0; i < Math.min(5, lignes.size()); i++) {
            List<String> l = lignes.get(i);
            int n = -1, t = -1, s = -1, m = -1;
            for (int j = 0; j < l.size(); j++) {
                String h = cle(l.get(j));
                if (n < 0 && h.matches("(nom|categorie|categories|libelle|intitule|rubrique|poste|name)( de la categorie)?")) n = j;
                else if (t < 0 && h.matches("(type|nature|genre|classe)")) t = j;
                else if (s < 0 && h.matches("(sens|direction)")) s = j;
                else if (m < 0 && h.matches("(masquee|cachee|masque)")) m = j;
            }
            if (n >= 0) { colNom = n; colType = t; colSens = s; colMasquee = m; debut = i + 1; break; }
        }
        Set<String> vus = new HashSet<>(pris);
        for (int i = debut; i < lignes.size(); i++) {
            List<String> l = lignes.get(i);
            String nom = colNom < l.size() ? l.get(colNom).trim().replaceAll("\\s+", " ") : "";
            if (nom.isEmpty()) continue;
            if (nom.length() > 40) nom = nom.substring(0, 40).trim();
            String ty = colType >= 0 && colType < l.size() ? l.get(colType) : "";
            Integer type = type(ty);
            if (type == null) { r.ignorees.add("« " + nom + " » : type « " + ty + " » inconnu (Recette, Charge ou Hors résultat)."); continue; }
            int sens = 0;
            if (type == 0 && colSens >= 0 && colSens < l.size()) sens = sens(l.get(colSens));
            if (type == 0 && (colSens < 0) && ty != null) sens = sens(ty);
            if (!vus.add(cle(nom))) { r.ignorees.add("« " + nom + " » : existe déjà."); continue; }
            Proposee p = new Proposee(nom, type, sens);
            if (colMasquee >= 0 && colMasquee < l.size()) p.masquee = cle(l.get(colMasquee)).matches("(oui|o|yes|x|1|vrai)");
            r.nouvelles.add(p);
        }
        return r;
    }

    /** +1 recette, -1 charge, 0 hors résultat, null si inconnu. Vide : hors résultat. */
    static Integer type(String t) {
        String s = cle(t);
        if (s.isEmpty()) return 0;
        if (s.matches("(\\+|r|recette|recettes|vente|ventes|produit|produits|revenu|revenus|entree|entrees|gain|gains|credit)( .*)?")) return 1;
        if (s.matches("(-|−|c|charge|charges|depense|depenses|sortie|sorties|cout|couts|frais|achat|achats|debit)( .*)?")) return -1;
        if (s.matches("(0|h|hors|hors resultat|neutre|autre|transfert|mouvement|hors result)( .*)?")) return 0;
        return null;
    }

    static int sens(String t) {
        String s = cle(t);
        if (s.matches(".*\\b(entree|entrees|recu|recus|\\+)\\b.*") && !s.contains("sortie")) return 1;
        if (s.matches(".*\\b(sortie|sorties|paye|payes|-)\\b.*") && !s.contains("entree")) return -1;
        return 0;
    }

    static String cle(String s) {
        return SmsParser.norm(s == null ? "" : s).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9+\\-− ]", " ").replaceAll("\\s+", " ").trim();
    }

    // ---------- Listes par métier ----------

    /** Métier, description, puis catégories « nom|type|sens » (type R, C ou H ; sens E, S ou vide). */
    public static final String[][] METIERS = {
            {"Boutique / épicerie", "Commerce de détail et de gros",
                    "Vente au détail|R", "Vente en gros|R", "Vente de crédit téléphone|R",
                    "Emballages et sachets|C", "Transport de marchandises|C", "Produits périmés et casse|C", "Gardiennage|C"},
            {"Restaurant / maquis", "Repas, boissons, vente à emporter",
                    "Repas sur place|R", "Plats à emporter|R", "Boissons|R",
                    "Vivres du marché|C", "Gaz et charbon|C", "Achat de boissons|C", "Aide-cuisinière|C"},
            {"Salon de coiffure / beauté", "Coiffure, tresses, soins",
                    "Coiffure|R", "Tresses et mèches|R", "Manucure et soins|R", "Vente de produits|R",
                    "Produits de coiffure|C", "Mèches et perruques|C", "Paie des coiffeuses|C"},
            {"Couture", "Confection et retouches",
                    "Confection|R", "Retouches|R",
                    "Tissus|C", "Fournitures (fils, boutons)|C", "Entretien de la machine|C"},
            {"Moto-taxi / taxi", "Transport de personnes",
                    "Courses|R", "Location du véhicule|R",
                    "Carburant|C", "Réparations et pièces|C", "Versement au propriétaire|C", "Contrôles et amendes|C"},
            {"Agriculture / élevage", "Récoltes, animaux",
                    "Vente de récolte|R", "Vente d'animaux|R",
                    "Semences et engrais|C", "Aliments du bétail|C", "Main-d'œuvre|C", "Soins vétérinaires|C"},
            {"Particulier / ménage", "Salaire et dépenses de la maison",
                    "Salaire reçu|R", "Activité secondaire|R",
                    "Nourriture|C", "Scolarité|C", "Santé|C", "Habillement|C",
                    "Aide à la famille|H|S", "Église ou association|H|S", "Argent reçu de la famille|H|E"},
    };

    /** Catégories d'un métier, sans celles qui existent déjà. */
    public static Resultat metier(int i, Set<String> pris) {
        Resultat r = new Resultat();
        Set<String> vus = new HashSet<>(pris);
        String[] m = METIERS[i];
        for (int k = 2; k < m.length; k++) {
            String[] p = m[k].split("\\|");
            int type = "R".equals(p[1]) ? 1 : "C".equals(p[1]) ? -1 : 0;
            int sens = p.length > 2 ? ("E".equals(p[2]) ? 1 : "S".equals(p[2]) ? -1 : 0) : 0;
            if (!vus.add(cle(p[0]))) { r.ignorees.add("« " + p[0] + " » : existe déjà."); continue; }
            r.nouvelles.add(new Proposee(p[0], type, sens));
        }
        return r;
    }

    // ---------- Export ----------

    public static byte[] exporter(List<Caisse.Perso> mes) throws IOException {
        XlsxWriter w = new XlsxWriter();
        XlsxWriter.Sheet s = w.sheet("Catégories", 34, 16, 14, 10);
        s.row("Nom", "Type", "Sens", "Masquée");
        for (Caisse.Perso p : mes) {
            if (p.code == null || p.nom == null) continue;
            String type = p.code.startsWith(Caisse.PREFIXE_RECETTE) ? "Recette" : p.code.startsWith(Caisse.PREFIXE_CHARGE) ? "Charge" : "Hors résultat";
            String sens = !"Hors résultat".equals(type) ? "" : p.sens > 0 ? "Entrée" : p.sens < 0 ? "Sortie" : "Les deux";
            s.row(p.nom, type, sens, p.masquee ? "Oui" : "");
        }
        return w.bytes();
    }
}
