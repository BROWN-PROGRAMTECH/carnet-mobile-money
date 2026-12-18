package cm.carnet.mobilemoney;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Modèles d'export Excel de l'utilisateur.
 * Le modèle est un fichier .xlsx préparé dans Excel (logo, couleurs, colonnes) avec des balises :
 *  - dans une ligne, des balises d'opération ({date}, {montant}, {categorie}…) : cette ligne est répétée pour chaque
 *    opération de la période, avec sa mise en forme ; ce qui est en dessous descend d'autant ;
 *  - n'importe où, des balises de résumé ({periode}, {ventes}, {resultat}, {cloture}…) ;
 *  - facultatif, par feuille : {filtre:entrees}, {filtre:sorties}, {filtre:om}, {filtre:momo}, {filtre:especes}, {filtre:banques}.
 * Sans balise, les titres de colonnes d'un tableau existant sont reconnus (« Date », « Montant », « Client »…) et,
 * une fois confirmés, transformés en balises.
 * Classe Java pure, testable sur ordinateur.
 */
public final class Modele {
    private Modele() {}

    /** Balises d'opération : clé, libellé. */
    public static final String[][] CHAMPS = {
            {"date", "Date et heure"}, {"jour", "Date"}, {"heure", "Heure"}, {"compte", "Compte (OM, MoMo, banque, espèces)"},
            {"type", "Type d'opération"}, {"sens", "Entrée ou sortie"}, {"montant", "Montant"}, {"montant_signe", "Montant signé (+ / −)"},
            {"entree", "Montant si entrée"}, {"sortie", "Montant si sortie"}, {"frais", "Frais"}, {"categorie", "Catégorie"},
            {"motif", "Motif"}, {"contrepartie", "Client ou fournisseur"}, {"numero", "Numéro de téléphone"}, {"id", "ID de transaction"},
            {"solde", "Solde du compte après"}, {"solde_om", "Solde OM après"}, {"solde_momo", "Solde MoMo après"},
            {"solde_especes", "Espèces après"}, {"total", "Total des comptes après"}, {"controle", "Contrôle"},
    };

    /** Balises de résumé : clé, libellé. */
    public static final String[][] RESUME = {
            {"periode", "Période exportée"}, {"date_export", "Date de l'export"}, {"nom", "Nom de la caisse"},
            {"ventes", "Ventes"}, {"achats", "Achats"}, {"charges", "Charges"}, {"frais_total", "Frais"}, {"depenses", "Achats + charges + frais"},
            {"resultat", "Résultat"}, {"entrees", "Total des entrées"}, {"sorties", "Total des sorties"}, {"nb_operations", "Nombre d'opérations"},
            {"ouverture", "Total des comptes au début"}, {"cloture", "Total des comptes à la fin"},
            {"ouverture_om", "OM au début"}, {"cloture_om", "OM à la fin"}, {"ouverture_momo", "MoMo au début"}, {"cloture_momo", "MoMo à la fin"},
            {"ouverture_especes", "Espèces au début"}, {"cloture_especes", "Espèces à la fin"},
    };

    static final Pattern BALISE = Pattern.compile("\\{([a-z_]+(?::[a-z]+)?)\\}");
    static final Set<String> LIGNE_CLES = new HashSet<>(), RESUME_CLES = new HashSet<>();

    static {
        for (String[] c : CHAMPS) LIGNE_CLES.add(c[0]);
        for (String[] c : RESUME) RESUME_CLES.add(c[0]);
    }

    public static String libelle(String cle) {
        for (String[] c : CHAMPS) if (c[0].equals(cle)) return c[1];
        for (String[] c : RESUME) if (c[0].equals(cle)) return c[1];
        return cle;
    }

    // ---------- Analyse d'un fichier importé ----------

    public static final class Examen {
        /** Le fichier contient des balises : il est prêt à servir. */
        public boolean balises;
        public int lignesBalisees, resumes;
        /** Sinon : tableau reconnu (feuille, ligne de titres), titres et champ proposé par colonne. */
        public Xlsx.Feuille feuille;
        public int entete;
        public final TreeMap<Integer, String> titres = new TreeMap<>();
        public final TreeMap<Integer, String> proposition = new TreeMap<>();
        public final List<String> inconnues = new ArrayList<>();
    }

