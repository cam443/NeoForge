package forge.neo.draft;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

import org.apache.commons.lang3.tuple.Pair;

import forge.card.ColorSet;
import forge.card.MagicColor;
import forge.gamemodes.limited.CustomLimited;
import forge.item.PaperCard;
import forge.util.FileSection;
import forge.util.FileUtil;

/**
 * <b>Un cubo repartido por montones</b>, como se hace en la mesa: en vez de
 * barajar todo junto, se separa en montones, se baraja cada uno y cada sobre
 * lleva lo suyo de cada monton. Asi ningun sobre sale sin un color, ni con
 * cinco comandantes, y sigue siendo al azar QUE carta toca.
 *
 * <p>Los montones:
 * <ul>
 *   <li>los <b>huecos fijos</b> ("Commander", "Rare Slot"): las cartas con esa
 *       etiqueta en CubeCobra. Las que sobran van al mezclado;</li>
 *   <li>uno por <b>color</b>, por <b>identidad</b> de color: Avacyn's Pilgrim es
 *       dorada y una tierra que solo da blanco es blanca;</li>
 *   <li>el <b>mezclado</b>: doradas, incoloras y las demas tierras, mas las que
 *       sobran de cada color y de cada hueco fijo.</li>
 * </ul>
 *
 * <p>Cuantas sobran de cada color no se pregunta, sale de la cuenta: con el
 * cubo entero salen {@link #sheets} sobres, cada color se queda con lo justo
 * para ellos y el resto va al mezclado. Con 960 cartas (96 comandantes, 48 del
 * hueco raro y 112 de cada color) y sobres de 20 son 48 sobres y pasan 16 de
 * cada color: todos los montones se acaban a la vez.
 *
 * <p>La receta de un importado va en {@code <id>.piles}, al lado de su
 * {@code .dck}, y se puede retocar a mano: volver a importar el cubo cambia las
 * listas de cartas y respeta los numeros. Un cubo sin ese fichero se puede
 * repartir igual, solo por colores ({@link #of}).
 *
 * <p>Java sencillo, como {@link CubeOptions}: lo carga Android.
 */
public final class CubePiles {

    static final String FILE_EXT = ".piles";

    /** Las etiquetas que hacen monton, y cuantas por sobre de fabrica. */
    public static final String COMMANDER = "Commander";
    public static final String RARE_SLOT = "Rare Slot";
    static final String[] SLOT_TAGS = {COMMANDER, RARE_SLOT};

    private static final String RECIPE = "recipe";
    private static final String SLOTS = "slots";

    /** Sobres por jugador. */
    public final int packs;
    /** Cartas por sobre. */
    public final int packSize;
    /** Cartas que se cogen antes de pasar el sobre: 1 o 2. */
    public final int picks;
    /** Cartas de cada color en cada sobre. */
    public final int perColor;
    /** Si los huecos fijos salen de las etiquetas del cubo, y no solo de los colores. */
    public final boolean tagged;

    /** Hueco fijo → cuantas por sobre, en orden. */
    private final Map<String, Integer> slots;
    private final Map<String, List<PaperCard>> slotPiles = new LinkedHashMap<>();
    private final List<List<PaperCard>> colorPiles = new ArrayList<>();
    private final List<PaperCard> mixed = new ArrayList<>();
    /** Los sobres que da el cubo entero. */
    private final int sheets;

    private CubePiles(final Recipe recipe, final CustomLimited cube, final Map<String, List<String>> names) {
        packs = recipe.packs;
        packSize = recipe.packSize;
        picks = recipe.picks;
        perColor = recipe.perColor;
        slots = recipe.slots;
        tagged = !slots.isEmpty();
        split(cube, names);
        sheets = countSheets();
    }

    // ------------------------------------------------------------------
    //  De donde sale
    // ------------------------------------------------------------------

    /**
     * Los montones de ese cubo: los de su receta si la tiene y da para jugar, y
     * si no los de los colores. {@code null} si no se puede repartir asi: un
     * cubo que no se gasta al abrir sobres, uno con huecos por rareza (ya tiene
     * su receta) o uno que no da dos por jugador y color.
     */
    public static CubePiles of(final CustomLimited cube) {
        if (cube == null || cube.getCardPool() == null || !cube.isSingleton()) {
            return null;
        }
        final CubePiles own = fromFile(cube, fileFor(CubeCobra.fileOf(cube)));
        if (own != null && own.isPlayable()) {
            return own;
        }
        final List<Pair<String, Integer>> slots = cube.getSealedProductTemplate().getSlots();
        if (slots.size() != 1 || !"Any".equalsIgnoreCase(slots.get(0).getLeft().trim())) {
            return null;
        }
        final Recipe r = new Recipe();
        r.packs = Math.max(1, cube.getNumPacks());
        r.packSize = slots.get(0).getRight();
        r.perColor = defaultPerColor(r.packSize);
        final CubePiles colors = new CubePiles(r, cube, Collections.<String, List<String>>emptyMap());
        return colors.isPlayable() ? colors : null;
    }

