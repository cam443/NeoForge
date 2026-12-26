package forge.neo.draft;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import forge.deck.CardPool;
import forge.deck.Deck;
import forge.deck.DeckGroup;
import forge.deck.DeckSection;
import forge.gamemodes.limited.CustomLimited;
import forge.item.PaperCard;
import forge.model.FModel;
import forge.neo.deck.DeckEditor;

/**
 * {@code cubecheck}: las opciones de un cubo ({@link CubeOptions}) sin ventana
 * (Discord, 29-11-2026): mesas de 2 a 8, sin basicas gratis, y sobres por
 * montones ({@link CubePiles}).
 *
 * <p>Lo importante de lo segundo no es que no reviente sino que <b>los rivales
 * puedan jugar</b>: un mazo de 40 sin tierras de sus colores "funciona" y no
 * lanza una carta. Se mide mazo a mazo y, al final, jugando.
 *
 * <p>{@code -Dneo.cubecheck.games=N} cuantas partidas (3 de fabrica).
 * {@code -Dneo.cubecheck.stats=N}: en vez de lo demas, N drafts sin basicas y
 * cuantos rivales salen flojos, para afinar {@link NoBasicsDeck}.
 */
public final class CubeOptionsCheck {

    private static final String NAME = "neo-cubecheck";
    private static int bad;

    private CubeOptionsCheck() {
    }

    private static void check(final boolean ok, final String what) {
        System.out.println((ok ? "  OK - " : "  FALLO - ") + what);
        if (!ok) {
            bad++;
        }
    }

    public static void run() {
        bad = 0;
        final File dir;
        try {
            dir = java.nio.file.Files.createTempDirectory("neo-cubecheck").toFile();
        } catch (final java.io.IOException e) {
            System.out.println("  FALLO - sin carpeta temporal: " + e);
            return;
        }
        final String before = System.getProperty("neo.cubes.dir");
        System.setProperty("neo.cubes.dir", dir.getPath());
        try {
            final int stats = Integer.getInteger("neo.cubecheck.stats", 0);
            if (stats > 0) {
                stats(stats);
                return;
            }
            // -Dneo.cubecheck.only=house: solo los comandantes con reglas de la casa.
            if ("house".equals(System.getProperty("neo.cubecheck.only"))) {
                checkFlags();
                checkHouse();
                return;
            }
            checkFlags();
            checkPiles();
            checkHouse();
            checkPlayers();
            checkNoBasics();
        } finally {
            if (before == null) {
                System.clearProperty("neo.cubes.dir");
            } else {
                System.setProperty("neo.cubes.dir", before);
            }
            final File[] files = dir.listFiles();
            for (final File f : files == null ? new File[0] : files) {
                f.delete();
            }
            dir.delete();
            forget();
        }
        System.out.println(bad == 0 ? "  TODO BIEN" : "  FALLO: " + bad + " cosas mal");
    }

    private static void forget() {
        if (FModel.getDecks().getDraft().contains(NAME)) {
            DraftRun.of(NAME).discard();
        }
    }

    /** Lo que guarda una temporada, y que las de antes se sigan leyendo. */
    private static void checkFlags() {
        final CubeOptions old = CubeOptions.fromFlags("0");
        final CubeOptions oldCmd = CubeOptions.fromFlags("1");
        final CubeOptions two = CubeOptions.fromFlags(new CubeOptions(false, 2, true).flags());
        check(!old.commander && old.players == 0 && !old.noBasics && oldCmd.commander && "0".equals(old.flags())
                        && "1".equals(oldCmd.flags()) && two.players == 2 && two.noBasics && !two.commander
                        && !new CubeOptions(true, 4, true).noBasics,
                "las opciones se guardan con la temporada y las de antes se leen igual");
        final CubeOptions piles = CubeOptions.fromFlags(new CubeOptions(true, 4, false, true).flags());
        check(!old.piles && !oldCmd.piles && !two.piles && "0p2d".equals(two.flags()) && "1p4s".equals(piles.flags())
                && piles.piles && piles.commander && piles.players == 4, "y los sobres por montones tambien");
        final CubeOptions all = CubeOptions.fromFlags(new CubeOptions(true, 0, false, true).withHouse(true, true, true).flags());
        final CubeOptions mono = CubeOptions.fromFlags(new CubeOptions(true, 0, false).withHouse(false, true, false).flags());
        final CubeOptions off = new CubeOptions(false, 0, false).withHouse(true, true, true);
        check("1slmb".equals(all.flags()) && all.taggedLegends && all.monoPartner && all.onePartner && all.piles
                        && !mono.taggedLegends && mono.monoPartner && !mono.onePartner && "0".equals(off.flags())
                        && !piles.taggedLegends && !piles.monoPartner && !piles.onePartner,
                "y las reglas de la casa, cada una por su lado, apagadas de fabrica y solo con Commander");
        final NeoDraft d = DraftSeason.startDraft(DraftSeason.specOfCube("Legacy prueba", two));
        check(d == null, "una temporada de un cubo que ya no esta no abre nada");
    }

    private static CustomLimited cube(final String name) {
        for (final CustomLimited c : NeoDraft.cubes()) {
            if (c.getName().equals(name)) {
                return c;
            }
        }
        return null;
    }

    /** Guarda un cubo como si viniera de CubeCobra. */
    private static String saveCube(final String id, final String name, final List<PaperCard> cards) {
        final StringBuilder dck = new StringBuilder("[metadata]\nName=" + name + "\n[Main]\n");
        for (final PaperCard c : cards) {
            dck.append("1 ").append(c.getName()).append('\n');
        }
        try {
            return CubeCobra.save(id, dck.toString().getBytes(StandardCharsets.UTF_8));
        } catch (final CubeCobra.ImportException e) {
            check(false, "guardar el cubo de prueba: " + e);
            return null;
        }
    }