    public static Examen examiner(byte[] xlsx) throws IOException {
        Xlsx.Classeur c = Xlsx.lire(xlsx);
        Examen e = new Examen();
        for (Xlsx.Feuille f : c.feuilles) {
            boolean ligne = false;
            for (TreeMap<Integer, String> l : Xlsx.cellules(c, f).values()) {
                boolean cetteLigne = false;
                for (String v : l.values()) {
                    Matcher m = BALISE.matcher(v);
                    while (m.find()) {
                        String k = m.group(1);
                        if (LIGNE_CLES.contains(k)) cetteLigne = true;
                        else if (RESUME_CLES.contains(k)) e.resumes++;
                        else if (!k.startsWith("filtre:") && !e.inconnues.contains(k)) e.inconnues.add(k);
                    }
                }
                if (cetteLigne && !ligne) { ligne = true; e.lignesBalisees++; }
            }
        }
        e.balises = e.lignesBalisees > 0 || e.resumes > 0;
        if (e.balises) return e;
        // Reconnaissance : dans les 20 premières lignes de chaque feuille, la ligne qui a le plus de titres reconnus (au moins 2).
        int meilleur = 1;
        for (Xlsx.Feuille f : c.feuilles) {
            for (Map.Entry<Integer, TreeMap<Integer, String>> l : Xlsx.cellules(c, f).entrySet()) {
                if (l.getKey() > 20) break;
                TreeMap<Integer, String> prop = new TreeMap<>();
                Set<String> vus = new HashSet<>();
                for (Map.Entry<Integer, String> cell : l.getValue().entrySet()) {
                    String k = reconnaitre(cell.getValue());
                    if (k != null && vus.add(k)) prop.put(cell.getKey(), k);
                }
                if (prop.size() > meilleur) {
                    meilleur = prop.size();
                    e.feuille = f;
                    e.entete = l.getKey();
                    e.titres.clear();
                    e.titres.putAll(l.getValue());
                    e.proposition.clear();
                    e.proposition.putAll(prop);
                }
            }
        }
        return e;
    }

    /** Champ correspondant à un titre de colonne, ou null. */
    public static String reconnaitre(String titre) {
        String t = SmsParser.norm(titre == null ? "" : titre).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim();
        if (t.isEmpty() || t.length() > 40) return null;
        if (t.startsWith("solde")) {
            if (t.matches(".*\\b(om|orange)\\b.*")) return "solde_om";
            if (t.matches(".*\\b(momo|mtn)\\b.*")) return "solde_momo";
            if (t.matches(".*\\b(especes|caisse|cash)\\b.*")) return "solde_especes";
            if (t.matches(".*\\btotal\\b.*")) return "total";
            return "solde";
        }
        if (t.matches("(date|jour|date operation|date de l operation|date et heure|date heure)")) return t.contains("heure") ? "date" : "jour";
        if (t.matches("heure.*")) return "heure";
        if (t.matches("(n |no |num |numero )?(transaction|reference|ref|id|id transaction|n transaction|code transaction|txn)")) return "id";
        if (t.matches("(montant|somme|valeur|amount|montant fcfa|montant xaf|prix)")) return "montant";
        if (t.matches("(entree|entrees|credit|credits|recette|recettes|encaissement|encaissements|recu|recus)( fcfa)?")) return "entree";
        if (t.matches("(sortie|sorties|debit|debits|depense|depenses|decaissement|decaissements|paye|payes)( fcfa)?")) return "sortie";
        if (t.matches("(frais|commission|commissions|charges operateur)( fcfa)?")) return "frais";
        if (t.matches("(categorie|categories|rubrique|poste|nature|classement|imputation)")) return "categorie";
        if (t.matches("(motif|libelle|description|designation|detail|details|observation|observations|commentaire|commentaires|objet|note|notes)")) return "motif";
        if (t.matches("(client|clients|fournisseur|beneficiaire|tiers|contrepartie|expediteur|destinataire|nom|client fournisseur|personne)")) return "contrepartie";
        if (t.matches("(numero|telephone|tel|contact|numero de telephone|n telephone|no telephone)")) return "numero";
        if (t.matches("(compte|moyen|moyen de paiement|mode|mode de paiement|caisse|operateur|reseau)")) return "compte";
        if (t.matches("(type|operation|type d operation|type operation)")) return "type";
        if (t.matches("(sens|entree sortie|e s)")) return "sens";
        if (t.matches("(total|total comptes|tresorerie)")) return "total";
        if (t.matches("(controle|verification|statut)")) return "controle";
        return null;
    }

