import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

// =====================================================================
//  CCMarket — TEK DOSYA, BAĞIMLILIKSIZ Java sürümü
//  Çalıştırma:  java src/CCMarket.java      (veya IntelliJ'de Run)
//  Tarayıcı:   http://localhost:3000
// =====================================================================
public class CCMarket {

    // =====================================================================
    //  1) MİNİ JSON KÜTÜPHANESİ (bağımlılık yok)
    // =====================================================================
    static Object jsonParse(String s) {
        P p = new P(s);
        p.ws();
        Object v = p.val();
        p.ws();
        if (p.i < p.n) throw new RuntimeException("JSON: fazladan veri");
        return v;
    }

    static class P {
        String s;
        int i = 0, n;
        P(String s) { this.s = s; this.n = s.length(); }
        void ws() { while (i < n && Character.isWhitespace(s.charAt(i))) i++; }
        char pk() { return i < n ? s.charAt(i) : '\0'; }
        Object val() {
            ws();
            char c = pk();
            if (c == '{') return obj();
            if (c == '[') return arr();
            if (c == '"') return str();
            if (c == 't') { i += 4; return Boolean.TRUE; }
            if (c == 'f') { i += 5; return Boolean.FALSE; }
            if (c == 'n') { i += 4; return null; }
            return num();
        }
        Map<String, Object> obj() {
            Map<String, Object> m = new LinkedHashMap<>();
            i++; ws();
            if (pk() == '}') { i++; return m; }
            while (true) {
                ws();
                String k = str();
                ws();
                if (pk() != ':') throw new RuntimeException("JSON: ':' bekleniyor");
                i++;
                m.put(k, val());
                ws();
                char c = pk();
                if (c == ',') { i++; continue; }
                if (c == '}') { i++; return m; }
                throw new RuntimeException("JSON: ',' veya '}' bekleniyor");
            }
        }
        List<Object> arr() {
            List<Object> l = new ArrayList<>();
            i++; ws();
            if (pk() == ']') { i++; return l; }
            while (true) {
                l.add(val());
                ws();
                char c = pk();
                if (c == ',') { i++; continue; }
                if (c == ']') { i++; return l; }
                throw new RuntimeException("JSON: ',' veya ']' bekleniyor");
            }
        }
        String str() {
            StringBuilder sb = new StringBuilder();
            i++;
            while (i < n) {
                char c = s.charAt(i++);
                if (c == '"') return sb.toString();
                if (c == '\\') {
                    char e = s.charAt(i++);
                    switch (e) {
                        case '"': sb.append('"'); break;
                        case '\\': sb.append('\\'); break;
                        case '/': sb.append('/'); break;
                        case 'b': sb.append('\b'); break;
                        case 'f': sb.append('\f'); break;
                        case 'n': sb.append('\n'); break;
                        case 'r': sb.append('\r'); break;
                        case 't': sb.append('\t'); break;
                        case 'u': sb.append((char) Integer.parseInt(s.substring(i, i + 4), 16)); i += 4; break;
                        default: sb.append(e);
                    }
                } else sb.append(c);
            }
            throw new RuntimeException("JSON: kapanmayan metin");
        }
        Object num() {
            int st = i;
            while (i < n && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) i++;
            String t = s.substring(st, i);
            if (t.indexOf('.') >= 0 || t.indexOf('e') >= 0 || t.indexOf('E') >= 0) return Double.parseDouble(t);
            return Long.parseLong(t);
        }
    }

    static String esc(String s) {
        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        return sb.toString();
    }

    @SuppressWarnings("unchecked")
    static String json(Object o) {
        if (o == null) return "null";
        if (o instanceof String) return "\"" + esc((String) o) + "\"";
        if (o instanceof Boolean) return o.toString();
        if (o instanceof Double || o instanceof Float) {
            double d = ((Number) o).doubleValue();
            if (d == Math.floor(d) && !Double.isInfinite(d)) return String.valueOf((long) d);
            return String.valueOf(d);
        }
        if (o instanceof Number) return o.toString();
        if (o instanceof Map) {
            StringBuilder sb = new StringBuilder("{");
            boolean first = true;
            for (Map.Entry<String, Object> e : ((Map<String, Object>) o).entrySet()) {
                if (!first) sb.append(",");
                first = false;
                sb.append("\"").append(esc(e.getKey())).append("\":").append(json(e.getValue()));
            }
            return sb.append("}").toString();
        }
        if (o instanceof List) {
            StringBuilder sb = new StringBuilder("[");
            boolean first = true;
            for (Object v : (List<Object>) o) {
                if (!first) sb.append(",");
                first = false;
                sb.append(json(v));
            }
            return sb.append("]").toString();
        }
        return "\"" + esc(o.toString()) + "\"";
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> M(Object o) { return (Map<String, Object>) o; }
    @SuppressWarnings("unchecked")
    static List<Object> L(Object o) { return (List<Object>) o; }
    static double D(Object o) { return o == null ? 0 : ((Number) o).doubleValue(); }
    static long LG(Object o) { return o == null ? 0 : ((Number) o).longValue(); }
    static String S(Object o) { return o == null ? null : o.toString(); }

    // =====================================================================
    //  2) TARİH / SAYI YARDIMCILARI
    // =====================================================================
    static final Locale TR = Locale.forLanguageTag("tr-TR");
    static final String[] AY = {"Oca", "Şub", "Mar", "Nis", "May", "Haz", "Tem", "Ağu", "Eyl", "Eki", "Kas", "Ara"};

    static String todayS() { return LocalDate.now().toString(); }
    static LocalDate pd(String s) { return LocalDate.parse(s); }
    static String addDays(String iso, int n) { return pd(iso).plusDays(n).toString(); }
    static long daysBetween(String a, String b) { return ChronoUnit.DAYS.between(pd(a), pd(b)); }
    static double r2(double n) { return Math.round(n * 100) / 100.0; }
    static String tl(double n) { return String.format(TR, "%,.2f ₺", n); }
    static String fmtDate(String iso) {
        LocalDate d = pd(iso);
        return d.getDayOfMonth() + " " + AY[d.getMonthValue() - 1] + " " + d.getYear();
    }
    static String agoTR(String iso) {
        long g = daysBetween(iso, todayS());
        if (g <= 0) return "bugün";
        if (g == 1) return "dün";
        if (g < 30) return g + " gün önce";
        return (g / 30) + " ay önce";
    }

    // =====================================================================
    //  3) VERİ
    // =====================================================================
    static List<Object> stores = new ArrayList<>();
    static List<Object> products = new ArrayList<>();
    static List<Object> prices = new ArrayList<>();
    static List<Object> purchases = new ArrayList<>();
    static List<Object> users = new ArrayList<>();
    static List<Object> coupons = new ArrayList<>();

    static Map<String, Object> findById(List<Object> list, String id) {
        for (Object o : list) if (M(o).get("id").equals(id)) return M(o);
        return null;
    }
    static Map<String, Object> findByBarcode(String barcode) {
        for (Object o : products) if (M(o).get("barcode").equals(barcode)) return M(o);
        return null;
    }
    static Map<String, Object> userById(String id) {
        for (Object o : users) if (M(o).get("id").equals(id)) return M(o);
        return null;
    }
    static Map<String, Object> storeById(String id) { return findById(stores, id); }
    static Map<String, Object> productById(String id) { return findById(products, id); }

    static Map<String, Object> store(String id, String name, String area, String type, double mult, double lat, double lng) {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("id", id); s.put("name", name); s.put("area", area);
        s.put("type", type); s.put("mult", mult); s.put("lat", lat); s.put("lng", lng);
        return s;
    }
    static Map<String, Object> product(String id, String barcode, String name, String cat, String emoji, int shelf, double base) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("id", id); p.put("barcode", barcode); p.put("name", name);
        p.put("cat", cat); p.put("emoji", emoji); p.put("shelf", shelf); p.put("base", base);
        return p;
    }