    private static List<PaperCard> cardsOf(final String cubeName) {
        return new ArrayList<>(cube(cubeName).getCardPool().toFlatList());
    }

    /** Draftea entero, cogiendo siempre la primera o, sin basicas, algo razonable. */
    private static DeckGroup draft(final NeoDraft draft, final boolean lands) {
        int guard = 0;
        while (!draft.isDone() && guard++ < 400) {
            final List<PaperCard> pack = draft.currentCards();
            PaperCard pick = pack.get(0);
            if (lands && draft.picked().size() % 5 < 2) {
                for (final PaperCard c : pack) {
                    if (NoBasicsDeck.isLand(c)) {
                        pick = c;
                        break;
                    }
                }
            }
            draft.pick(pick);
        }
        final PickedPool pool = new PickedPool();
        pool.planInto(draft, draft.picked());
        forget();
        final DeckGroup saved = draft.save(NAME);
        // La lista decia una expansion cualquiera del cubo (Discord, 22-12-2026).
        check(draft.productName().equals(DraftRun.of(NAME).product()) && !draft.productName().isBlank(),
                "el evento sabe que era el cubo " + DraftRun.of(NAME).product());
        return saved;
    }

    private static int total(final Deck deck) {
        int n = deck.getMain().countAll();
        for (final DeckSection s : new DeckSection[] {DeckSection.Sideboard, DeckSection.Conspiracy}) {
            n += deck.has(s) ? deck.get(s).countAll() : 0;
        }
        return n;
    }

    private static void checkPlayers() {
        final String twobert = "The Original Recipe Twobert";
        final CustomLimited t = cube(twobert);
        check(t != null && CubeOptions.defaultPlayers(t) == 4, "el Twobert es de cuatro de fabrica");

        // Un importado de 180 cartas: antes se abria para ocho y reventaba.
        final List<PaperCard> all = cardsOf("MTGO Legacy Cube");
        final String small = saveCube("zz-180", "Cubo de 180", all.subList(0, 180));
        final CustomLimited s = cube(small);
        check(CubeOptions.defaultPlayers(s) == 4 && CubeOptions.maxPlayers(s) == 4,
                "un importado de 180 cartas es de cuatro (" + CubeOptions.defaultPlayers(s) + ")");
        final NeoDraft five = NeoDraft.startCube(twobert, new CubeOptions(false, 2, false));
        check(five != null && five.packs() == 5 && draft(five, false).getHumanDeck() != null && five.round() == 5,
                "y reparte cinco sobres, que es lo que dice la pantalla");
        check(CubeOptions.defaultPlayers(cube("MTGO Legacy Cube")) == 8, "un cubo grande sigue siendo de ocho");

        for (final int players : new int[] {0, 2, 3, 4, 8}) {
            final NeoDraft d = NeoDraft.startCube(small, new CubeOptions(false, players, false));
            if (d == null) {
                check(false, "mesa de " + players + ": no arranca");
                continue;
            }
            final int seats = d.seats().size();
            final DeckGroup g = draft(d, false);
            final int expected = players == 0 || players > 4 ? 4 : players;
            final int mine = total(g.getHumanDeck());
            check(g.getAiDecks().size() == expected - 1 && seats == expected - 1 && mine == 45,
                    "pedida de " + players + ": " + g.getAiDecks().size() + " rivales con asiento y " + mine
                            + " cartas tuyas");
            final DraftRun run = DraftRun.of(NAME);
            int games = 0;
            while (!run.isOver() && games < 20) {
                if (run.nextOpponents().size() != 1 || DraftSeats.neighborsLine(seats).isEmpty()) {
                    break;
                }
                run.record(true);
                games++;
            }
            check(games == expected - 1 && run.isCompleted(), "  la tanda son " + games + " partidas y se completa");
            for (int i = 0; i < seats; i++) {
                DraftSeats.whereSits(i, seats);
            }
        }
        // Y un Commander Draft de cuatro.
        final NeoDraft cmd = NeoDraft.startCube("Legendary Cube", new CubeOptions(true, 4, false));
        final DeckGroup cg = cmd == null ? null : draft(cmd, false);
        check(cg != null && cg.getAiDecks().size() == 3 && CommanderDraft.is(cg.getHumanDeck())
                && !NoBasicsDeck.is(cg.getHumanDeck()), "un Commander Draft de cuatro tambien");
    }

    // ------------------------------------------------------------------
    //  Por montones
    // ------------------------------------------------------------------

    /**
     * Las cartas de un cubo de Commander de 960 hecho para repartirse asi: 96
     * comandantes, 48 del hueco raro, 112 de cada color (cuatro son tierras) y
     * 256 doradas, incoloras y otras tierras. 77 tierras fuera del hueco raro.
     */
    private static String commanderCubeCsv(final List<PaperCard> commanders, final List<PaperCard> rares) {
        final List<PaperCard> all = new ArrayList<>();
        final Set<String> seen = new HashSet<>();
        for (final PaperCard c : FModel.getMagicDb().getCommonCards().getUniqueCards()) {
            if (!c.getRules().getType().isBasicLand() && !c.getRules().isUnsupported() && seen.add(CubePiles.key(c.getName()))) {
                all.add(c);
            }
        }
        java.util.Collections.shuffle(all, new java.util.Random(11));
        final int[] spells = {108, 108, 108, 108, 108, 199};
        final int[] lands = {4, 4, 4, 4, 4, 57};
        final StringBuilder csv = new StringBuilder("\ufeffname,CMC,Type,Set,board,maybeboard,tags,Notes\r\n");
        for (final PaperCard c : all) {
            final int color = CubePiles.colorOf(c) < 0 ? 5 : CubePiles.colorOf(c);
            final boolean land = NoBasicsDeck.isLand(c);
            final String tags;
            if (!land && c.getRules().canBeCommander() && commanders.size() < 96) {
                commanders.add(c);
                tags = "Bulk Legend;commander";
            } else if (!land && !c.getRules().canBeCommander() && rares.size() < 48) {
                rares.add(c);
                tags = "Rare Slot";
            } else if ((land ? lands : spells)[color] > 0) {
                (land ? lands : spells)[color]--;
                tags = "Bulk Removal";
            } else {
                continue;
            }
            csv.append('"').append(c.getName().replace("\"", "\"\"")).append("\",\"3\",\"x\",\"").append(c.getEdition())
                    .append("\",\"mainboard\",\"false\",\"").append(tags).append("\",\"dice \"\"hola\"\", y\nsigue\"\r\n");
        }
        // Lo que no es del cubo, y lo que Forge no tiene.
        csv.append("\"Black Lotus\",\"0\",\"x\",\"LEA\",\"maybeboard\",\"true\",\"Rare Slot\",\"\"\r\n");
        csv.append("\"Esta carta no existe\",\"0\",\"x\",\"\",\"mainboard\",\"false\",\"Commander\",\"\"\r\n");
        return csv.toString();
    }