    /**
     * Mode reconnaissance : transforme le tableau existant en modèle à balises. Les lignes sous les titres sont retirées
     * (ce sont d'anciennes opérations) ; la première sert de mise en forme pour la ligne d'opération.
     * choix : colonne → champ (absent = colonne laissée vide).
     */
    public static byte[] preparer(byte[] xlsx, Examen e, Map<Integer, String> choix) throws IOException {
        Xlsx.Classeur c = Xlsx.lire(xlsx);
        Xlsx.Feuille f = null;
        for (Xlsx.Feuille x : c.feuilles) if (x.chemin.equals(e.feuille.chemin)) f = x;
        if (f == null) throw new IOException("Feuille introuvable.");
        String xml = c.texte(f.chemin);
        int h = e.entete;
        Map<Integer, String> styles = new TreeMap<>();
        StringBuffer out = new StringBuffer();
        Matcher r = Xlsx.LIGNE.matcher(xml);
        boolean place = false;
        while (r.find()) {
            String ra = Xlsx.attr(r.group(1), "r");
            int num = ra == null ? 0 : Integer.parseInt(ra);
            if (num <= h) { r.appendReplacement(out, Matcher.quoteReplacement(r.group())); continue; }
            if (num == h + 1 && r.group(2) != null) {
                Matcher m = Xlsx.CELLULE.matcher(r.group(2));
                while (m.find()) {
                    String ref = Xlsx.attr(m.group(1), "r"), s = Xlsx.attr(m.group(1), "s");
                    if (ref != null && s != null) styles.put(Xlsx.colonne(ref), s);
                }
            }
            r.appendReplacement(out, Matcher.quoteReplacement(place ? "" : ligneBalises(h + 1, choix, styles, Xlsx.attr(r.group(1), "s"))));
            place = true;
        }
        r.appendTail(out);
        String s = out.toString();
        if (!place) s = s.replace("</sheetData>", ligneBalises(h + 1, choix, styles, null) + "</sheetData>").replace("<sheetData/>", "<sheetData>" + ligneBalises(h + 1, choix, styles, null) + "</sheetData>");
        // Fusions de cellules sous les titres : retirées (elles portaient sur les anciennes lignes).
        s = s.replaceAll("<mergeCell ref=\"[A-Z]+(\\d+):[A-Z]+\\d+\"/>", "\u0000$0\u0000");
        StringBuilder sb = new StringBuilder();
        for (String part : s.split("\u0000", -1)) {
            Matcher mm = Pattern.compile("<mergeCell ref=\"[A-Z]+(\\d+):").matcher(part);
            if (mm.find() && part.startsWith("<mergeCell") && Integer.parseInt(mm.group(1)) > h) continue;
            sb.append(part);
        }
        s = sb.toString().replaceAll("<dimension [^>]*/>", "");
        c.mettre(f.chemin, s);
        ajusterTables(c, f, h, 1, h + 1);
        sansCalcChain(c);
        return Xlsx.ecrire(c);
    }

    static String ligneBalises(int row, Map<Integer, String> choix, Map<Integer, String> styles, String styleLigne) {
        StringBuilder b = new StringBuilder("<row r=\"").append(row).append("\"").append(styleLigne != null ? " s=\"" + styleLigne + "\" customFormat=\"1\"" : "").append(">");
        TreeMap<Integer, String> cols = new TreeMap<>(choix);
        for (Map.Entry<Integer, String> e : cols.entrySet()) {
            if (e.getValue() == null) continue;
            String s = styles.get(e.getKey());
            b.append("<c r=\"").append(Xlsx.lettres(e.getKey())).append(row).append("\"").append(s != null ? " s=\"" + s + "\"" : "")
                    .append(" t=\"inlineStr\"><is><t>{").append(e.getValue()).append("}</t></is></c>");
        }
        return b.append("</row>").toString();
    }

    // ---------- Données à placer ----------

    public static final class Donnees {
        public String periode = "", nom = "";
        public long dateExport;
        public final Map<String, Object> resume = new LinkedHashMap<>();
        public final List<Map<String, Object>> lignes = new ArrayList<>();
    }