    /** Dos de cada color en un sobre de 15 o de 20, una en uno de 9 o de 10. */
    private static int defaultPerColor(final int packSize) {
        return Math.max(1, packSize / 7);
    }

    private boolean isPlayable() {
        return sheets >= CubeOptions.MIN_PLAYERS * packs;
    }

    /** Hasta cuantos jugadores llegan los sobres. */
    public int maxPlayers() {
        return Math.max(CubeOptions.MIN_PLAYERS, Math.min(CubeOptions.MAX_PLAYERS, sheets / packs));
    }

    /** Cuantos sobres salen del cubo entero. */
    public int sheets() {
        return sheets;
    }

    /** Hueco fijo → cuantas por sobre, para decirlo en pantalla. */
    public Map<String, Integer> slots() {
        return Collections.unmodifiableMap(slots);
    }

    public boolean hasCommanders() {
        return slots.containsKey(COMMANDER);
    }

    /** Cuantas del monton mezclado lleva cada sobre. */
    public int mixedPerPack() {
        return loosePerPack() - perColor * 5;
    }

    /** Lo que no son huecos fijos. */
    private int loosePerPack() {
        int fixed = 0;
        for (final int n : slots.values()) {
            fixed += n;
        }
        return packSize - fixed;
    }

    // ------------------------------------------------------------------
    //  Separar
    // ------------------------------------------------------------------

    private void split(final CustomLimited cube, final Map<String, List<String>> names) {
        // Por copias: de una carta con dos, puede haber una en cada monton.
        final Map<String, Map<String, Integer>> wanted = new LinkedHashMap<>();
        for (final String slot : slots.keySet()) {
            final Map<String, Integer> copies = new LinkedHashMap<>();
            final List<String> list = names.get(slot);
            for (final String name : list == null ? Collections.<String>emptyList() : list) {
                final Integer n = copies.get(key(name));
                copies.put(key(name), n == null ? 1 : n + 1);
            }
            wanted.put(slot, copies);
            slotPiles.put(slot, new ArrayList<PaperCard>());
        }
        for (int i = 0; i < 5; i++) {
            colorPiles.add(new ArrayList<PaperCard>());
        }
        for (final Map.Entry<PaperCard, Integer> e : cube.getCardPool()) {
            final PaperCard card = e.getKey();
            if (card.getRules().isUnsupported()) {
                continue;
            }
            for (int i = 0; i < e.getValue(); i++) {
                pileOf(card, wanted).add(card);
            }
        }
    }

    private List<PaperCard> pileOf(final PaperCard card, final Map<String, Map<String, Integer>> wanted) {
        final String key = key(card.getName());
        for (final Map.Entry<String, Map<String, Integer>> e : wanted.entrySet()) {
            final Integer left = e.getValue().get(key);
            if (left != null && left > 0) {
                e.getValue().put(key, left - 1);
                return slotPiles.get(e.getKey());
            }
        }
        final int color = colorOf(card);
        return color < 0 ? mixed : colorPiles.get(color);
    }

    /** 0 a 4 (WUBRG) si su identidad es de un solo color; -1 si es dorada o incolora. */
    static int colorOf(final PaperCard card) {
        final ColorSet identity = card.getRules().getColorIdentity();
        if (identity.countColors() != 1) {
            return -1;
        }
        for (int i = 0; i < MagicColor.WUBRG.length; i++) {
            if (identity.hasAnyColor(MagicColor.WUBRG[i])) {
                return i;
            }
        }
        return -1;
    }