    private static CubeCobra.Imported importCsv(final String csv) {
        File dir = null;
        try {
            dir = java.nio.file.Files.createTempDirectory("neo-cubecsv").toFile();
            final File f = new File(dir, "Mi cubo (960).csv");
            java.nio.file.Files.write(f.toPath(), csv.getBytes(StandardCharsets.UTF_8));
            final CubeCobra.Imported out = CubeCobra.importFile(f);
            f.delete();
            return out;
        } catch (final java.io.IOException e) {
            check(false, "importar el CSV: " + e);
            return null;
        } finally {
            if (dir != null) {
                dir.delete();
            }
        }
    }

    private static int[] colorsIn(final List<PaperCard> pack) {
        final int[] n = new int[6];
        for (final PaperCard c : pack) {
            n[CubePiles.colorOf(c) < 0 ? 5 : CubePiles.colorOf(c)]++;
        }
        return n;
    }

    /** De ese sobre: lo que lleva de esa lista. */
    private static int from(final List<PaperCard> pack, final Set<String> names) {
        int n = 0;
        for (final PaperCard c : pack) {
            n += names.contains(c.getName()) ? 1 : 0;
        }
        return n;
    }

    private static Set<String> names(final List<PaperCard> cards) {
        final Set<String> out = new HashSet<>();
        for (final PaperCard c : cards) {
            out.add(c.getName());
        }
        return out;
    }