    /** Une ligne par opération (SMS et espèces) de la période, avec les soldes après chacune. */
    public static Donnees donnees(Caisse.Bilan b, Soldes.Releve rv, String periode, String nom, long now) {
        Donnees d = new Donnees();
        d.periode = periode == null ? "" : periode;
        d.nom = nom == null ? "" : nom;
        d.dateExport = now;
        Finances.Mois m = Finances.mois(b);
        long entrees = 0, sorties = 0;
        for (Soldes.Ligne l : rv.lignes) {
            Map<String, Object> x = new LinkedHashMap<>();
            if (Soldes.OPERATION.equals(l.nature)) {
                Txn t = l.sms;
                Caisse.Ligne cl = b.parSms.get(t);
                x.put("compte", Soldes.court(t.op));
                x.put("_compte", t.op);
                x.put("type", t.typeLabel());
                x.put("_sens", t.sens);
                x.put("montant", t.montant);
                x.put("frais", t.frais == 0 ? null : (Object) t.frais);
                x.put("categorie", cl != null ? Caisse.categorieNom(cl.categorie) : "À classer");
                x.put("motif", cl != null ? cl.motif : "");
                x.put("contrepartie", t.nom);
                x.put("numero", t.numero);
                x.put("id", t.txnId);
                x.put("controle", Exporter.controle(t));
            } else if (Soldes.MOUVEMENT_ESPECES.equals(l.nature)) {
                Caisse.Saisie s = l.saisie;
                x.put("compte", "Espèces");
                x.put("_compte", Caisse.ESPECES);
                x.put("type", "Mouvement d'espèces");
                x.put("_sens", s.sens);
                x.put("montant", s.montant);
                x.put("categorie", Caisse.categorieNom(Caisse.normaliserSaisie(s.categorie, s.sens)));
                x.put("motif", s.libelle);
                x.put("controle", "OK");
            } else {
                continue;
            }
            int sens = (Integer) x.get("_sens");
            long mt = (Long) x.get("montant");
            if (sens > 0) entrees += mt; else sorties += mt;
            x.put("date", new Date(l.date));
            x.put("jour", new Date(l.date));
            x.put("heure", new Date(l.date));
            x.put("sens", sens > 0 ? "Entrée" : "Sortie");
            x.put("montant_signe", sens > 0 ? mt : -mt);
            x.put("entree", sens > 0 ? (Object) mt : null);
            x.put("sortie", sens < 0 ? (Object) mt : null);
            x.put("solde", l.solde(l.compte));
            x.put("solde_om", l.solde(Caisse.OM));
            x.put("solde_momo", l.solde(Caisse.MOMO));
            x.put("solde_especes", l.solde(Caisse.ESPECES));
            x.put("total", l.total);
            d.lignes.add(x);
        }
        d.resume.put("periode", d.periode);
        d.resume.put("date_export", new Date(now));
        d.resume.put("nom", d.nom);
        d.resume.put("ventes", m.ventes);
        d.resume.put("achats", m.achats);
        d.resume.put("charges", m.charges);
        d.resume.put("frais_total", m.frais);
        d.resume.put("depenses", m.depenses + m.frais);
        d.resume.put("resultat", m.resultat);
        d.resume.put("entrees", entrees);
        d.resume.put("sorties", sorties);
        d.resume.put("nb_operations", (long) d.lignes.size() * 100);
        d.resume.put("ouverture", rv.totalOuverture);
        d.resume.put("cloture", rv.totalCloture);
        d.resume.put("ouverture_om", rv.ouverture.get(Caisse.OM));
        d.resume.put("cloture_om", rv.cloture.get(Caisse.OM));
        d.resume.put("ouverture_momo", rv.ouverture.get(Caisse.MOMO));
        d.resume.put("cloture_momo", rv.cloture.get(Caisse.MOMO));
        d.resume.put("ouverture_especes", rv.ouverture.get(Caisse.ESPECES));
        d.resume.put("cloture_especes", rv.cloture.get(Caisse.ESPECES));
        return d;
    }

    static boolean garder(Map<String, Object> l, String filtre) {
        if (filtre == null) return true;
        int sens = (Integer) l.get("_sens");
        String c = (String) l.get("_compte");
        switch (filtre) {
            case "entrees": return sens > 0;
            case "sorties": return sens < 0;
            case "om": return Caisse.OM.equals(c);
            case "momo": return Caisse.MOMO.equals(c);
            case "especes": return Caisse.ESPECES.equals(c);
            case "banques": return c != null && c.startsWith("BQ:");
            default: return true;
        }
    }

    // ---------- Remplissage ----------