    /**
     * El nombre para comparar el de CubeCobra con el de Forge: la cara de
     * delante, sin acentos y sin mayusculas ("Lim-Dûl's Vault").
     */
    static String key(final String name) {
        String s = name.trim();
        final int back = s.indexOf(" // ");
        if (back > 0) {
            s = s.substring(0, back);
        }
        return java.text.Normalizer.normalize(s.replace('\u2019', '\''), java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }

    private int countSheets() {
        final int loose = loosePerPack();
        if (loose < 1 || mixedPerPack() < 0) {
            return 0;
        }
        int all = mixed.size();
        int fit = Integer.MAX_VALUE;
        for (final List<PaperCard> pile : colorPiles) {
            all += pile.size();
            if (perColor > 0) {
                fit = Math.min(fit, pile.size() / perColor);
            }
        }
        for (final Map.Entry<String, Integer> e : slots.entrySet()) {
            final int size = slotPiles.get(e.getKey()).size();
            all += size;
            fit = Math.min(fit, size / e.getValue());
        }
        // Lo que sobra de cada monton va al mezclado: lo que manda es el cubo entero.
        return Math.min(fit, all / packSize);
    }

    // ------------------------------------------------------------------
    //  Repartir
    // ------------------------------------------------------------------

    /**
     * Baraja cada monton y reparte {@code count} sobres. Una carta sale tantas
     * veces como copias tenga el cubo.
     *
     * @throws IllegalArgumentException si el cubo no da tantos ({@link #sheets()})
     */
    public List<List<PaperCard>> deal(final int count, final Random rnd) {
        if (count > sheets) {
            throw new IllegalArgumentException("el cubo da " + sheets + " sobres, no " + count);
        }
        final List<List<PaperCard>> out = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            out.add(new ArrayList<PaperCard>(packSize));
        }
        final List<PaperCard> rest = new ArrayList<>(mixed);
        for (final Map.Entry<String, Integer> e : slots.entrySet()) {
            final List<PaperCard> slot = shuffled(slotPiles.get(e.getKey()), rnd);
            final int keep = sheets * e.getValue();
            dealPile(slot.subList(0, keep), e.getValue(), out);
            rest.addAll(slot.subList(keep, slot.size()));
        }
        for (final List<PaperCard> pile : colorPiles) {
            final List<PaperCard> color = shuffled(pile, rnd);
            final int keep = sheets * perColor;
            dealPile(color.subList(0, keep), perColor, out);
            rest.addAll(color.subList(keep, color.size()));
        }
        dealPile(shuffled(rest, rnd), mixedPerPack(), out);
        // Que el sitio dentro del sobre no diga de que monton viene.
        for (final List<PaperCard> pack : out) {
            Collections.shuffle(pack, rnd);
        }
        return out;
    }

    private static List<PaperCard> shuffled(final List<PaperCard> pile, final Random rnd) {
        final List<PaperCard> out = new ArrayList<>(pile);
        Collections.shuffle(out, rnd);
        return out;
    }

    private static void dealPile(final List<PaperCard> pile, final int each, final List<List<PaperCard>> packs) {
        int next = 0;
        for (final List<PaperCard> pack : packs) {
            for (int i = 0; i < each; i++) {
                pack.add(pile.get(next++));
            }
        }
    }

    // ------------------------------------------------------------------
    //  El fichero
    // ------------------------------------------------------------------

    /** Los numeros de la receta. */
    private static final class Recipe {
        private int packs = 3;
        private int packSize = 15;
        private int picks = 1;
        private int perColor = 2;
        private final Map<String, Integer> slots = new LinkedHashMap<>();
    }

    /** {@code cubo.dck} → {@code cubo.piles}. */
    static File fileFor(final File dck) {
        if (dck == null) {
            return null;
        }
        final String name = dck.getName();
        final int dot = name.lastIndexOf('.');
        return new File(dck.getParentFile(), (dot < 0 ? name : name.substring(0, dot)) + FILE_EXT);
    }

    private static CubePiles fromFile(final CustomLimited cube, final File file) {
        if (file == null || !file.isFile()) {
            return null;
        }
        try {
            final Map<String, List<String>> sections = FileSection.parseSections(FileUtil.readFile(file));
            final Recipe recipe = readRecipe(sections);
            if (recipe == null) {
                System.err.println("[neo] la receta " + file + " no vale: se reparte solo por colores");
                return null;
            }
            final Map<String, List<String>> names = new LinkedHashMap<>();
            for (final String slot : recipe.slots.keySet()) {
                names.put(slot, readNames(sections.get(slot)));
            }
            return new CubePiles(recipe, cube, names);
        } catch (final RuntimeException e) {
            System.err.println("[neo] no se ha podido leer la receta " + file + ": " + e);
            return null;
        }
    }

    /**
     * Las cartas del cubo con la etiqueta {@link #COMMANDER}, sean las que sean y
     * se reparta o no por montones: las de la seccion {@code [Commander]} de su
     * fichero. Vacio si se importo sin etiquetas.
     */
    public static List<PaperCard> taggedCommanders(final CustomLimited cube) {
        final List<PaperCard> out = new ArrayList<>();
        final File file = cube == null || cube.getCardPool() == null ? null : fileFor(CubeCobra.fileOf(cube));
        if (file == null || !file.isFile()) {
            return out;
        }
        final java.util.Set<String> names = new java.util.HashSet<>();
        for (final String name : readNames(FileSection.parseSections(FileUtil.readFile(file)).get(COMMANDER))) {
            names.add(key(name));
        }
        for (final Map.Entry<PaperCard, Integer> e : cube.getCardPool()) {
            if (names.contains(key(e.getKey().getName()))) {
                out.add(e.getKey());
            }
        }
        return out;
    }