    static void seed() {
        stores.add(store("s1", "Migros", "Merkez", "market", 1.10, 40.9130, 38.3890));
        stores.add(store("s2", "CarrefourSA", "Merkez", "market", 1.07, 40.9142, 38.3905));
        stores.add(store("s3", "A101", "Mahalle", "market", 0.99, 40.9090, 38.3830));
        stores.add(store("s4", "BİM", "Mahalle", "market", 1.02, 40.9102, 38.3850));
        stores.add(store("s5", "Şok", "Merkez", "market", 0.95, 40.9115, 38.3870));
        stores.add(store("s6", "Mahalle Bakkalı", "Mahalle", "bakkal", 1.12, 40.9080, 38.3820));

        products.add(product("p1", "8690550100012", "Sarelle Beyaz Peynir 250 g", "Peynir", "🧀", 30, 88));
        products.add(product("p2", "8690550100029", "Filiz Spagetti Makarna 500 g", "Makarna", "🍝", 730, 22));
        products.add(product("p3", "8690550100036", "Pınar Günlük Süt 1 L", "Süt", "🥛", 7, 40));
        products.add(product("p4", "8690550100043", "Sütaş Ayran 1 L", "İçecek", "🥤", 20, 36));
        products.add(product("p5", "8690550100050", "Ülker Çikolatalı Gofret 48 g", "Atıştırmalık", "🍫", 180, 17));
        products.add(product("p6", "8690550100067", "Tamek Domates Salçası 830 g", "Konserve", "🥫", 540, 52));
        products.add(product("p7", "8690550100074", "Pınar Maden Suyu 1,5 L", "İçecek", "💧", 365, 11));
        products.add(product("p8", "8690550100081", "Eti Popkek 12 li Paket", "Atıştırmalık", "🍪", 240, 34));

        Random r = new Random(20261219);
        String today = todayS();
        int prId = 1;
        for (int pi = 0; pi < products.size(); pi++) {
            Map<String, Object> p = M(products.get(pi));
            for (int si = 0; si < stores.size(); si++) {
                Map<String, Object> s = M(stores.get(si));
                for (int i = 89; i >= 0; i--) {
                    double wave = 1 + 0.025 * Math.sin((i + pi * 3 + si) / 6.0);
                    double noise = 1 + (r.nextDouble() - 0.5) * 0.03;
                    double price = D(p.get("base")) * D(s.get("mult")) * wave * noise;
                    Map<String, Object> x = new LinkedHashMap<>();
                    x.put("id", "pr" + (prId++));
                    x.put("productId", p.get("id"));
                    x.put("storeId", s.get("id"));
                    x.put("date", addDays(today, -i));
                    x.put("price", r2(price));
                    x.put("source", "seed");
                    x.put("userId", null);
                    prices.add(x);
                }
            }
        }

        setFinal("p1", "s6", 0, 104.50); setFinal("p1", "s6", 8, 95.00);
        setFinal("p1", "s3", 0, 89.75); setFinal("p1", "s4", 0, 91.20);
        setFinal("p1", "s1", 0, 97.40); setFinal("p1", "s2", 0, 95.90); setFinal("p1", "s5", 0, 93.10);
        setFinal("p1", "s3", 1, 92.90);
        setFinal("p2", "s1", 0, 27.20); setFinal("p2", "s1", 20, 24.50);
        setFinal("p2", "s3", 0, 21.10); setFinal("p2", "s5", 0, 20.80);
        setFinal("p3", "s3", 0, 38.50); setFinal("p3", "s3", 14, 40.00);
        setFinal("p3", "s3", 1, 41.90);
        setFinal("p3", "s6", 0, 44.20);
        setFinal("p5", "s2", 0, 18.90); setFinal("p5", "s5", 0, 15.90);
        setFinal("p4", "s5", 0, 35.50);
        setFinal("p6", "s4", 0, 52.00); setFinal("p6", "s1", 0, 57.30);
        setFinal("p6", "s4", 1, 54.20);
        setFinal("p8", "s3", 0, 33.40);

        int puId = 1;
        Object[][] sat = {
                {"u0", "p1", "s6", 95.00, 24, 1},
                {"u0", "p2", "s1", 24.50, 729, 2},
                {"u0", "p3", "s3", 40.00, 5, 1},
                {"u0", "p5", "s2", 17.50, 181, 1},
                {"u0", "p6", "s4", 52.00, 109, 1},
                {"u1", "p1", "s3", 89.75, 9, 1},
                {"u1", "p2", "s3", 21.10, 9, 1},
                {"u1", "p3", "s3", 38.50, 9, 1},
                {"u1", "p5", "s5", 15.90, 12, 1},
                {"u2", "p1", "s4", 91.20, 15, 1},
                {"u2", "p4", "s5", 35.50, 7, 1},
                {"u2", "p7", "s6", 13.20, 4, 1},
                {"u3", "p2", "s2", 23.90, 20, 1},
                {"u3", "p3", "s1", 41.00, 11, 1},
                {"u3", "p6", "s1", 57.30, 30, 1},
                {"u3", "p8", "s3", 33.40, 6, 1},
        };
        for (Object[] a : sat) {
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("id", "pu" + (puId++));
            p.put("userId", a[0]); p.put("productId", a[1]); p.put("storeId", a[2]);
            p.put("price", (Double) a[3]); p.put("qty", (Integer) a[5]);
            p.put("date", addDays(today, -(Integer) a[4]));
            p.put("location", null);
            purchases.add(p);
        }

        users.add(user("u0", "Sen", 120, sp("s1", 20, "s3", 100)));
        users.add(user("u1", "Ahmet", 340, sp("s3", 260)));
        users.add(user("u2", "Ayşe", 210, sp("s5", 140)));
        users.add(user("u3", "Mehmet", 180, sp("s1", 150, "s2", 30)));
    }

