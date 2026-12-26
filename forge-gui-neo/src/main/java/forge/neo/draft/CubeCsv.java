package forge.neo.draft;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import forge.StaticData;
import forge.card.CardDb;
import forge.item.PaperCard;

/**
 * El CSV que exporta CubeCobra: una fila por copia y las columnas por su
 * nombre, que han ido cambiando de sitio. Aqui hacen falta el nombre, la
 * expansion y las <b>etiquetas</b> ({@code tags}, separadas por {@code ;}).
 *
 * <p>Java sencillo: lo carga Android.
 */
final class CubeCsv {

    private CubeCsv() {
    }

    /** Una copia de una carta. */
    static final class Row {
        final String name;
        final String set;
        final List<String> tags;

        Row(final String name, final String set, final List<String> tags) {
            this.name = name;
            this.set = set;
            this.tags = tags;
        }
    }

    /**
     * Las cartas del cubo, sin las del maybeboard ni otros tableros.
     * {@code null} si no es un CSV de CubeCobra (le falta la columna del nombre
     * o la de las etiquetas).
     */
    static List<Row> parse(final String text) {
        final List<List<String>> lines = cells(text.startsWith("\ufeff") ? text.substring(1) : text);
        if (lines.isEmpty()) {
            return null;
        }
        final List<String> header = new ArrayList<>();
        for (final String h : lines.get(0)) {
            header.add(h.trim().toLowerCase(Locale.ROOT));
        }
        final int name = header.indexOf("name");
        final int tags = header.indexOf("tags");
        if (name < 0 || tags < 0) {
            return null;
        }
        final int set = header.indexOf("set");
        final int board = header.indexOf("board");
        final int maybe = header.indexOf("maybeboard");
        final List<Row> out = new ArrayList<>();
        for (final List<String> line : lines.subList(1, lines.size())) {
            final String card = cell(line, name);
            final String where = cell(line, board);
            if (card.isEmpty() || "true".equalsIgnoreCase(cell(line, maybe))
                    || !where.isEmpty() && !"mainboard".equalsIgnoreCase(where)) {
                continue;
            }
            final List<String> own = new ArrayList<>();
            for (final String t : cell(line, tags).split("[;,]")) {
                if (!t.trim().isEmpty()) {
                    own.add(t.trim());
                }
            }
            out.add(new Row(card, cell(line, set), own));
        }
        return out;
    }

    private static String cell(final List<String> line, final int column) {
        if (column < 0 || column >= line.size()) {
            return "";
        }
        final String s = line.get(column).trim();
        // CubeCobra pone un ' delante de lo que una hoja de calculo tomaria por formula ("+2 Mace").
        return s.length() > 1 && s.charAt(0) == '\'' && "=+-@".indexOf(s.charAt(1)) >= 0 ? s.substring(1) : s;
    }

    /** RFC 4180: comillas dobles alrededor, dobladas por dentro, y saltos de linea dentro de una celda. */
    private static List<List<String>> cells(final String text) {
        final List<List<String>> lines = new ArrayList<>();
        List<String> line = new ArrayList<>();
        final StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            final char c = text.charAt(i);
            if (quoted) {
                if (c != '"') {
                    cell.append(c);
                } else if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                    cell.append('"');
                    i++;
                } else {
                    quoted = false;
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == ',') {
                line.add(cell.toString());
                cell.setLength(0);
            } else if (c == '\n') {
                line.add(cell.toString());
                cell.setLength(0);
                lines.add(line);
                line = new ArrayList<>();
            } else if (c != '\r') {
                cell.append(c);
            }
        }
        if (cell.length() > 0 || !line.isEmpty()) {
            line.add(cell.toString());
            lines.add(line);
        }
        return lines;
    }

    /**
     * Etiqueta → nombres, solo de las que hacen monton. Una carta va a uno solo:
     * el primero de {@link CubePiles#SLOT_TAGS} que lleve.
     */
    static Map<String, List<String>> byTag(final List<Row> rows) {
        final Map<String, List<String>> out = new LinkedHashMap<>();
        for (final String slot : CubePiles.SLOT_TAGS) {
            out.put(slot, new ArrayList<String>());
        }
        for (final Row row : rows) {
            slots:
            for (final String slot : CubePiles.SLOT_TAGS) {
                for (final String tag : row.tags) {
                    if (slot.equalsIgnoreCase(tag)) {
                        out.get(slot).add(row.name);
                        break slots;
                    }
                }
            }
        }
        return out;
    }

    /**
     * El nombre con el que Forge tiene esa carta, o {@code null} si no la tiene.
     * Las partidas llevan los dos ("Fire // Ice"); las de dos caras y las
     * aventuras, solo el de delante.
     */
    static String forgeName(final Row row) {
        final int back = row.name.indexOf(" // ");
        return isKnown(row.name) ? row.name
                : back > 0 && isKnown(row.name.substring(0, back)) ? row.name.substring(0, back) : null;
    }

    private static boolean isKnown(final String name) {
        for (final CardDb db : StaticData.instance().getAvailableDatabases().values()) {
            final PaperCard card = db.getCard(name);
            if (card != null && !card.getRules().isUnsupported()) {
                return true;
            }
        }
        return false;
    }
}