    /** Null si algun numero no tiene sentido: lo puede haber escrito una persona. */
    private static Recipe readRecipe(final Map<String, List<String>> sections) {
        final List<String> lines = sections.get(RECIPE);
        if (lines == null) {
            return null;
        }
        final Recipe r = new Recipe();
        final FileSection f = FileSection.parse(lines, FileSection.EQUALS_KV_SEPARATOR);
        r.packs = f.getInt("Packs", r.packs);
        r.packSize = f.getInt("PackSize", r.packSize);
        r.picks = f.getInt("PicksAtATime", r.picks);
        r.perColor = f.getInt("PerColor", r.perColor);
        int fixed = 0;
        final List<String> slotLines = sections.get(SLOTS);
        for (final String line : slotLines == null ? Collections.<String>emptyList() : slotLines) {
            final int eq = line.lastIndexOf('=');
            if (eq <= 0) {
                return null;
            }
            final int n = Integer.parseInt(line.substring(eq + 1).trim());
            if (n < 0) {
                return null;
            }
            if (n > 0) {
                r.slots.put(line.substring(0, eq).trim(), n);
                fixed += n;
            }
        }
        final boolean sane = r.packs >= 1 && r.packs <= 30 && r.packSize >= 1 && r.packSize <= 60
                && r.picks >= 1 && r.picks <= 2 && r.perColor >= 0 && fixed + r.perColor * 5 <= r.packSize;
        return sane ? r : null;
    }

    /** "2 Citadel Gate" o "Citadel Gate". */
    private static List<String> readNames(final List<String> lines) {
        final List<String> out = new ArrayList<>();
        for (final String line : lines == null ? Collections.<String>emptyList() : lines) {
            final java.util.regex.Matcher m = COPIES.matcher(line);
            final int n = m.matches() ? Integer.parseInt(m.group(1)) : 1;
            for (int i = 0; i < n; i++) {
                out.add(m.matches() ? m.group(2) : line);
            }
        }
        return out;
    }

    private static final java.util.regex.Pattern COPIES = java.util.regex.Pattern.compile("^(\\d{1,2}) (.+)$");

    /**
     * Guarda la receta de un cubo con sus etiquetas ({@code slot} → nombres).
     * Si ya habia una, se respetan sus numeros. Sin ninguna etiqueta que haga
     * monton no hay receta que guardar.
     */
    static void save(final File file, final Map<String, List<String>> tagged) {
        final Map<String, List<String>> cards = new LinkedHashMap<>();
        for (final String slot : SLOT_TAGS) {
            final List<String> names = tagged.get(slot);
            if (names != null && !names.isEmpty()) {
                cards.put(slot, names);
            }
        }
        if (cards.isEmpty()) {
            file.delete();
            return;
        }
        Recipe r = null;
        if (file.isFile()) {
            try {
                r = readRecipe(FileSection.parseSections(FileUtil.readFile(file)));
            } catch (final RuntimeException e) {
                System.err.println("[neo] la receta que habia en " + file + " no se entiende: " + e);
            }
        }
        if (r == null) {
            r = new Recipe();
            // Con comandantes, el sobre de los Commander de Wizards: 20 cartas,
            // dos legendarias y de dos en dos.
            if (cards.containsKey(COMMANDER)) {
                r.packSize = 20;
                r.picks = 2;
                r.slots.put(COMMANDER, 2);
            }
            if (cards.containsKey(RARE_SLOT)) {
                r.slots.put(RARE_SLOT, 1);
            }
        }
        final List<String> out = new ArrayList<>();
        out.add("# How NeoForge builds the packs of this cube. You can edit the numbers:");
        out.add("# importing the cube again updates the card lists and keeps them.");
        out.add("# Whatever is left of each pack comes from the mixed pile (gold, colorless, other lands).");
        out.add("[" + RECIPE + "]");
        out.add("Packs=" + r.packs);
        out.add("PackSize=" + r.packSize);
        out.add("PicksAtATime=" + r.picks);
        out.add("PerColor=" + r.perColor);
        out.add("[" + SLOTS + "]");
        for (final Map.Entry<String, Integer> e : r.slots.entrySet()) {
            out.add(e.getKey() + "=" + e.getValue());
        }
        for (final Map.Entry<String, List<String>> e : cards.entrySet()) {
            out.add("[" + e.getKey() + "]");
            for (final String name : e.getValue()) {
                out.add("1 " + name);
            }
        }
        FileUtil.writeFile(file, out);
    }
}
