package com.zerog.neoessentials.shop;

import com.zerog.neoessentials.util.Place;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Sign shop prices as CSV, for {@code /chestshop export|import} and the dashboard:
 * <pre>item_id,buy_price,sell_price,quantity,shop_type,owner_name,sign_x,sign_y,sign_z,total_sales</pre>
 * A blank price means that side is off.
 *
 * <p>Importing sets prices by item: an {@code SIGN_ADMIN} row (or a blank type) on the first admin
 * shop for that item, a {@code SIGN_PLAYER} row on the first player shop. With {@code create},
 * an admin row without a shop becomes a sign-less admin shop record at a made-up position, as
 * before; it only serves as a price list.
 */
public final class ShopCsv {
    static final String HEADER = "item_id,buy_price,sell_price,quantity,shop_type,owner_name,sign_x,sign_y,sign_z,total_sales";
    static final String CSV_DIMENSION = "neoessentials:csvimport/";

    private ShopCsv() {}

    public record Row(String itemId, BigDecimal buy, BigDecimal sell, int quantity, String shopType, String ownerName) {}

    /** @param skipped one line per row that could not be read */
    public record Rows(List<Row> rows, List<String> skipped) {}

    /** @param changed the shops to store, new ones included */
    public record Applied(List<SignShop> changed, int updated, int created, int skipped, String details) {}

    public static String export(Collection<SignShop> shops) {
        StringBuilder sb = new StringBuilder(HEADER).append('\n');
        for (SignShop s : shops) {
            // Command shops and signs still waiting for an item have no item; their rows are skipped on import.
            sb.append(escape(s.item())).append(',')
              .append(s.buy() != null ? s.buy().toPlainString() : "").append(',')
              .append(s.sell() != null ? s.sell().toPlainString() : "").append(',')
              .append(s.quantity()).append(',')
              .append(s.admin() ? "SIGN_ADMIN" : "SIGN_PLAYER").append(',')
              .append(escape(s.ownerName())).append(',')
              .append(s.sign().x()).append(',').append(s.sign().y()).append(',').append(s.sign().z()).append(',')
              .append(s.sales().count()).append('\n');
        }
        return sb.toString();
    }

    /**
     * The CSV file as an owner finds it, for messages: relative to the server folder when it is
     * inside it (for example {@code config/neoessentials/shop_prices.csv}), else the full path.
     * Always with forward slashes.
     */
    static String shown(Path file, Path serverFolder) {
        Path absolute = file.toAbsolutePath().normalize();
        Path base = serverFolder.toAbsolutePath().normalize();
        Path out = absolute.startsWith(base) ? base.relativize(absolute) : absolute;
        return out.toString().replace('\\', '/');
    }

    public static Rows parse(String csv) {
        List<Row> rows = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        if (csv == null) return new Rows(rows, skipped);
        for (String raw : csv.split("\\r?\\n")) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("item_id")) continue;
            List<String> cols = split(line);
            try {
                if (cols.size() < 4) throw new IllegalArgumentException("fewer than 4 columns");
                String item = cols.get(0).trim();
                int quantity = Integer.parseInt(cols.get(3).trim());
                if (item.isEmpty() || quantity < 1) throw new IllegalArgumentException("no item or quantity below 1");
                BigDecimal buy = amount(cols.get(1)), sell = amount(cols.get(2));
                rows.add(new Row(item, buy, sell, quantity, cols.size() > 4 ? cols.get(4).trim() : "", cols.size() > 5 ? cols.get(5).trim() : ""));
            } catch (RuntimeException e) {
                skipped.add(line + "  (" + e.getMessage() + ")");
            }
        }
        return new Rows(rows, skipped);
    }

    public static Applied apply(List<Row> rows, Collection<SignShop> existing, boolean create) {
        Map<String, SignShop> current = new LinkedHashMap<>();
        for (SignShop s : existing) current.put(s.key(), s);
        Map<String, SignShop> changed = new LinkedHashMap<>();
        int updated = 0, created = 0, skipped = 0;
        StringBuilder made = new StringBuilder();
        for (Row row : rows) {
            boolean admin = row.shopType().isBlank() || row.shopType().equalsIgnoreCase("SIGN_ADMIN");
            SignShop match = null;
            for (SignShop s : current.values()) {
                if (s.admin() == admin && s.item() != null && s.item().equalsIgnoreCase(row.itemId())) {
                    match = s;
                    break;
                }
            }
            if (match != null) {
                SignShop priced = match.withPrices(row.buy() != null ? row.buy() : match.buy(), row.sell() != null ? row.sell() : match.sell());
                current.put(priced.key(), priced);
                changed.put(priced.key(), priced);
                updated++;
            } else if (admin && create) {
                SignShop fresh = new SignShop(new Place(CSV_DIMENSION + row.itemId(), 0, 0, 0), null, SignShop.ADMIN_NAME,
                    row.quantity(), row.buy(), row.sell(), row.itemId(), null, null, null, SignShop.Hologram.OFF, Sales.NONE, 0);
                current.put(fresh.key(), fresh);
                changed.put(fresh.key(), fresh);
                made.append(' ').append(row.itemId());
                created++;
            } else {
                skipped++;
            }
        }
        String details = String.format(Locale.ROOT, "Updated=%d Created=%d Skipped=%d%s", updated, created, skipped,
            made.isEmpty() ? "" : " (new:" + made + ")");
        return new Applied(List.copyOf(changed.values()), updated, created, skipped, details);
    }

    private static BigDecimal amount(String text) {
        String t = text.trim();
        if (t.isEmpty()) return null;
        BigDecimal value = new BigDecimal(t);
        if (value.signum() < 0) throw new IllegalArgumentException("price below zero");
        if (!SignText.reasonable(value)) throw new IllegalArgumentException("price too large or too precise");
        return value;
    }

    private static String escape(String value) {
        if (value == null) return "";
        return value.contains(",") || value.contains("\"") || value.contains("\n") ? '"' + value.replace("\"", "\"\"") + '"' : value;
    }

    /** Splits one line, keeping commas inside quotes. */
    private static List<String> split(String line) {
        List<String> fields = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') {
                if (quoted && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    current.append('"');
                    i++;
                } else {
                    quoted = !quoted;
                }
            } else if (c == ',' && !quoted) {
                fields.add(current.toString());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        fields.add(current.toString());
        return fields;
    }
}