    private static void checkPiles() {
        final List<PaperCard> commanders = new ArrayList<>();
        final List<PaperCard> rares = new ArrayList<>();
        final String csv = commanderCubeCsv(commanders, rares);
        final CubeCobra.Imported in = importCsv(csv);
        if (in == null) {
            return;
        }
        // Dos caras y aventuras, con los dos nombres; y dos copias de una carta.
        final CubeCobra.Imported faces = importCsv("name,Set,tags\nBrazen Borrower // Petty Theft,ELD,Rare Slot\n"
                + "Delver of Secrets // Insectile Aberration,ISD,\nFire // Ice,,\nAzorius Guildgate,,\nAzorius Guildgate,,\n");
        check(faces != null && faces.missing.isEmpty() && cube(faces.name).getCardPool().countAll() == 5,
                "las cartas de dos nombres se encuentran, y las repetidas se quedan");
        importCsv(csv);
        final CustomLimited c = cube(in.name);
        check(c != null && c.getCardPool().countAll() == 960 && in.missing.equals(List.of("Esta carta no existe")),
                "el CSV se importa: " + (c == null ? 0 : c.getCardPool().countAll())
                        + " cartas, sin el maybeboard, y dice la que Forge no tiene " + in.missing);
        final CubePiles piles = CubePiles.of(c);
        check(piles != null && piles.tagged && piles.packSize == 20 && piles.packs == 3 && piles.picks == 2
                        && piles.mixedPerPack() == 7 && piles.sheets() == 48 && piles.maxPlayers() == 8,
                "la receta sale de las etiquetas: 48 sobres de 20, 2 comandantes + 1 rara + 2 de cada color + 7");
        if (piles == null) {
            return;
        }
        final Set<String> cmd = names(commanders);
        final Set<String> rare = names(rares);

        // El cubo entero: cada carta una vez, y cada sobre con lo suyo.
        boolean exact = true;
        boolean shape = true;
        int noLand = 0;
        int plainMissing = 0;
        final int rounds = 50;
        final java.util.Random rnd = new java.util.Random(3);
        for (int i = 0; i < rounds; i++) {
            final Map<PaperCard, Integer> dealt = new HashMap<>();
            for (final List<PaperCard> pack : piles.deal(48, rnd)) {
                final List<PaperCard> bulk = new ArrayList<>();
                int lands = 0;
                for (final PaperCard card : pack) {
                    dealt.merge(card, 1, Integer::sum);
                    lands += NoBasicsDeck.isLand(card) ? 1 : 0;
                    if (!cmd.contains(card.getName()) && !rare.contains(card.getName())) {
                        bulk.add(card);
                    }
                }
                final int[] n = colorsIn(bulk);
                shape &= pack.size() == 20 && from(pack, cmd) == 2 && from(pack, rare) == 1;
                for (int k = 0; k < 5; k++) {
                    shape &= n[k] >= 2;
                }
                noLand += lands == 0 ? 1 : 0;
            }
            exact &= dealt.equals(count(c.getCardPool()));
            final List<PaperCard> flat = new ArrayList<>(c.getCardPool().toFlatList());
            java.util.Collections.shuffle(flat, rnd);
            for (int p = 0; p < 48; p++) {
                final int[] n = colorsIn(flat.subList(p * 20, p * 20 + 20));
                plainMissing += n[0] * n[1] * n[2] * n[3] * n[4] == 0 ? 1 : 0;
            }
        }
        check(exact, "los 48 sobres gastan el cubo entero, cada carta una vez");
        check(shape, "y todos llevan 2 comandantes, 1 rara y dos o mas de cada color");
        System.out.printf(Locale.ROOT, "    sobres sin tierra: %.0f%%; sin algun color, barajando todo junto: %.0f%%%n",
                noLand * 100.0 / (48 * rounds), plainMissing * 100.0 / (48 * rounds));

        // Un draft de verdad, de cuatro y de dos en dos.
        final CubeOptions options = new CubeOptions(true, 4, false, true);
        final NeoDraft d = DraftSeason.startDraft(DraftSeason.specOfCube(in.name, options));
        boolean fresh = d != null && d.packs() == 3 && d.seats().size() == 3;
        boolean twice = true;
        int before = 0;
        int guard = 0;
        while (d != null && !d.isDone() && guard++ < 100) {
            final List<PaperCard> pack = d.currentCards();
            if (d.pickNumber() == 1) {
                fresh &= pack.size() == 20 && from(pack, cmd) == 2 && from(pack, rare) == 1;
            }
            // La segunda de cada par sale del mismo sobre: es el de antes con una menos.
            twice &= guard % 2 == 1 || pack.size() == before - 1;
            before = pack.size();
            d.pick(pack.get(0));
        }
        check(fresh && twice && guard == 60 && d != null && d.picked().size() == 60,
                "draft de cuatro: tres sobres de 20, de dos en dos, 60 cartas (" + guard + " picks)");
        if (d != null) {
            forget();
            final DeckGroup g = d.save(NAME);
            final Map<PaperCard, Integer> used = new HashMap<>(count(d.picked().isEmpty() ? new forge.deck.CardPool()
                    : g.getHumanDeck().get(DeckSection.Sideboard)));
            boolean legal = CommanderDraft.is(g.getHumanDeck()) && g.getAiDecks().size() == 3;
            for (final Deck deck : g.getAiDecks()) {
                legal &= deck.has(DeckSection.Commander) && deck.get(DeckSection.Commander).countAll() >= 1
                        && deck.getMain().countAll() + deck.get(DeckSection.Commander).countAll() >= 60;
            }
            for (final forge.deck.CardPool pool : d.rivalPools()) {
                for (final Map.Entry<PaperCard, Integer> e : pool) {
                    used.merge(e.getKey(), e.getValue(), Integer::sum);
                }
            }
            int total = 0;
            boolean single = true;
            for (final int n : used.values()) {
                total += n;
                single &= n == 1;
            }
            check(legal && single && total == 240, "los rivales llevan su comandante y entre todos hay " + total
                    + " cartas, ninguna repetida");
        }

        // Sin pedirlo, el mismo cubo se abre como siempre.
        final NeoDraft plain = NeoDraft.startCube(in.name);
        check(plain != null && plain.currentCards().size() == 15 && plain.packs() == 3 && plain.seats().size() == 7
                && CubeOptions.DEFAULT.playersFor(c) == 8, "sin pedirlo, el mismo cubo son tres sobres de 15 para ocho, como siempre");

        // La receta se retoca a mano y volver a importar no la pisa.
        final File recipe = CubePiles.fileFor(CubeCobra.fileOf(c));
        final List<String> lines = new ArrayList<>(forge.util.FileUtil.readFile(recipe));
        java.util.Collections.replaceAll(lines, "Packs=3", "Packs=6");
        java.util.Collections.replaceAll(lines, "PackSize=20", "PackSize=10");
        java.util.Collections.replaceAll(lines, "PerColor=2", "PerColor=1");
        java.util.Collections.replaceAll(lines, "Commander=2", "Commander=1");
        forge.util.FileUtil.writeFile(recipe, lines);
        importCsv(csv);
        final CubePiles ten = CubePiles.of(cube(in.name));
        final NeoDraft small = NeoDraft.startCube(in.name, new CubeOptions(true, 0, false, true));
        check(ten != null && ten.packs == 6 && ten.packSize == 10 && ten.mixedPerPack() == 3 && ten.sheets() == 48
                        && small != null && small.packs() == 6 && small.currentCards().size() == 10,
                "retocada a sobres de 10 (1 + 1 + 1 de cada color + 3), volver a importar la respeta");
        java.util.Collections.replaceAll(lines, "PackSize=10", "PackSize=4");
        forge.util.FileUtil.writeFile(recipe, lines);
        final CubePiles broken = CubePiles.of(cube(in.name));
        check(broken != null && !broken.tagged && broken.packSize == 15,
                "una receta que no cuadra no revienta: se reparte por colores");
        check(CubeCobra.delete(cube(in.name)) && !recipe.exists(), "quitar el cubo se lleva su receta");

        // Un cubo cualquiera, sin etiquetas: por colores, y con sus numeros.
        final CubePiles legacy = CubePiles.of(cube("MTGO Legacy Cube"));
        boolean even = legacy != null && !legacy.tagged && legacy.packs == 3 && legacy.packSize == 15 && legacy.picks == 1;
        for (final List<PaperCard> pack : legacy == null ? List.<List<PaperCard>>of() : legacy.deal(24, rnd)) {
            final int[] n = colorsIn(pack);
            even &= pack.size() == 15 && Math.min(Math.min(Math.min(n[0], n[1]), Math.min(n[2], n[3])), n[4]) >= 2;
        }
        check(even, "un cubo de Forge sin etiquetas tambien: dos de cada color por sobre");
        int able = 0;
        int all = 0;
        for (final CustomLimited any : NeoDraft.cubes()) {
            final CubePiles p = CubePiles.of(any);
            all++;
            able += p == null ? 0 : 1;
            final NeoDraft open = p == null ? null : NeoDraft.startCube(any.getName(), new CubeOptions(false, 0, false, true));
            if (p != null && (open == null || open.currentCards().size() != p.packSize)) {
                check(false, any.getName() + " no se abre por montones");
            }
        }
        check(able > all / 2, able + " de los " + all + " cubos de Forge se pueden repartir asi, y todos esos se abren");
    }