    public static byte[] remplir(byte[] modele, Donnees d) throws IOException {
        Xlsx.Classeur c = Xlsx.lire(modele);
        Set<Integer> stylesDate = stylesDate(c);
        boolean touche = false;
        for (Xlsx.Feuille f : c.feuilles) {
            String xml = c.texte(f.chemin);
            if (xml == null || xml.indexOf('{') < 0) continue;
            // Ligne d'opération et filtre de cette feuille.
            int L = -1;
            String filtre = null;
            for (Map.Entry<Integer, TreeMap<Integer, String>> l : Xlsx.cellules(c, f).entrySet()) {
                for (String v : l.getValue().values()) {
                    Matcher m = BALISE.matcher(v);
                    while (m.find()) {
                        if (L < 0 && LIGNE_CLES.contains(m.group(1))) L = l.getKey();
                        if (m.group(1).startsWith("filtre:")) filtre = m.group(1).substring(7);
                    }
                }
            }
            List<Map<String, Object>> lignes = new ArrayList<>();
            for (Map<String, Object> l : d.lignes) if (garder(l, filtre)) lignes.add(l);
            int n = Math.max(1, lignes.size());
            String[] parts = decouper(xml);
            StringBuffer sd = new StringBuffer();
            Matcher r = Xlsx.LIGNE.matcher(parts[1]);
            while (r.find()) {
                String ra = Xlsx.attr(r.group(1), "r");
                int num = ra == null ? 0 : Integer.parseInt(ra);
                String rep;
                if (L > 0 && num == L) {
                    StringBuilder b = new StringBuilder();
                    for (int i = 0; i < n; i++) {
                        Map<String, Object> val = lignes.isEmpty() ? new LinkedHashMap<>() : lignes.get(i);
                        b.append(ligne(c, r.group(1), r.group(2), num, L + i, L, n, val, d, stylesDate, true));
                    }
                    rep = b.toString();
                } else {
                    int nouveau = L > 0 && num > L ? num + n - 1 : num;
                    rep = ligne(c, r.group(1), r.group(2), num, nouveau, L, n, null, d, stylesDate, false);
                }
                r.appendReplacement(sd, Matcher.quoteReplacement(rep));
            }
            r.appendTail(sd);
            String avant = parts[0].replaceAll("<dimension [^>]*/>", "");
            String apres = parts[2];
            if (L > 0) apres = decalerAttributs(apres, L, n);
            c.mettre(f.chemin, avant + sd + apres);
            if (L > 0) ajusterTables(c, f, L, n, -1);
            touche = true;
        }
        if (touche) {
            sansCalcChain(c);
            recalculer(c);
        }
        return Xlsx.ecrire(c);
    }

    /** [avant sheetData, contenu de sheetData, après]. */
    static String[] decouper(String xml) {
        int a = xml.indexOf("<sheetData>");
        int b = xml.indexOf("</sheetData>");
        if (a < 0 || b < 0) return new String[] {xml, "", ""};
        return new String[] {xml.substring(0, a + 11), xml.substring(a + 11, b), xml.substring(b)};
    }

    /** Réécrit une ligne : numéro, cellules (balises remplacées, formules décalées). */
    static String ligne(Xlsx.Classeur c, String attrs, String corps, int ancien, int nouveau, int L, int n, Map<String, Object> val,
                        Donnees d, Set<Integer> stylesDate, boolean copie) {
        String a = attrs.replaceAll("(^|\\s)r=\"\\d+\"", "$1r=\"" + nouveau + "\"").replaceAll("\\s?spans=\"[^\"]*\"", "");
        if (corps == null) return "<row" + a + "/>";
        StringBuilder b = new StringBuilder("<row").append(a).append(">");
        Matcher m = Xlsx.CELLULE.matcher(corps);
        int col = -1;
        while (m.find()) {
            String ca = m.group(1), cc = m.group(2);
            String ref = Xlsx.attr(ca, "r");
            col = ref != null ? Xlsx.colonne(ref) : col + 1;
            String nref = Xlsx.lettres(col) + nouveau;
            String s = Xlsx.attr(ca, "s");
            String texte = Xlsx.valeur(c, ca, cc);
            boolean formule = cc != null && cc.contains("<f");
            if (!formule && texte.indexOf('{') >= 0 && BALISE.matcher(texte).find()) {
                b.append(cellule(nref, s, texte, val, d, stylesDate));
                continue;
            }
            String na = ca.replaceAll("(^|\\s)r=\"[A-Z]+\\d+\"", "$1r=\"" + nref + "\"");
            if (formule) {
                String corpsF = cc.replaceAll("<v>.*?</v>", "");
                Matcher fm = Pattern.compile("(<f\\b[^>]*>)(.*?)(</f>)", Pattern.DOTALL).matcher(corpsF);
                StringBuffer fb = new StringBuffer();
                while (fm.find()) {
                    String ftexte = Xlsx.deXml(fm.group(2));
                    String fx = copie ? decalerLigne(ftexte, L, nouveau - L, L, n) : decaler(ftexte, L, n);
                    String ouverture = fm.group(1);
                    String fr = Xlsx.attr(ouverture, "ref");
                    if (fr != null && L > 0) ouverture = ouverture.replace("ref=\"" + fr + "\"", "ref=\"" + decaler(fr, L, n) + "\"");
                    fm.appendReplacement(fb, Matcher.quoteReplacement(ouverture + Xlsx.xml(fx) + fm.group(3)));
                }
                fm.appendTail(fb);
                na = na.replaceAll("\\s?t=\"(str|n|b|e)\"", "");
                b.append("<c").append(na).append(">").append(fb).append("</c>");
            } else {
                b.append(cc == null ? "<c" + na + "/>" : "<c" + na + ">" + cc + "</c>");
            }
        }
        return b.append("</row>").toString();
    }

