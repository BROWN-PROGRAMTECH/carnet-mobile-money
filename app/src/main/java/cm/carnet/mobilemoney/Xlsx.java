package cm.carnet.mobilemoney;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Lecture d'un classeur Excel (.xlsx) et d'un fichier CSV, sans bibliothèque externe.
 * Le classeur est gardé tel quel (toutes ses parties) pour pouvoir être rempli puis réécrit (modèles d'export).
 * Classe Java pure, testable sur ordinateur.
 */
public final class Xlsx {
    private Xlsx() {}

    /** Taille maximale d'un fichier importé. */
    public static final int MAX = 2 * 1024 * 1024;

    public static final class Feuille {
        public String nom, chemin;
    }

    public static final class Classeur {
        /** Parties du fichier zip, dans l'ordre d'origine. */
        public final Map<String, byte[]> parties = new LinkedHashMap<>();
        public final List<Feuille> feuilles = new ArrayList<>();
        public final List<String> partages = new ArrayList<>();

        public String texte(String partie) {
            byte[] b = parties.get(partie);
            return b == null ? null : new String(b, StandardCharsets.UTF_8);
        }

        public void mettre(String partie, String xml) {
            parties.put(partie, xml.getBytes(StandardCharsets.UTF_8));
        }
    }

    public static Classeur lire(byte[] xlsx) throws IOException {
        if (xlsx == null || xlsx.length < 4 || xlsx[0] != 'P' || xlsx[1] != 'K')
            throw new IOException("Ce n'est pas un fichier Excel .xlsx (les anciens fichiers .xls ne sont pas lus : enregistrez-le en .xlsx).");
        if (xlsx.length > MAX) throw new IOException("Fichier trop gros (2 Mo au plus).");
        Classeur c = new Classeur();
        long total = 0;
        try (ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(xlsx))) {
            ZipEntry e;
            byte[] buf = new byte[8192];
            while ((e = z.getNextEntry()) != null) {
                if (e.isDirectory()) continue;
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                int n;
                while ((n = z.read(buf)) > 0) {
                    total += n;
                    if (total > 30L * 1024 * 1024) throw new IOException("Fichier Excel illisible (trop gros une fois ouvert).");
                    bos.write(buf, 0, n);
                }
                c.parties.put(e.getName(), bos.toByteArray());
            }
        }
        String wb = c.texte("xl/workbook.xml");
        if (wb == null) throw new IOException("Fichier Excel illisible (classeur introuvable).");
        Map<String, String> cibles = new LinkedHashMap<>();
        String rels = c.texte("xl/_rels/workbook.xml.rels");
        if (rels != null) {
            Matcher m = Pattern.compile("<Relationship\\b[^>]*>").matcher(rels);
            while (m.find()) {
                String id = attr(m.group(), "Id"), t = attr(m.group(), "Target");
                if (id != null && t != null) cibles.put(id, t.startsWith("/") ? t.substring(1) : "xl/" + t);
            }
        }
        Matcher m = Pattern.compile("<sheet\\b[^>]*>").matcher(wb);
        while (m.find()) {
            Feuille f = new Feuille();
            f.nom = deXml(attr(m.group(), "name"));
            String rid = attr(m.group(), "r:id");
            f.chemin = rid != null ? cibles.get(rid) : null;
            if (f.chemin != null && c.parties.containsKey(f.chemin)) c.feuilles.add(f);
        }
        String ss = c.texte("xl/sharedStrings.xml");
        if (ss != null) {
            Matcher si = Pattern.compile("<si>(.*?)</si>|<si/>", Pattern.DOTALL).matcher(ss);
            while (si.find()) c.partages.add(si.group(1) == null ? "" : textes(si.group(1)));
        }
        if (c.feuilles.isEmpty()) throw new IOException("Aucune feuille lisible dans ce fichier.");
        return c;
    }

    public static byte[] ecrire(Classeur c) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bos)) {
            for (Map.Entry<String, byte[]> e : c.parties.entrySet()) {
                z.putNextEntry(new ZipEntry(e.getKey()));
                z.write(e.getValue());
                z.closeEntry();
            }
        }
        return bos.toByteArray();
    }

    // ---------- Cellules ----------

    public static final Pattern LIGNE = Pattern.compile("<row\\b([^>]*?)(?:/>|>(.*?)</row>)", Pattern.DOTALL);
    public static final Pattern CELLULE = Pattern.compile("<c\\b([^>]*?)(?:/>|>(.*?)</c>)", Pattern.DOTALL);

    /** Texte affiché d'une cellule (chaîne partagée, texte en ligne, formule texte ou nombre brut). */
    public static String valeur(Classeur c, String attrs, String corps) {
        String t = attr(attrs, "t");
        if (corps == null) return "";
        if ("inlineStr".equals(t)) return textes(corps);
        Matcher v = Pattern.compile("<v>(.*?)</v>", Pattern.DOTALL).matcher(corps);
        String val = v.find() ? deXml(v.group(1)) : "";
        if ("s".equals(t)) {
            try {
                int i = Integer.parseInt(val.trim());
                return i >= 0 && i < c.partages.size() ? c.partages.get(i) : "";
            } catch (NumberFormatException e) {
                return "";
            }
        }
        return val;
    }

    /** Lignes d'une feuille : numéro de ligne (1…) → colonne (0…) → texte. */
    public static TreeMap<Integer, TreeMap<Integer, String>> cellules(Classeur c, Feuille f) {
        TreeMap<Integer, TreeMap<Integer, String>> out = new TreeMap<>();
        String xml = c.texte(f.chemin);
        if (xml == null) return out;
        Matcher r = LIGNE.matcher(xml);
        int auto = 0;
        while (r.find()) {
            String ra = attr(r.group(1), "r");
            int num = ra != null ? Integer.parseInt(ra) : auto + 1;
            auto = num;
            if (r.group(2) == null) continue;
            TreeMap<Integer, String> ligne = new TreeMap<>();
            Matcher m = CELLULE.matcher(r.group(2));
            int col = -1;
            while (m.find()) {
                String ref = attr(m.group(1), "r");
                col = ref != null ? colonne(ref) : col + 1;
                String v = valeur(c, m.group(1), m.group(2));
                if (!v.isEmpty()) ligne.put(col, v);
            }
            if (!ligne.isEmpty()) out.put(num, ligne);
        }
        return out;
    }

    /** Toutes les lignes de la première feuille, en listes (pour l'import de catégories). */
    public static List<List<String>> tableau(Classeur c) {
        List<List<String>> out = new ArrayList<>();
        for (TreeMap<Integer, String> l : cellules(c, c.feuilles.get(0)).values()) {
            List<String> row = new ArrayList<>();
            int max = l.lastKey();
            for (int i = 0; i <= max; i++) row.add(l.getOrDefault(i, ""));
            out.add(row);
        }
        return out;
    }

    // ---------- CSV ----------

    /** Lit un CSV (séparateur ; , ou tabulation détecté), UTF-8 ou, à défaut, Windows-1252 (Excel français). */
    public static List<List<String>> csv(byte[] b) {
        String s = new String(b, StandardCharsets.UTF_8);
        if (s.contains("�")) s = new String(b, java.nio.charset.Charset.forName("windows-1252"));
        if (s.startsWith("﻿")) s = s.substring(1);
        String premiere = s.split("\r?\n", 2)[0];
        char sep = compte(premiere, ';') >= compte(premiere, ',') ? (compte(premiere, ';') > 0 ? ';' : compte(premiere, '\t') > 0 ? '\t' : ',') : ',';
        List<List<String>> out = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean guill = false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (guill) {
                if (ch == '"') {
                    if (i + 1 < s.length() && s.charAt(i + 1) == '"') { cell.append('"'); i++; }
                    else guill = false;
                } else cell.append(ch);
            } else if (ch == '"') {
                guill = true;
            } else if (ch == sep) {
                row.add(cell.toString().trim());
                cell.setLength(0);
            } else if (ch == '\n' || ch == '\r') {
                if (ch == '\r' && i + 1 < s.length() && s.charAt(i + 1) == '\n') i++;
                row.add(cell.toString().trim());
                cell.setLength(0);
                if (!(row.size() == 1 && row.get(0).isEmpty())) out.add(row);
                row = new ArrayList<>();
            } else cell.append(ch);
        }
        row.add(cell.toString().trim());
        if (!(row.size() == 1 && row.get(0).isEmpty())) out.add(row);
        return out;
    }

    static int compte(String s, char c) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) == c) n++;
        return n;
    }

    // ---------- Outils ----------

    public static String attr(String balise, String nom) {
        Matcher m = Pattern.compile("(?:^|\\s)" + Pattern.quote(nom) + "=\"([^\"]*)\"").matcher(balise);
        return m.find() ? m.group(1) : null;
    }

    /** Concatène les textes <t> d'une chaîne (riche ou non). */
    public static String textes(String xml) {
        StringBuilder b = new StringBuilder();
        Matcher t = Pattern.compile("<t(?:\\s[^>]*)?>(.*?)</t>", Pattern.DOTALL).matcher(xml);
        while (t.find()) b.append(t.group(1));
        return deXml(b.toString());
    }

    public static String deXml(String s) {
        if (s == null) return null;
        if (s.contains("&#")) {
            Matcher m = Pattern.compile("&#(x[0-9a-fA-F]+|\\d+);").matcher(s);
            StringBuffer b = new StringBuffer();
            while (m.find()) {
                String g = m.group(1);
                int cp = g.startsWith("x") ? Integer.parseInt(g.substring(1), 16) : Integer.parseInt(g);
                m.appendReplacement(b, Matcher.quoteReplacement(new String(Character.toChars(cp))));
            }
            m.appendTail(b);
            s = b.toString();
        }
        return s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&#10;", "\n").replace("&amp;", "&");
    }

    public static String xml(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            switch (ch) {
                case '&': b.append("&amp;"); break;
                case '<': b.append("&lt;"); break;
                case '>': b.append("&gt;"); break;
                case '"': b.append("&quot;"); break;
                default: if (ch >= 0x20 || ch == '\n' || ch == '\t') b.append(ch);
            }
        }
        return b.toString();
    }

    /** « C12 » → 2 (colonne C). */
    public static int colonne(String ref) {
        int c = 0;
        for (int i = 0; i < ref.length(); i++) {
            char ch = ref.charAt(i);
            if (ch < 'A' || ch > 'Z') break;
            c = c * 26 + (ch - 'A' + 1);
        }
        return c - 1;
    }

    /** 2 → « C ». */
    public static String lettres(int col) {
        StringBuilder b = new StringBuilder();
        int n = col + 1;
        while (n > 0) {
            int r = (n - 1) % 26;
            b.insert(0, (char) ('A' + r));
            n = (n - 1) / 26;
        }
        return b.toString();
    }
}