    // ------------------------------------------------------------------
    //  Comandantes con reglas de la casa
    // ------------------------------------------------------------------

    private static PaperCard card(final String name) {
        return FModel.getMagicDb().getCommonCards().getCard(name);
    }

    private static boolean pair(final HouseCommanders house, final String a, final String b) {
        final forge.card.CardRules x = house.dress(card(a)).getRules();
        final forge.card.CardRules y = house.dress(card(b)).getRules();
        return x.canBePartnerCommanders(y) && y.canBePartnerCommanders(x);
    }

    private static void checkHouse() {
        // Un cubo con unas cuantas etiquetadas que no son legendarias, criaturas o no.
        final String csv = commanderCubeCsv(new ArrayList<>(), new ArrayList<>());
        final StringBuilder more = new StringBuilder();
        final List<String> extra = List.of("Grizzly Bears", "Hill Giant", "Gray Ogre", "Craw Wurm", "Dune-Brood Nephilim",
                "Sol Ring");
        for (final String line : csv.split("(?<=\r\n)")) {
            boolean keep = true;
            for (final String name : extra) {
                keep &= !line.startsWith("\"" + name + "\"");
            }
            more.append(keep ? line : "");
        }
        for (final String name : extra) {
            more.append('"').append(name).append("\",\"3\",\"x\",\"\",\"mainboard\",\"false\",\"Commander\",\"\"\r\n");
        }
        final CubeCobra.Imported in = importCsv(more.toString());
        if (in == null) {
            return;
        }
        final CubeOptions all = new CubeOptions(true, 4, false, true).withHouse(true, true, true);
        final PaperCard bears = card("Grizzly Bears");
        final PaperCard nephilim = card("Dune-Brood Nephilim");
        final HouseCommanders house = HouseCommanders.forDraft(cube(in.name), all);
        check(house.dress(bears).getRules().canBeCommander() && house.dress(nephilim).getRules().canBeCommander()
                        && house.dress(nephilim).getRules().getColorIdentity().countColors() == 4
                        && house.dress(card("Sol Ring")).getRules().getType().isLegendary()
                        && !house.dress(card("Sol Ring")).getRules().canBeCommander()
                        && !house.dress(card("Llanowar Elves")).getRules().getType().isLegendary(),
                "toda carta con la etiqueta Commander es legendaria, y ninguna otra");
        check(!bears.getRules().canBeCommander() && !nephilim.getRules().getType().isLegendary()
                        && card("Dune-Brood Nephilim").getRules() == nephilim.getRules(),
                "las cartas de la base de datos no cambian");
        check(pair(house, "Isamaru, Hound of Konda", "Krenko, Mob Boss")
                        && pair(house, "Isamaru, Hound of Konda", "Tymna the Weaver")
                        && pair(house, "Pir, Imaginative Rascal", "Tymna the Weaver")
                        && pair(house, "Wilson, Refined Grizzly", "Tymna the Weaver")
                        && pair(house, "Tymna the Weaver", "Raised by Giants")
                        && pair(house, "Krenko, Mob Boss", "Raised by Giants")
                        && pair(house, "Grizzly Bears", "Krenko, Mob Boss"),
                "con las tres, los de un color y todos los companeros se juntan entre si y con un Background");
        check(!pair(house, "Raised by Giants", "Criminal Past") && !pair(house, "Niv-Mizzet, Parun", "Krenko, Mob Boss")
                        && !pair(house, "Niv-Mizzet, Parun", "Raised by Giants")
                        && !pair(house, "Dune-Brood Nephilim", "Krenko, Mob Boss"),
                "pero no dos Backgrounds, ni una de varios colores que no tenga companero");

        // Cada una sola hace solo lo suyo.
        final CubeOptions plain = new CubeOptions(true, 4, false, true);
        final HouseCommanders legends = HouseCommanders.forDraft(cube(in.name), plain.withHouse(true, false, false));
        final HouseCommanders mono = HouseCommanders.forDraft(cube(in.name), plain.withHouse(false, true, false));
        final HouseCommanders one = HouseCommanders.forDraft(cube(in.name), plain.withHouse(false, false, true));
        check(HouseCommanders.forDraft(cube(in.name), plain) == null
                        && legends.dress(bears).getRules().canBeCommander()
                        && !pair(legends, "Isamaru, Hound of Konda", "Krenko, Mob Boss")
                        && !pair(legends, "Pir, Imaginative Rascal", "Tymna the Weaver"),
                "solo las legendarias: nadie gana companero");
        check(mono.dress(bears) == bears && pair(mono, "Isamaru, Hound of Konda", "Krenko, Mob Boss")
                        && pair(mono, "Isamaru, Hound of Konda", "Tymna the Weaver")
                        && !pair(mono, "Krenko, Mob Boss", "Raised by Giants"),
                "solo las de un color: se juntan con otra o con un Partner, y con un Background no");
        check(one.dress(bears) == bears && pair(one, "Pir, Imaginative Rascal", "Tymna the Weaver")
                        && pair(one, "Tymna the Weaver", "Raised by Giants")
                        && !pair(one, "Isamaru, Hound of Konda", "Krenko, Mob Boss")
                        && !pair(one, "Isamaru, Hound of Konda", "Raised by Giants"),
                "solo los companeros: se juntan los que ya lo tenian, y con un Background");

        // Un draft entero con las tres, y al disco.
        final NeoDraft d = DraftSeason.startDraft(DraftSeason.specOfCube(in.name, all));
        while (d != null && !d.isDone()) {
            PaperCard take = d.currentCards().get(0);
            for (final PaperCard c : d.currentCards()) {
                if (c.getRules().canBeCommander() && c.getRules().getColorIdentity().countColors() == 1
                        || extra.contains(c.getName())) {
                    take = c;
                    break;
                }
            }
            d.pick(take);
        }
        if (d == null) {
            check(false, "el draft con reglas de la casa no se abre");
            return;
        }
        forget();
        d.save(NAME);
        final DeckGroup g = FModel.getDecks().getDraft().get(NAME);
        boolean marked = HouseCommanders.of(g.getHumanDeck()) != null;
        boolean printed = true;
        int pairs = 0;
        String problem = null;
        final List<Deck> decks = new ArrayList<>(g.getAiDecks());
        decks.add(g.getHumanDeck());
        for (final Deck deck : decks) {
            marked &= HouseCommanders.of(deck) != null;
            for (final Map.Entry<PaperCard, Integer> e : deck.getAllCardsInASinglePool(true, true)) {
                final PaperCard real = FModel.getMagicDb().getCommonCards().getCard(e.getKey().getName());
                printed &= real == null || real.getRules() == e.getKey().getRules();
            }
            if (deck != g.getHumanDeck()) {
                pairs += deck.get(DeckSection.Commander).countAll() > 1 ? 1 : 0;
                problem = problem == null ? CommanderDraft.problem(deck) : problem;
            }
        }
        check(marked && printed, "los mazos llevan la marca y las cartas impresas");
        check(problem == null, "los mazos de los rivales son legales (" + problem + "), " + pairs + " con dos comandantes");

        // Tu mazo: a mano con dos de un color, y el que se monta solo.
        final Deck mine = g.getHumanDeck();
        final CardPool side = mine.getOrCreate(DeckSection.Sideboard);
        for (final String name : List.of("Grizzly Bears", "Isamaru, Hound of Konda", "Raised by Giants", "Niv-Mizzet, Parun")) {
            if (side.countByName(name) == 0) {
                side.add(card(name), 1);
            }
        }
        house.mark(mine);
        FModel.getDecks().getDraft().add(g);
        final DraftDeckContext context = new DraftDeckContext(DraftRun.of(NAME));
        final DeckEditor editor = DeckEditor.copyOf(context, DraftRun.of(NAME).getDeck());
        check(editor.canCommand(bears) && !editor.canCommand(card("Llanowar Elves")) && editor.setCommander(bears)
                        && editor.commanders().size() == 1 && !editor.canAddSecondCommander(card("Niv-Mizzet, Parun")),
                "en el editor, los osos etiquetados mandan");
        final boolean second = editor.setCommander(card("Isamaru, Hound of Konda"));
        check(second && editor.commanders().size() == 2, "y se les junta otra de un color " + editor.commanders());
        editor.autoBuildFromPool();
        editor.save();
        // Por el disco: la marca y las cartas tienen que volver.
        final Deck saved = forge.deck.io.DeckSerializer.fromSections(forge.util.FileSection.parseSections(
                List.of(String.join("\n", forge.deck.io.DeckSerializer.serializeDeck(DraftRun.of(NAME).getDeck())).split("\n"))));
        final String savedProblem = context.conformanceProblem(saved);
        check(saved.get(DeckSection.Commander).countAll() == 2 && savedProblem == null
                        && HouseCommanders.of(saved) != null, "Montar solo respeta la pareja y es legal ("
                        + saved.get(DeckSection.Commander).toFlatList() + ", " + savedProblem + ")");
        final Deck normal = new Deck(saved, "normal");
        normal.getTags().removeAll(List.of(HouseCommanders.LEGENDS, HouseCommanders.MONO, HouseCommanders.PARTNERS));
        check(CommanderDraft.problem(normal) != null, "sin la marca, ese mismo mazo no vale: " + CommanderDraft.problem(normal));

        // Y en cualquier zona: los que van en el mazo tambien son legendarios.
        final Deck library = new Deck(saved, "library");
        library.getMain().add(card("Grizzly Bears"), 1);
        boolean everywhere = true;
        for (final Map.Entry<PaperCard, Integer> e : HouseCommanders.forPlay(library).getMain()) {
            everywhere &= !e.getKey().getName().equals("Grizzly Bears") || e.getKey().getRules().getType().isLegendary();
        }
        check(everywhere && HouseCommanders.forPlay(library).getMain().countAll() == library.getMain().countAll(),
                "y son legendarios tambien en el mazo principal");

        // En la mesa, legendarios de verdad.
        final Set<String> legendary = java.util.Collections.synchronizedSet(new HashSet<>());
        forge.neo.match.NeoGame.setOnUiForTest(ui -> {
            final Thread spy = new Thread(() -> {
                for (int i = 0; i < 400 && legendary.size() < 2; i++) {
                    final forge.game.GameView gv = ui.getGameView();
                    if (gv != null && gv.getPlayers() != null) {
                        for (final forge.game.player.PlayerView p : gv.getPlayers()) {
                            if (p.getCommanders() != null) {
                                for (final forge.game.card.CardView c : p.getCommanders()) {
                                    if (c.getCurrentState().getType().isLegendary()) {
                                        legendary.add(c.getCurrentState().getName());
                                    }
                                }
                            }
                        }
                    }
                    try {
                        Thread.sleep(25);
                    } catch (final InterruptedException e) {
                        return;
                    }
                }
            }, "neo-housecheck-spy");
            spy.setDaemon(true);
            spy.start();
        });
        final forge.neo.match.NeoGame.Result r = forge.neo.match.NeoGame.play(saved, 1,
                forge.neo.match.NeoMatchUI.Mode.AUTO_PLAY, 120, false, null, null, true,
                forge.neo.match.NeoFormat.DRAFT, List.of(g.getAiDecks().get(0)), 1, CommanderDraft.seating());
        forge.neo.match.NeoGame.setOnUiForTest(null);
        check(r != null && r.turns > 0 && legendary.contains("Grizzly Bears"),
                "y en la partida son legendarios " + legendary + " (" + (r == null ? "-" : r.turns + " turnos") + ")");
        check(CubeCobra.delete(cube(in.name)), "y el cubo de prueba se quita");
    }