    /** Cellule à balises : un seul champ numérique → nombre ; une date dans une cellule au format date → date ; sinon texte. */
    static String cellule(String ref, String s, String texte, Map<String, Object> val, Donnees d, Set<Integer> stylesDate) {
        String st = s != null ? " s=\"" + s + "\"" : "";
        Matcher m = BALISE.matcher(texte);
        boolean seul = m.matches();
        if (seul) {
            String k = m.group(1);
            Object v = valeurDe(k, val, d);
            if (k.startsWith("filtre:") || v == null) return "<c r=\"" + ref + "\"" + st + "/>";
            boolean styleDate = false;
            try { styleDate = s != null && stylesDate.contains(Integer.parseInt(s)); } catch (NumberFormatException ignored) {}
            if (v instanceof Date && styleDate) {
                double serial = serie((Date) v);
                if ("jour".equals(k)) serial = Math.floor(serial);
                if ("heure".equals(k)) serial = serial - Math.floor(serial);
                return "<c r=\"" + ref + "\"" + st + "><v>" + nombre(serial) + "</v></c>";
            }
            if (v instanceof Long && !"nb_operations".equals(k)) return "<c r=\"" + ref + "\"" + st + "><v>" + nombre(((Long) v) / 100.0) + "</v></c>";
            if ("nb_operations".equals(k)) return "<c r=\"" + ref + "\"" + st + "><v>" + (((Long) v) / 100) + "</v></c>";
        }
        StringBuffer b = new StringBuffer();
        m.reset();
        while (m.find()) {
            Object v = valeurDe(m.group(1), val, d);
            m.appendReplacement(b, Matcher.quoteReplacement(m.group(1).startsWith("filtre:") ? "" : texte(m.group(1), v)));
        }
        m.appendTail(b);
        String t = b.toString();
        if (t.isEmpty()) return "<c r=\"" + ref + "\"" + st + "/>";
        return "<c r=\"" + ref + "\"" + st + " t=\"inlineStr\"><is><t xml:space=\"preserve\">" + Xlsx.xml(t) + "</t></is></c>";
    }

    static Object valeurDe(String k, Map<String, Object> val, Donnees d) {
        if (LIGNE_CLES.contains(k)) return val == null ? null : val.get(k);
        if (RESUME_CLES.contains(k)) return d.resume.get(k);
        return null;
    }

    static String texte(String k, Object v) {
        if (v == null) return "";
        if (v instanceof Date) {
            String f = "jour".equals(k) ? "dd/MM/yyyy" : "heure".equals(k) ? "HH:mm" : "dd/MM/yyyy HH:mm";
            return new SimpleDateFormat(f, Locale.FRANCE).format((Date) v);
        }
        if (v instanceof Long) {
            if ("nb_operations".equals(k)) return String.valueOf(((Long) v) / 100);
            long x = (Long) v;
            return (x < 0 ? "−" : "") + SmsParser.fmt(Math.abs(x));
        }
        return String.valueOf(v);
    }

    static double serie(Date d) {
        long ms = d.getTime() + TimeZone.getDefault().getOffset(d.getTime());
        return ms / 86400000.0 + 25569.0;
    }

    static String nombre(double v) {
        if (v == Math.rint(v) && Math.abs(v) < 1e15) return String.valueOf((long) v);
        return String.format(Locale.ROOT, "%.6f", v).replaceAll("0+$", "").replaceAll("\\.$", "");
    }

    // ---------- Décalage des références ----------

    static final Pattern REF = Pattern.compile("(\"[^\"]*\")|(:?)(\\$?)([A-Z]{1,3})(\\$?)(\\d{1,7})(?![\\w(])");