    static Map<String, Long> sp(Object... kv) {
        Map<String, Long> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], ((Number) kv[i + 1]).longValue());
        return m;
    }
    static Map<String, Object> user(String id, String name, long points, Map<String, Long> storePoints) {
        Map<String, Object> u = new LinkedHashMap<>();
        u.put("id", id); u.put("name", name); u.put("points", points);
        u.put("storePoints", storePoints); u.put("location", null);
        return u;
    }

    static void setFinal(String productId, String storeId, int ago, double value) {
        String date = addDays(todayS(), -ago);
        for (Object o : prices) {
            Map<String, Object> x = M(o);
            if (x.get("productId").equals(productId) && x.get("storeId").equals(storeId) && x.get("date").equals(date)) {
                x.put("price", value);
                return;
            }
        }
    }

    // =====================================================================
    //  4) SORGULAR
    // =====================================================================
    static Map<String, Object> latestPrice(String productId, String storeId) {
        Map<String, Object> best = null;
        for (Object o : prices) {
            Map<String, Object> x = M(o);
            if (!x.get("productId").equals(productId) || !x.get("storeId").equals(storeId)) continue;
            if (best == null || ((String) x.get("date")).compareTo((String) best.get("date")) > 0
                    || (x.get("date").equals(best.get("date")) && ((String) x.get("id")).compareTo((String) best.get("id")) > 0)) {
                best = x;
            }
        }
        return best;
    }

    static List<Object> currentPrices(String productId) {
        List<Object> out = new ArrayList<>();
        for (Object so : stores) {
            Map<String, Object> s = M(so);
            Map<String, Object> lp = latestPrice(productId, (String) s.get("id"));
            if (lp != null) {
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("store", s);
                r.put("price", lp);
                out.add(r);
            }
        }
        out.sort((a, b) -> Double.compare(D(M(M(a).get("price")).get("price")), D(M(M(b).get("price")).get("price"))));
        return out;
    }

    static List<Object> minSeries(String productId, int days) {
        List<Object> out = new ArrayList<>();
        String today = todayS();
        for (int i = days - 1; i >= 0; i--) {
            String date = addDays(today, -i);
            Double min = null;
            for (Object o : prices) {
                Map<String, Object> x = M(o);
                if (x.get("productId").equals(productId) && x.get("date").equals(date)) {
                    double v = D(x.get("price"));
                    if (min == null || v < min) min = v;
                }
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("date", date);
            row.put("price", min);
            out.add(row);
        }
        return out;
    }

    static Map<String, Object> lastPaid(String userId, String productId) {
        Map<String, Object> best = null;
        for (Object o : purchases) {
            Map<String, Object> p = M(o);
            if (!p.get("userId").equals(userId) || !p.get("productId").equals(productId)) continue;
            if (best == null || ((String) p.get("date")).compareTo((String) best.get("date")) > 0
                    || (p.get("date").equals(best.get("date")) && ((String) p.get("id")).compareTo((String) best.get("id")) > 0)) {
                best = p;
            }
        }
        return best;
    }

    static List<Object> pantryOf(String userId) {
        List<Object> out = new ArrayList<>();
        for (Object o : purchases) {
            Map<String, Object> p = M(o);
            if (!p.get("userId").equals(userId)) continue;
            Map<String, Object> prod = productById((String) p.get("productId"));
            Map<String, Object> st = storeById((String) p.get("storeId"));
            Map<String, Object> row = new LinkedHashMap<>(p);
            row.put("product", prod);
            row.put("store", st);
            row.put("expiry", addDays((String) p.get("date"), ((Number) prod.get("shelf")).intValue()));
            row.put("daysLeft", daysBetween(todayS(), (String) row.get("expiry")));
            out.add(row);
        }
        out.sort((a, b) -> Long.compare(LG(M(a).get("daysLeft")), LG(M(b).get("daysLeft"))));
        return out;
    }

    static List<Object> couponsOf(Map<String, Object> user) {
        List<Object> out = new ArrayList<>();
        @SuppressWarnings("unchecked")
        Map<String, Long> sp = (Map<String, Long>) user.get("storePoints");
        for (Object so : stores) {
            Map<String, Object> s = M(so);
            long v = sp != null && sp.get(s.get("id")) != null ? sp.get(s.get("id")) : 0;
            int k = (int) (v / 100);
            for (int i = 1; i <= k; i++) {
                Map<String, Object> c = new LinkedHashMap<>();
                c.put("id", "c-" + s.get("id") + "-" + i);
                c.put("storeId", s.get("id"));
                c.put("storeName", s.get("name"));
                c.put("amount", 10);
                out.add(c);
            }
        }
        return out;
    }

    static void addPoints(Map<String, Object> user, long amount, String storeId) {
        user.put("points", LG(user.get("points")) + amount);
        if (storeId != null) {
            @SuppressWarnings("unchecked")
            Map<String, Long> sp = (Map<String, Long>) user.get("storePoints");
            if (sp == null) { sp = new LinkedHashMap<>(); user.put("storePoints", sp); }
            sp.put(storeId, sp.getOrDefault(storeId, 0L) + amount);
        }
    }

    static List<Object> computeNotifications(String userId) {
        Map<String, Map<String, Object>> last = new LinkedHashMap<>();
        for (Object o : purchases) {
            Map<String, Object> p = M(o);
            if (!p.get("userId").equals(userId)) continue;
            String pid = (String) p.get("productId");
            Map<String, Object> cur = last.get(pid);
            if (cur == null || ((String) p.get("date")).compareTo((String) cur.get("date")) > 0
                    || (p.get("date").equals(cur.get("date")) && ((String) p.get("id")).compareTo((String) cur.get("id")) > 0)) {
                last.put(pid, p);
            }
        }
        List<Object> notifs = new ArrayList<>();
        for (String pid : last.keySet()) {
            Map<String, Object> p = last.get(pid);
            Map<String, Object> prod = productById(pid);
            Map<String, Object> st = storeById((String) p.get("storeId"));
            Map<String, Object> curAt = latestPrice(pid, (String) p.get("storeId"));
            if (curAt != null) {
                double diff = r2(D(curAt.get("price")) - D(p.get("price")));
                if (diff >= 1) {
                    notifs.add(notif("zam", pid, (String) prod.get("name"), (String) p.get("storeId"),
                            st.get("name") + "’de zam! Son aldığın " + tl(D(p.get("price"))) + " → şimdi " + tl(D(curAt.get("price"))) +
                                    " (+%" + Math.round(diff / D(p.get("price")) * 100) + ")"));
                } else if (diff <= -1) {
                    notifs.add(notif("dus", pid, (String) prod.get("name"), (String) p.get("storeId"),
                            "Fiyat düştü! " + st.get("name") + "’de son aldığın " + tl(D(p.get("price"))) + " → şimdi " + tl(D(curAt.get("price")))));
                }
            }
            Map<String, Object> cheaper = null;
            for (Object xo : currentPrices(pid)) {
                Map<String, Object> x = M(xo);
                if (D(M(x.get("price")).get("price")) < D(p.get("price")) - 2) { cheaper = x; break; }
            }
            if (cheaper != null) {
                Map<String, Object> cs = M(cheaper.get("store"));
                notifs.add(notif("firsat", pid, (String) prod.get("name"), (String) cs.get("id"),
                        cs.get("name") + "’de " + tl(D(M(cheaper.get("price")).get("price"))) + " — son aldığın " +
                                tl(D(p.get("price"))) + "’den " + tl(r2(D(p.get("price")) - D(M(cheaper.get("price")).get("price")))) + " daha ucuz"));
            }
            String exp = addDays((String) p.get("date"), ((Number) prod.get("shelf")).intValue());
            long daysLeft = daysBetween(todayS(), exp);
            if (daysLeft < 0) {
                notifs.add(notif("skt", pid, (String) prod.get("name"), (String) p.get("storeId"),
                        prod.get("name") + ": tahmini son kullanma tarihi " + fmtDate(exp) + " geçti, güvenle tüket"));
            } else if (daysLeft <= 30) {
                notifs.add(notif("skt", pid, (String) prod.get("name"), (String) p.get("storeId"),
                        prod.get("name") + ": son kullanma tarihi dolmak üzere, ≈" + daysLeft + " gün kaldı (" + fmtDate(exp) + ")"));
            }
        }
        notifs.sort((a, b) -> Long.compare(order(S(M(a).get("type"))), order(S(M(b).get("type")))));
        return notifs;
    }

    static Map<String, Object> notif(String type, String productId, String title, String storeId, String text) {
        Map<String, Object> n = new LinkedHashMap<>();
        n.put("type", type); n.put("productId", productId); n.put("title", title);
        n.put("storeId", storeId); n.put("text", text);
        return n;
    }
    static long order(String type) {
        switch (type) {
            case "skt": return 0;
            case "zam": return 1;
            case "dus": return 2;
            case "firsat": return 3;
            default: return 4;
        }
    }

    static List<Object> computeDrops() {
        String today = todayS();
        List<Object> drops = new ArrayList<>();
        for (Object po : products) {
            Map<String, Object> p = M(po);
            for (Object so : stores) {
                Map<String, Object> s = M(so);
                List<Object> obs = new ArrayList<>();
                for (Object xo : prices) {
                    Map<String, Object> x = M(xo);
                    if (x.get("productId").equals(p.get("id")) && x.get("storeId").equals(s.get("id"))
                            && daysBetween((String) x.get("date"), today) <= 2) obs.add(x);
                }
                TreeSet<String> ds = new TreeSet<>();
                for (Object o : obs) ds.add((String) M(o).get("date"));
                if (ds.size() < 2) continue;
                List<String> dates = new ArrayList<>(ds);
                double oldV = D(lastOf(obs, dates.get(dates.size() - 2)).get("price"));
                double newV = D(lastOf(obs, dates.get(dates.size() - 1)).get("price"));
                if (oldV > 0 && newV <= oldV * 0.97) {
                    Map<String, Object> d = new LinkedHashMap<>();
                    d.put("productId", p.get("id")); d.put("storeId", s.get("id"));
                    d.put("storeName", s.get("name")); d.put("area", s.get("area"));
                    d.put("old", r2(oldV)); d.put("neu", r2(newV));
                    d.put("pct", Math.round((oldV - newV) / oldV * 1000) / 10.0);
                    drops.add(d);
                }
            }
        }
        drops.sort((a, b) -> Double.compare(D(M(b).get("pct")), D(M(a).get("pct"))));
        return drops;
    }

    static Map<String, Object> lastOf(List<Object> obs, String date) {
        List<Object> f = new ArrayList<>();
        for (Object o : obs) if (M(o).get("date").equals(date)) f.add(o);
        f.sort((a, b) -> ((String) M(a).get("id")).compareTo((String) M(b).get("id")));
        return M(f.get(f.size() - 1));
    }

    static List<Object> communityFeed() {
        List<Object> items = new ArrayList<>();
        for (Object o : purchases) {
            Map<String, Object> p = M(o);
            Map<String, Object> u = userById((String) p.get("userId"));
            Map<String, Object> prod = productById((String) p.get("productId"));
            Map<String, Object> st = storeById((String) p.get("storeId"));
            Map<String, Object> it = new LinkedHashMap<>();
            it.put("date", p.get("date")); it.put("id", p.get("id"));
            it.put("userId", p.get("userId")); it.put("userName", u != null ? u.get("name") : "?");
            it.put("productName", prod.get("name")); it.put("storeName", st.get("name"));
            it.put("storeArea", st.get("area")); it.put("price", p.get("price"));
            items.add(it);
        }
        for (Object o : prices) {
            Map<String, Object> pr = M(o);
            if ("seed".equals(pr.get("source")) || pr.get("userId") == null) continue;
            Map<String, Object> u = userById((String) pr.get("userId"));
            Map<String, Object> prod = productById((String) pr.get("productId"));
            Map<String, Object> st = storeById((String) pr.get("storeId"));
            Map<String, Object> it = new LinkedHashMap<>();
            it.put("date", pr.get("date")); it.put("id", pr.get("id"));
            it.put("userId", pr.get("userId")); it.put("userName", u != null ? u.get("name") : "?");
            it.put("productName", prod.get("name")); it.put("storeName", st.get("name"));
            it.put("storeArea", st.get("area")); it.put("price", pr.get("price"));
            it.put("check", Boolean.TRUE);
            items.add(it);
        }
        List<Object> out = new ArrayList<>();
        for (Object o : items) {
            Map<String, Object> it = M(o);
            if (daysBetween((String) it.get("date"), todayS()) <= 45) out.add(it);
        }
        out.sort((a, b) -> {
            int c = ((String) M(b).get("date")).compareTo((String) M(a).get("date"));
            if (c != 0) return c;
            return ((String) M(b).get("id")).compareTo((String) M(a).get("id"));
        });
        return out.size() > 12 ? out.subList(0, 12) : out;
    }

    static double haversineM(double lat1, double lng1, double lat2, double lng2) {
        double R = 6371000, rad = Math.PI / 180;
        double dLat = (lat2 - lat1) * rad, dLng = (lng2 - lng1) * rad;
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(lat1 * rad) * Math.cos(lat2 * rad) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return Math.round(R * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a)));
    }

    static Map<String, Object> nearestStore(double lat, double lng) {
        Map<String, Object> best = null;
        double bestD = Double.MAX_VALUE;
        for (Object so : stores) {
            Map<String, Object> s = M(so);
            double d = haversineM(lat, lng, D(s.get("lat")), D(s.get("lng")));
            if (d < bestD) { bestD = d; best = s; }
        }
        return best;
    }

    // =====================================================================
    //  5) KALICILIK (data/db.json)
    // =====================================================================
    static Path kok() {
        List<Path> aday = new ArrayList<>();
        aday.add(Paths.get(""));
        aday.add(Paths.get(System.getProperty("user.dir")));
        try {
            Path sinif = Paths.get(CCMarket.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            Path p = sinif;
            for (int i = 0; i < 8 && p != null; i++) {
                aday.add(p);
                p = p.getParent();
            }
        } catch (Exception ignored) {}
        for (Path a : aday) {
            try {
                Path n = a.toAbsolutePath().normalize();
                if (Files.exists(n.resolve("web").resolve("index.html"))) return n;
            } catch (Exception ignored) {}
        }
        return Paths.get("").toAbsolutePath().normalize();
    }
    static Path webKok() { return kok().resolve("web").toAbsolutePath().normalize(); }
    static Path dataKok() { return kok().resolve("data").toAbsolutePath().normalize(); }

    static void kaydet() {
        try {
            Path dir = dataKok();
            if (!Files.exists(dir)) Files.createDirectory(dir);
            Map<String, Object> db = new LinkedHashMap<>();
            db.put("stores", stores); db.put("products", products); db.put("prices", prices);
            db.put("purchases", purchases); db.put("users", users); db.put("coupons", coupons);
            Path tmp = dataKok().resolve("db.json.tmp");
            Files.write(tmp, json(db).getBytes(StandardCharsets.UTF_8));
            Files.move(tmp, dataKok().resolve("db.json"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            System.err.println("Kayıt hatası: " + e.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    static void yukle() {
        Path f = dataKok().resolve("db.json");
        if (Files.exists(f)) {
            try {
                String s = new String(Files.readAllBytes(f), StandardCharsets.UTF_8);
                Map<String, Object> db = (Map<String, Object>) jsonParse(s);
                stores = (List<Object>) db.get("stores");
                products = (List<Object>) db.get("products");
                prices = (List<Object>) db.get("prices");
                purchases = (List<Object>) db.get("purchases");
                users = (List<Object>) db.get("users");
                coupons = (List<Object>) db.getOrDefault("coupons", new ArrayList<>());
                return;
            } catch (Exception e) {
                System.err.println("Veri okunamadı, yeniden oluşturuluyor: " + e.getMessage());
            }
        }
        seed();
        kaydet();
    }

    // =====================================================================
    //  6) HTTP SUNUCU
    // =====================================================================
    static final Set<String> MIME_MAP_KEYS = new HashSet<>(Arrays.asList("html", "js", "css", "svg", "webmanifest", "png", "json"));

    static String mime(String dosya) {
        String ext = "";
        int i = dosya.lastIndexOf('.');
        if (i >= 0) ext = dosya.substring(i + 1).toLowerCase();
        switch (ext) {
            case "html": return "text/html; charset=utf-8";
            case "js": return "text/javascript; charset=utf-8";
            case "css": return "text/css; charset=utf-8";
            case "svg": return "image/svg+xml";
            case "webmanifest": return "application/manifest+json";
            case "png": return "image/png";
            case "json": return "application/json; charset=utf-8";
            default: return "application/octet-stream";
        }
    }

    static void jsonCevap(HttpExchange ex, int code, Object o) throws IOException {
        byte[] b = json(o).getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
        ex.getResponseHeaders().add("Cache-Control", "no-store");
        ex.sendResponseHeaders(code, b.length);
        ex.getResponseBody().write(b);
    }

    static void hata(HttpExchange ex, int code, String msg) throws IOException {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("error", msg);
        jsonCevap(ex, code, m);
    }

    static Map<String, String> query(HttpExchange ex) {
        Map<String, String> q = new HashMap<>();
        String raw = ex.getRequestURI().getRawQuery();
        if (raw != null) {
            for (String p : raw.split("&")) {
                int i = p.indexOf('=');
                if (i > 0) {
                    q.put(URLDecoder.decode(p.substring(0, i), StandardCharsets.UTF_8),
                            URLDecoder.decode(p.substring(i + 1), StandardCharsets.UTF_8));
                }
            }
        }
        return q;
    }

    static Object govde(HttpExchange ex) throws IOException {
        InputStream is = ex.getRequestBody();
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
        String s = new String(bos.toByteArray(), StandardCharsets.UTF_8);
        return s.isEmpty() ? null : jsonParse(s);
    }

    static void api(HttpExchange ex, String path, String method) throws IOException {
        Map<String, String> q = query(ex);
        String userId = q.getOrDefault("userId", "u0");

        if (path.equals("/api/bootstrap") && method.equals("GET")) {
            Map<String, Object> user = userById(userId) != null ? userById(userId) : M(users.get(0));
            Map<String, Object> out = new LinkedHashMap<>();
            Map<String, Object> u = new LinkedHashMap<>();
            u.put("id", user.get("id")); u.put("name", user.get("name"));
            u.put("points", user.get("points")); u.put("storePoints", user.get("storePoints"));
            u.put("location", user.get("location"));
            out.put("user", u);
            out.put("stores", stores);
            out.put("products", products);
            out.put("notifications", computeNotifications(user.get("id").toString()));
            out.put("drops", computeDrops());
            out.put("pantry", pantryOf(user.get("id").toString()));
            out.put("coupons", couponsOf(user));
            out.put("community", communityFeed());
            jsonCevap(ex, 200, out);
            return;
        }

        if (path.equals("/api/location")) {
            double lat, lng;
            String uid = userId;
            String address = null;
            if (method.equals("GET")) {
                String a = q.get("lat"), b = q.get("lng");
                if (a == null || b == null) { hata(ex, 400, "Konum eksik"); return; }
                lat = Double.parseDouble(a); lng = Double.parseDouble(b);
            } else {
                Object o = govde(ex);
                Map<String, Object> b = o == null ? new LinkedHashMap<>() : M(o);
                if (b.get("lat") == null || b.get("lng") == null) { hata(ex, 400, "Konum alınamadı"); return; }
                lat = D(b.get("lat")); lng = D(b.get("lng"));
                if (b.get("userId") != null) uid = S(b.get("userId"));
                if (b.get("address") != null) address = S(b.get("address"));
            }
            Map<String, Object> user = userById(uid) != null ? userById(uid) : M(users.get(0));
            Map<String, Object> near = nearestStore(lat, lng);
            Map<String, Object> loc = new LinkedHashMap<>();
            loc.put("lat", lat); loc.put("lng", lng);
            loc.put("district", near.get("area"));
            loc.put("storeId", near.get("id"));
            loc.put("storeName", near.get("name"));
            loc.put("distanceM", haversineM(lat, lng, D(near.get("lat")), D(near.get("lng"))));
            if (address != null) loc.put("address", address);
            loc.put("at", todayS() + "T00:00:00Z");
            user.put("location", loc);
            kaydet();
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", Boolean.TRUE);
            out.put("location", loc);
            out.put("store", near);
            out.put("distanceM", loc.get("distanceM"));
            jsonCevap(ex, 200, out);
            return;
        }

        if (path.startsWith("/api/product/")) {
            String barcode = URLDecoder.decode(path.substring("/api/product/".length()), StandardCharsets.UTF_8);
            Map<String, Object> prod = findByBarcode(barcode);
            if (prod == null) { hata(ex, 404, "Bu barkoda ürün yok"); return; }
            List<Object> cps = currentPrices((String) prod.get("id"));
            Map<String, Object> lp = lastPaid(userId, (String) prod.get("id"));
            Map<String, Object> lpStore = lp != null ? storeById((String) lp.get("storeId")) : null;
            long buys = 0;
            for (Object o : purchases) {
                Map<String, Object> p = M(o);
                if (p.get("productId").equals(prod.get("id")) && daysBetween((String) p.get("date"), todayS()) <= 60) buys++;
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("product", prod);
            if (lp != null) {
                Map<String, Object> l = new LinkedHashMap<>();
                l.put("storeId", lp.get("storeId")); l.put("storeName", lpStore.get("name"));
                l.put("price", lp.get("price")); l.put("date", lp.get("date")); l.put("qty", lp.get("qty"));
                out.put("lastPaid", l);
            } else {
                out.put("lastPaid", null);
            }
            List<Object> plist = new ArrayList<>();
            String cheapestId = null;
            for (Object xo : cps) {
                Map<String, Object> x = M(xo);
                Map<String, Object> s = M(x.get("store"));
                Map<String, Object> pr = M(x.get("price"));
                if (cheapestId == null) cheapestId = (String) s.get("id");
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("storeId", s.get("id")); row.put("storeName", s.get("name"));
                row.put("area", s.get("area")); row.put("type", s.get("type"));
                row.put("price", pr.get("price")); row.put("date", pr.get("date"));
                row.put("delta", lp != null ? r2(D(pr.get("price")) - D(lp.get("price"))) : null);
                plist.add(row);
            }
            out.put("prices", plist);
            out.put("cheapestId", cheapestId);
            out.put("series", minSeries((String) prod.get("id"), 30));
            out.put("buys", buys);
            jsonCevap(ex, 200, out);
            return;
        }

        if (path.equals("/api/pantry") && method.equals("GET")) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("pantry", pantryOf(userId));
            jsonCevap(ex, 200, out);
            return;
        }

        if (path.equals("/api/community") && method.equals("GET")) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("community", communityFeed());
            jsonCevap(ex, 200, out);
            return;
        }

        if (path.equals("/api/purchase") && method.equals("POST")) {
            Object o = govde(ex);
            Map<String, Object> b = o == null ? new LinkedHashMap<>() : M(o);
            Map<String, Object> user = userById(b.get("userId") == null ? userId : S(b.get("userId")));
            Map<String, Object> prod = b.get("barcode") == null ? null : findByBarcode(S(b.get("barcode")));
            Map<String, Object> st = b.get("storeId") == null ? null : storeById(S(b.get("storeId")));
            if (user == null || prod == null || st == null || D(b.get("price")) <= 0) { hata(ex, 400, "Eksik veya hatalı alan"); return; }
            String date = b.get("date") != null ? S(b.get("date")) : todayS();
            int qty = b.get("qty") != null ? (int) LG(b.get("qty")) : 1;
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("id", "pu" + System.currentTimeMillis());
            p.put("userId", user.get("id")); p.put("productId", prod.get("id")); p.put("storeId", st.get("id"));
            p.put("price", r2(D(b.get("price")))); p.put("qty", qty); p.put("date", date);
            p.put("location", b.get("location"));
            purchases.add(p);
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("id", "pr" + System.currentTimeMillis());
            x.put("productId", prod.get("id")); x.put("storeId", st.get("id"));
            x.put("date", date); x.put("price", r2(D(b.get("price"))));
            x.put("source", "purchase"); x.put("userId", user.get("id"));
            prices.add(x);
            addPoints(user, 2, (String) st.get("id"));
            kaydet();
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", Boolean.TRUE); out.put("earned", 2);
            Map<String, Object> u = new LinkedHashMap<>();
            u.put("points", user.get("points")); u.put("storePoints", user.get("storePoints"));
            out.put("user", u);
            out.put("notifications", computeNotifications(user.get("id").toString()));
            out.put("coupons", couponsOf(user));
            jsonCevap(ex, 200, out);
            return;
        }

        if (path.equals("/api/price-check") && method.equals("POST")) {
            Object o = govde(ex);
            Map<String, Object> b = o == null ? new LinkedHashMap<>() : M(o);
            Map<String, Object> user = userById(b.get("userId") == null ? userId : S(b.get("userId")));
            Map<String, Object> prod = b.get("barcode") == null ? null : findByBarcode(S(b.get("barcode")));
            Map<String, Object> st = b.get("storeId") == null ? null : storeById(S(b.get("storeId")));
            if (user == null || prod == null || st == null || D(b.get("price")) <= 0) { hata(ex, 400, "Eksik veya hatalı alan"); return; }
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("id", "pr" + System.currentTimeMillis());
            x.put("productId", prod.get("id")); x.put("storeId", st.get("id"));
            x.put("date", todayS()); x.put("price", r2(D(b.get("price"))));
            x.put("source", "check"); x.put("userId", user.get("id"));
            prices.add(x);
            addPoints(user, 2, (String) st.get("id"));
            kaydet();
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", Boolean.TRUE); out.put("earned", 2);
            Map<String, Object> u = new LinkedHashMap<>();
            u.put("points", user.get("points")); u.put("storePoints", user.get("storePoints"));
            out.put("user", u);
            out.put("notifications", computeNotifications(user.get("id").toString()));
            jsonCevap(ex, 200, out);
            return;
        }

        if (path.equals("/api/receipt") && method.equals("POST")) {
            Object o = govde(ex);
            Map<String, Object> b = o == null ? new LinkedHashMap<>() : M(o);
            Map<String, Object> user = userById(b.get("userId") == null ? userId : S(b.get("userId")));
            Map<String, Object> st = b.get("storeId") == null ? null : storeById(S(b.get("storeId")));
            if (user == null || st == null || b.get("items") == null) { hata(ex, 400, "Fiş için ürün girin"); return; }
            String date = b.get("date") != null ? S(b.get("date")) : todayS();
            double total = 0;
            for (Object io : L(b.get("items"))) {
                Map<String, Object> it = M(io);
                Map<String, Object> prod = it.get("barcode") == null ? null : findByBarcode(S(it.get("barcode")));
                if (prod == null) { hata(ex, 404, "Barkod bulunamadı: " + S(it.get("barcode"))); return; }
                int qty = it.get("qty") != null ? (int) LG(it.get("qty")) : 1;
                double price = D(it.get("price")) > 0 ? r2(D(it.get("price"))) : D(latestPrice(prod.get("id").toString(), st.get("id").toString()).get("price"));
                total += price * qty;
                Map<String, Object> p = new LinkedHashMap<>();
                p.put("id", "pu" + System.currentTimeMillis() + Math.random());
                p.put("userId", user.get("id")); p.put("productId", prod.get("id")); p.put("storeId", st.get("id"));
                p.put("price", price); p.put("qty", qty); p.put("date", date);
                p.put("location", b.get("location"));
                purchases.add(p);
                Map<String, Object> x = new LinkedHashMap<>();
                x.put("id", "pr" + System.currentTimeMillis() + Math.random());
                x.put("productId", prod.get("id")); x.put("storeId", st.get("id"));
                x.put("date", date); x.put("price", price);
                x.put("source", "purchase"); x.put("userId", user.get("id"));
                prices.add(x);
            }
            int earned = 10 + 2 * L(b.get("items")).size();
            addPoints(user, earned, (String) st.get("id"));
            kaydet();
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", Boolean.TRUE); out.put("earned", earned); out.put("total", r2(total));
            Map<String, Object> u = new LinkedHashMap<>();
            u.put("points", user.get("points")); u.put("storePoints", user.get("storePoints"));
            out.put("user", u);
            out.put("coupons", couponsOf(user));
            out.put("notifications", computeNotifications(user.get("id").toString()));
            jsonCevap(ex, 200, out);
            return;
        }

        if (path.equals("/api/product") && method.equals("POST")) {
            Object o = govde(ex);
            Map<String, Object> b = o == null ? new LinkedHashMap<>() : M(o);
            String barcode = b.get("barcode") == null ? null : S(b.get("barcode"));
            String name = b.get("name") == null ? null : S(b.get("name"));
            if (barcode == null || name == null) { hata(ex, 400, "Barkod ve isim gerekli"); return; }
            if (findByBarcode(barcode) != null) { hata(ex, 400, "Bu barkod zaten var"); return; }
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("id", "p" + System.currentTimeMillis());
            p.put("barcode", barcode);
            p.put("name", name);
            p.put("cat", b.get("cat") == null ? "Market" : S(b.get("cat")));
            p.put("emoji", b.get("emoji") == null ? "🛒" : S(b.get("emoji")));
            p.put("shelf", b.get("shelf") == null ? 30 : (int) LG(b.get("shelf")));
            p.put("base", b.get("base") == null ? 0 : r2(D(b.get("base"))));
            products.add(p);
            kaydet();
            jsonCevap(ex, 200, p);
            return;
        }

        if (path.equals("/api/reset") && method.equals("POST")) {
            purchases.clear();
            prices.clear();
            coupons.clear();
            for (Object o : users) {
                Map<String, Object> u = M(o);
                u.put("points", 0L);
                u.put("storePoints", new LinkedHashMap<String, Long>());
                u.put("location", null);
            }
            kaydet();
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", Boolean.TRUE);
            jsonCevap(ex, 200, out);
            return;
        }

        hata(ex, 404, "Bilinmeyen uç nokta");
    }

    static void statik(HttpExchange ex, String path) throws IOException {
        if (path.equals("/")) path = "/index.html";
        Path root = webKok();
        if (!Files.exists(root.resolve("index.html"))) {
            byte[] b = ("<h1>web klasörü bulunamadı</h1><p>Program, web/index.html dosyasını bulamadı. "
                    + "web/ klasörünün proje kökünde olduğundan emin ol.</p>").getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "text/html; charset=utf-8");
            ex.sendResponseHeaders(500, b.length);
            ex.getResponseBody().write(b);
            return;
        }
        Path f = root.resolve(path.substring(1)).normalize();
        if (!f.startsWith(root)) { hata(ex, 403, "Yasak"); return; }
        if (!Files.exists(f)) { hata(ex, 404, "Bulunamadı"); return; }
        byte[] data = Files.readAllBytes(f);
        ex.getResponseHeaders().add("Content-Type", mime(f.toString()));
        ex.sendResponseHeaders(200, data.length);
        ex.getResponseBody().write(data);
    }

    public static void main(String[] args) throws Exception {
        yukle();
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 3000;
        HttpServer server = HttpServer.create(new InetSocketAddress("0.0.0.0", port), 0);
        server.createContext("/", ex -> {
            try {
                String path = ex.getRequestURI().getPath();
                String method = ex.getRequestMethod();
                if (path.startsWith("/api/")) api(ex, path, method);
                else statik(ex, path);
            } catch (Exception e) {
                e.printStackTrace();
                try { hata(ex, 500, "Sunucu hatası"); } catch (Exception ignored) {}
            } finally {
                ex.close();
            }
        });
        server.start();
        System.out.println("Proje kökü: " + kok());
        System.out.println("Web klasörü: " + webKok());
        System.out.println("CCMarket çalışıyor → http://localhost:" + port);
        try {
            java.util.Enumeration<java.net.NetworkInterface> ns = java.net.NetworkInterface.getNetworkInterfaces();
            while (ns.hasMoreElements()) {
                java.net.NetworkInterface ni = ns.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                java.util.Enumeration<java.net.InetAddress> as = ni.getInetAddresses();
                while (as.hasMoreElements()) {
                    java.net.InetAddress a = as.nextElement();
                    if (a instanceof java.net.Inet4Address && !a.isLoopbackAddress()) {
                        System.out.println("Telefon bu adresten de açabilir → http://" + a.getHostAddress() + ":" + port);
                    }
                }
            }
        } catch (Exception ignored) {}
        System.out.println("Kapatmak için Ctrl+C");
    }
}