    // ------------------------------------------------------------------
    //  Sin basicas gratis
    // ------------------------------------------------------------------

    /** Un cubo desierto: 360 cartas, {@code landShare} de ellas tierras de colores, con {@code basics} basicas. */
    private static List<PaperCard> desert(final double landShare, final int basics) {
        final List<PaperCard> spells = new ArrayList<>();
        for (final PaperCard c : cardsOf("MTGO Legacy Cube")) {
            if (!NoBasicsDeck.isLand(c)) {
                spells.add(c);
            }
        }
        java.util.Collections.shuffle(spells, new java.util.Random(7));
        final Set<String> seen = new HashSet<>();
        final List<PaperCard> lands = new ArrayList<>();
        for (final PaperCard c : FModel.getMagicDb().getCommonCards().getUniqueCards()) {
            if (NoBasicsDeck.isLand(c) && !c.getRules().getType().isBasicLand()
                    && Integer.bitCount(NoBasicsDeck.produces(c)) == 2 && seen.add(c.getName())) {
                lands.add(c);
            }
        }
        java.util.Collections.shuffle(lands, new java.util.Random(7));
        final int count = (int) Math.round(360 * landShare);
        final List<PaperCard> out = new ArrayList<>(lands.subList(0, count - basics));
        for (int i = 0; i < basics; i++) {
            out.add(FModel.getMagicDb().getCommonCards().getCard(forge.card.MagicColor.Constant.BASIC_LANDS.get(i % 5)));
        }
        out.addAll(spells.subList(0, 360 - out.size()));
        return out;
    }