    /** Lignes sous la ligne d'opération : +(n-1) ; la fin d'une plage posée sur la ligne d'opération s'étend à la dernière ligne. */
    static String decaler(String f, int L, int n) {
        if (L <= 0 || n <= 1) return f;
        Matcher m = REF.matcher(f);
        StringBuffer b = new StringBuffer();
        while (m.find()) {
            if (m.group(1) != null) { m.appendReplacement(b, Matcher.quoteReplacement(m.group(1))); continue; }
            int r = Integer.parseInt(m.group(6));
            boolean finPlage = ":".equals(m.group(2));
            int nr = r > L ? r + n - 1 : (r == L && finPlage ? L + n - 1 : r);
            m.appendReplacement(b, Matcher.quoteReplacement(m.group(2) + m.group(3) + m.group(4) + m.group(5) + nr));
        }
        m.appendTail(b);
        return b.toString();
    }

    /** Formule d'une copie de la ligne d'opération : ce qui visait la ligne d'opération vise la copie. */
    static String decalerLigne(String f, int L, int delta, int L0, int n) {
        Matcher m = REF.matcher(f);
        StringBuffer b = new StringBuffer();
        while (m.find()) {
            if (m.group(1) != null) { m.appendReplacement(b, Matcher.quoteReplacement(m.group(1))); continue; }
            int r = Integer.parseInt(m.group(6));
            boolean absolu = !m.group(5).isEmpty();
            int nr = r == L && !absolu ? r + delta : r > L ? r + n - 1 : r;
            m.appendReplacement(b, Matcher.quoteReplacement(m.group(2) + m.group(3) + m.group(4) + m.group(5) + nr));
        }
        m.appendTail(b);
        return b.toString();
    }

    /** Fusions, mises en forme conditionnelles, validations, filtres et liens après sheetData. */
    static String decalerAttributs(String xml, int L, int n) {
        Matcher m = Pattern.compile("\\b(ref|sqref)=\"([^\"]*)\"").matcher(xml);
        StringBuffer b = new StringBuffer();
        while (m.find()) m.appendReplacement(b, Matcher.quoteReplacement(m.group(1) + "=\"" + decaler(m.group(2), L, n) + "\""));
        m.appendTail(b);
        return b.toString();
    }

    /** Tableaux Excel (« Mettre sous forme de tableau ») de la feuille : plage ajustée. finForcee > 0 : dernière ligne imposée. */
    static void ajusterTables(Xlsx.Classeur c, Xlsx.Feuille f, int L, int n, int finForcee) {
        int slash = f.chemin.lastIndexOf('/');
        String relsChemin = f.chemin.substring(0, slash) + "/_rels/" + f.chemin.substring(slash + 1) + ".rels";
        String rels = c.texte(relsChemin);
        if (rels == null) return;
        Matcher m = Pattern.compile("<Relationship\\b[^>]*>").matcher(rels);
        while (m.find()) {
            String type = Xlsx.attr(m.group(), "Type"), t = Xlsx.attr(m.group(), "Target");
            if (type == null || !type.endsWith("/table") || t == null) continue;
            String chemin = t.startsWith("/") ? t.substring(1) : normaliser(f.chemin.substring(0, slash) + "/" + t);
            String x = c.texte(chemin);
            if (x == null) continue;
            if (finForcee > 0) {
                Matcher rm = Pattern.compile("\\bref=\"([A-Z]+)(\\d+):([A-Z]+)(\\d+)\"").matcher(x);
                StringBuffer b = new StringBuffer();
                while (rm.find()) rm.appendReplacement(b, Matcher.quoteReplacement("ref=\"" + rm.group(1) + rm.group(2) + ":" + rm.group(3) + finForcee + "\""));
                rm.appendTail(b);
                x = b.toString();
            } else {
                x = decalerAttributs(x, L, n);
            }
            c.mettre(chemin, x);
        }
    }

    static String normaliser(String chemin) {
        List<String> p = new ArrayList<>();
        for (String s : chemin.split("/")) {
            if (s.equals("..")) { if (!p.isEmpty()) p.remove(p.size() - 1); }
            else if (!s.isEmpty() && !s.equals(".")) p.add(s);
        }
        return String.join("/", p);
    }

    /** La chaîne de calcul d'Excel désigne d'anciennes cellules : on la retire (Excel la reconstruit). */
    static void sansCalcChain(Xlsx.Classeur c) {
        if (c.parties.remove("xl/calcChain.xml") == null) return;
        String rels = c.texte("xl/_rels/workbook.xml.rels");
        if (rels != null) c.mettre("xl/_rels/workbook.xml.rels", rels.replaceAll("<Relationship\\b[^>]*calcChain[^>]*/>", ""));
        String ct = c.texte("[Content_Types].xml");
        if (ct != null) c.mettre("[Content_Types].xml", ct.replaceAll("<Override\\b[^>]*calcChain[^>]*/>", ""));
    }