    private static void stats(final int drafts) {
        for (final double share : new double[] {0.45, 0.40, 0.33}) {
            final String name = saveCube("zz-desierto", "Cubo desierto", desert(share, 40));
            final Map<PaperCard, Integer> cube = count(cube(name).getCardPool());
            int poor = 0;
            int decks = 0;
            int unpaid = 0;
            for (int i = 0; i < drafts; i++) {
                final DeckGroup g = draft(NeoDraft.startCube(name, new CubeOptions(false, 8, true)), true);
                for (final Deck deck : g.getAiDecks()) {
                    final int off = unpaid(deck);
                    decks++;
                    unpaid += off;
                    poor += off > 3 || landsIn(deck) < 14 ? 1 : 0;
                }
            }
            System.out.printf(Locale.ROOT, "  ESTADISTICA %.0f%% tierras: %d mazos, %d flojos, %.2f cartas impagables por mazo%n",
                    share * 100, decks, poor, unpaid / (double) decks);
        }
    }

    private static int landsIn(final Deck deck) {
        int n = 0;
        for (final PaperCard c : deck.getMain().toFlatList()) {
            n += NoBasicsDeck.isLand(c) ? 1 : 0;
        }
        return n;
    }

    /** Cuantas fuentes hay de cada color. */
    private static int[] sourcesOf(final Deck deck) {
        final int[] sources = new int[5];
        for (final PaperCard c : deck.getMain().toFlatList()) {
            final int p = NoBasicsDeck.isLand(c) ? NoBasicsDeck.produces(c) : 0;
            for (int k = 0; k < 5; k++) {
                sources[k] += p >> k & 1;
            }
        }
        return sources;
    }

    /** Cuantas cartas piden un color con menos de cinco fuentes. Una hibrida se paga con cualquiera. */
    private static int unpaid(final Deck deck) {
        final int[] sources = sourcesOf(deck);
        int n = 0;
        for (final PaperCard c : deck.getMain().toFlatList()) {
            if (NoBasicsDeck.isLand(c)) {
                continue;
            }
            boolean ok = true;
            for (final forge.card.mana.ManaCostShard s : c.getRules().getManaCost()) {
                final int m = s.getColorMask() & 31;
                boolean any = m == 0;
                for (int k = 0; k < 5; k++) {
                    any |= (m >> k & 1) != 0 && sources[k] >= 5;
                }
                ok &= any;
            }
            n += ok ? 0 : 1;
        }
        return n;
    }

    private static void checkNoBasics() {
        final String name = saveCube("zz-desierto", "Cubo desierto", desert(0.40, 40));
        final CustomLimited c = cube(name);
        check(c != null && c.getCardPool().countAll() == 360 && CubeOptions.landPercent(c) == 40,
                "el cubo conserva las basicas repetidas (" + (c == null ? 0 : c.getCardPool().countAll()) + " cartas, "
                        + CubeOptions.landPercent(c) + "% tierras)");
        for (final int players : new int[] {8, 4, 2}) {
            final NeoDraft d = NeoDraft.startCube(name, new CubeOptions(false, players, true));
            if (d == null) {
                check(false, "sin basicas, mesa de " + players + ": no arranca");
                continue;
            }
            final DeckGroup g = draft(d, true);
            final Map<PaperCard, Integer> cube = count(c.getCardPool());
            rivals(g, cube, players);
            if (players == 8) {
                editor();
                play();
            }
        }
        final NeoDraft both = NeoDraft.startCube(name, new CubeOptions(false, 4, true, true));
        check(both != null && both.noBasics() && draft(both, true).getAiDecks().size() == 3,
                "sin basicas y por montones a la vez");
        // Con pocas tierras no hay milagros, pero no puede reventar ni regalar basicas.
        final String dry = saveCube("zz-seco", "Cubo seco", desert(0.10, 0));
        final NeoDraft d = NeoDraft.startCube(dry, new CubeOptions(false, 0, true));
        final DeckGroup g = d == null ? null : draft(d, true);
        boolean sane = g != null;
        for (final Deck deck : g == null ? List.<Deck>of() : g.getAiDecks()) {
            sane &= deck.getMain().countAll() == 40 && basics(deck) == 0;
        }
        check(sane, "con un cubo de un 10% de tierras los rivales llevan 40 cartas y ninguna basica regalada");
    }