    /** Demande à Excel de recalculer les formules à l'ouverture. */
    static void recalculer(Xlsx.Classeur c) {
        String wb = c.texte("xl/workbook.xml");
        if (wb == null) return;
        if (wb.contains("<calcPr")) {
            if (!wb.contains("fullCalcOnLoad")) wb = wb.replaceFirst("<calcPr", "<calcPr fullCalcOnLoad=\"1\"");
        } else if (wb.contains("<extLst")) {
            wb = wb.replaceFirst("<extLst", "<calcPr fullCalcOnLoad=\"1\"/><extLst");
        } else {
            wb = wb.replace("</workbook>", "<calcPr fullCalcOnLoad=\"1\"/></workbook>");
        }
        c.mettre("xl/workbook.xml", wb);
    }

    /** Index des styles de cellule dont le format est une date ou une heure. */
    static Set<Integer> stylesDate(Xlsx.Classeur c) {
        Set<Integer> out = new HashSet<>();
        String st = c.texte("xl/styles.xml");
        if (st == null) return out;
        Set<Integer> formatsDate = new HashSet<>();
        for (int i = 14; i <= 22; i++) formatsDate.add(i);
        for (int i = 45; i <= 47; i++) formatsDate.add(i);
        Matcher nf = Pattern.compile("<numFmt\\b[^>]*>").matcher(st);
        while (nf.find()) {
            String id = Xlsx.attr(nf.group(), "numFmtId"), code = Xlsx.attr(nf.group(), "formatCode");
            if (id == null || code == null) continue;
            String sans = Xlsx.deXml(code).replaceAll("\"[^\"]*\"|\\[[^\\]]*\\]|\\\\.", "").toLowerCase(Locale.ROOT);
            if (sans.matches(".*[dyh].*") || sans.matches(".*m.*s.*")) formatsDate.add(Integer.parseInt(id));
        }
        int a = st.indexOf("<cellXfs"), b = st.indexOf("</cellXfs>");
        if (a < 0 || b < 0) return out;
        Matcher xf = Pattern.compile("<xf\\b[^>]*>").matcher(st.substring(a, b));
        int i = 0;
        while (xf.find()) {
            String id = Xlsx.attr(xf.group(), "numFmtId");
            if (id != null && formatsDate.contains(Integer.parseInt(id))) out.add(i);
            i++;
        }
        return out;
    }

    // ---------- Modèle d'exemple ----------

    /** Classeur d'exemple prêt à modifier dans Excel, avec une feuille d'aide (balises écrites sans accolades). */
    public static byte[] exemple() throws IOException {
        XlsxWriter w = new XlsxWriter();
        XlsxWriter.Sheet s = w.sheet("Journal", 18, 12, 22, 22, 24, 14, 14, 11, 16, 16, 30).noHeader();
        s.row("**Relevé de caisse", "{nom}");
        s.row("Période", "{periode}");
        s.row("Ventes", "{ventes}", null, "Résultat", "{resultat}");
        s.row("Comptes au début", "{ouverture}", null, "Comptes à la fin", "{cloture}");
        s.row();
        s.row("**Date", "**Compte", "**Type", "**Catégorie", "**Client / fournisseur", "**Entrée", "**Sortie", "**Frais", "**Solde du compte", "**Total", "**Motif");
        s.row("{date}", "{compte}", "{type}", "{categorie}", "{contrepartie}", "{entree}", "{sortie}", "{frais}", "{solde}", "{total}", "{motif}");
        s.row();
        s.row("Exporté le", "{date_export}");
        XlsxWriter.Sheet a = w.sheet("Aide", 22, 70);
        a.row("Balise", "Ce qu'elle donne");
        a.row("Comment faire", "Écrivez le nom de la balise entre accolades dans une cellule (par exemple montant, entre une accolade ouvrante et une fermante). La ligne qui contient des balises d'opération est répétée pour chaque opération, avec sa mise en forme.");
        a.row("Filtre (facultatif)", "Dans une cellule de la feuille, entre accolades : filtre:entrees, filtre:sorties, filtre:om, filtre:momo, filtre:especes ou filtre:banques.");
        a.row("Dates", "Mettez la colonne au format Date dans Excel pour obtenir de vraies dates ; sinon, elles sont écrites en texte.");
        a.row();
        a.row("**Une ligne par opération");
        for (String[] c : CHAMPS) a.row(c[0], c[1]);
        a.row();
        a.row("**N'importe où");
        for (String[] c : RESUME) a.row(c[0], c[1]);
        return w.bytes();
    }
}