    private static Map<PaperCard, Integer> count(final Iterable<Map.Entry<PaperCard, Integer>> pool) {
        final Map<PaperCard, Integer> out = new HashMap<>();
        for (final Map.Entry<PaperCard, Integer> e : pool) {
            out.merge(e.getKey(), e.getValue(), Integer::sum);
        }
        return out;
    }

    private static int basics(final Deck deck) {
        int n = 0;
        for (final Map.Entry<PaperCard, Integer> e : deck.getMain()) {
            n += DeckEditor.isFreeBasic(e.getKey()) ? e.getValue() : 0;
        }
        return n;
    }

    /** Cada mazo rival: 40 cartas, todas del cubo, y con tierras para lanzarlas. */
    private static void rivals(final DeckGroup g, final Map<PaperCard, Integer> cube, final int players) {
        int i = 0;
        int poor = 0;
        int off = 0;
        for (final Deck deck : g.getAiDecks()) {
            i++;
            final int lands = landsIn(deck);
            final int[] sources = sourcesOf(deck);
            final int spells = deck.getMain().countAll() - lands;
            final int payable = spells - unpaid(deck);
            boolean fromCube = true;
            for (final Map.Entry<PaperCard, Integer> e : deck.getMain()) {
                fromCube &= cube.getOrDefault(e.getKey(), 0) >= e.getValue();
            }
            // Se roban 45 cartas para un mazo de 40: casi todo se juega, y alguna
            // no se paga nunca (a ti te pasa igual). Lo que no vale es un mazo
            // sin tierras o con media mano muerta.
            final boolean good = lands >= 13 && payable >= 12;
            poor += good ? 0 : 1;
            off += spells - payable;
            System.out.printf(Locale.ROOT, "    rival %d: %d cartas, %d tierras, fuentes %s, %d de %d se pagan%s%n",
                    i, deck.getMain().countAll(), lands, java.util.Arrays.toString(sources), payable, spells,
                    good ? "" : "   <- flojo");
            if (deck.getMain().countAll() != 40 || total(deck) != 45 || !fromCube) {
                check(false, "rival " + i + ": mazo o pool que no cuadra (" + deck.getMain().countAll() + "/"
                        + total(deck) + ")");
            }
        }
        check(poor == 0 && (players < 8 || off <= 5 * i), "mesa de " + players
                + " sin basicas: todos los rivales pueden jugar su mazo (" + off + " cartas impagables entre "
                + i + " mazos)");
    }

    /** El editor: no ofrece basicas, las tuyas salen y vuelven al pool, y "Montar solo" no las regala. */
    private static void editor() {
        final DraftRun run = DraftRun.of(NAME);
        final Deck deck = run.getDeck();
        check(NoBasicsDeck.is(deck), "el evento lleva la marca");
        final DraftDeckContext context = new DraftDeckContext(run);
        final DeckEditor editor = DeckEditor.copyOf(context, deck);
        boolean free = false;
        PaperCard forest = null;
        for (final PaperCard c : context.pool()) {
            free |= context.owned(c) == Integer.MAX_VALUE;
            if (DeckEditor.isFreeBasic(c)) {
                forest = c;
            }
        }
        check(!free, "el editor no ofrece ninguna carta sin limite");
        final int before = total(editor.getDeck());
        if (forest != null) {
            final int owned = context.owned(forest);
            editor.add(forest, 60);
            final int in = editor.getDeck().getMain().count(forest);
            editor.remove(forest, 60);
            check(in <= owned && editor.getDeck().getMain().count(forest) == 0 && total(editor.getDeck()) == before,
                    "una basica drafteada sale del pool y vuelve (" + in + " de " + owned + ")");
        } else {
            System.out.println("    (no ha salido ninguna basica en tu pool)");
        }
        editor.autoBuildFromPool();
        editor.save();
        final Deck saved = DraftRun.of(NAME).getDeck();
        final Map<PaperCard, Integer> mine = count(saved.getMain());
        check(saved.getMain().countAll() == 40 && total(saved) == before && NoBasicsDeck.is(saved),
                "Montar solo: 40 cartas, " + total(saved) + " en total y la marca sigue (" + mine.size() + " distintas)");
        check(context.conformanceProblem(saved) == null, "y el mazo es legal");
    }

    private static void play() {
        final DraftRun run = DraftRun.of(NAME);
        final int games = Integer.getInteger("neo.cubecheck.games", 3);
        int done = 0;
        for (int i = 0; i < games; i++) {
            final List<Deck> rivals = run.opponents();
            try {
                final forge.neo.match.NeoGame.Result r = forge.neo.match.NeoGame.play(run.getDeck(), 1,
                        forge.neo.match.NeoMatchUI.Mode.AUTO_PLAY, 240, false, null, null, true,
                        forge.neo.match.NeoFormat.DRAFT, List.of(rivals.get(i % rivals.size())), 1);
                done += r != null && r.completed && r.turns > 0 ? 1 : 0;
                System.out.println("    partida " + (i + 1) + ": " + (r == null ? "REVENTADA"
                        : r.turns + " turnos, gana " + r.winner));
            } catch (final Exception e) {
                System.out.println("    partida " + (i + 1) + ": " + e);
            }
        }
        check(done == games, "las partidas se juegan (" + done + " de " + games + ")");
    }
}
