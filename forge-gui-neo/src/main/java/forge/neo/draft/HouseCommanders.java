package forge.neo.draft;

import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import forge.card.CardRules;
import forge.card.CardSplitType;
import forge.card.CardType;
import forge.card.ICardFace;
import forge.deck.CardPool;
import forge.deck.Deck;
import forge.deck.DeckSection;
import forge.item.PaperCard;
import forge.util.FileUtil;

/**
 * <b>Reglas de la casa de un cubo de Commander</b> ({@link CubeOptions#houseRules}):
 * <ul>
 *   <li>Unas criaturas que no son legendarias <b>lo son</b>, en cualquier zona: las
 *       de {@code neo/cubes/legendary.txt}, que de fabrica son los cinco Nephilim.</li>
 *   <li>Toda legendaria de <b>un color</b> tiene companero.</li>
 *   <li>Todas las formas de companero son la misma (Partner, "Partner with",
 *       "Friends forever", "Choose a Background"...): dos cualesquiera se juntan, y
 *       una cualquiera lleva un Background. Dos Backgrounds no.</li>
 * </ul>
 *
 * <p><b>Como, sin tocar el motor.</b> El motor lo decide todo mirando las reglas de
 * la carta ({@code CardRules.canBeCommander}, {@code canBePartnerCommanders}). Aqui
 * se hace otra {@code PaperCard} igual con unas reglas que dicen lo de la casa
 * ({@link #dress}), y es la que ve el motor en los sobres, al comprobar el mazo y
 * en la partida. Las cartas de la base de datos no cambian nunca (los demas mazos
 * siguen igual), y en el disco se guarda la de siempre: lo que queda es la marca.
 *
 * <p>Java sencillo, como {@link CubeOptions}: lo carga Android.
 */
public final class HouseCommanders {

    /** La marca del mazo. Sin comas: es el separador de {@code Tags=}. */
    public static final String TAG = "neo-house-commanders";

    /** Otra marca por cada criatura suya que se juega como legendaria: la lista puede cambiar luego. */
    private static final String LEGEND_TAG = "neo-house-legend:";

    /** La lista de fabrica. */
    private static final List<String> NEPHILIM = Arrays.asList("Dune-Brood Nephilim", "Glint-Eye Nephilim",
            "Ink-Treader Nephilim", "Witch-Maw Nephilim", "Yore-Tiller Nephilim");

    private final Set<String> legends = new HashSet<>();
    /** Impresa → con las reglas de la casa. La misma, si no le cambia nada. */
    private final Map<PaperCard, PaperCard> dressed = new HashMap<>();
    private final Map<PaperCard, PaperCard> printed = new HashMap<>();

    private HouseCommanders() {
    }

    /** Las de un draft nuevo, con la lista de criaturas del jugador. */
    static HouseCommanders forDraft() {
        final HouseCommanders out = new HouseCommanders();
        final File file = listFile();
        if (!file.exists()) {
            final List<String> lines = new ArrayList<>();
            lines.add("# Creatures that are legendary in cubes drafted with house rules. One card name per line.");
            lines.addAll(NEPHILIM);
            FileUtil.writeFile(file, lines);
        }
        for (final String line : file.exists() ? FileUtil.readFile(file) : NEPHILIM) {
            final String name = line.trim();
            if (!name.isEmpty() && !name.startsWith("#")) {
                out.legends.add(name);
            }
        }
        return out;
    }

    static File listFile() {
        return new File(CubeCobra.folder(), "legendary.txt");
    }

    /** Las de ese mazo, o {@code null} si se juega con las reglas de siempre. */
    public static HouseCommanders of(final Deck deck) {
        if (deck == null || !deck.getTags().contains(TAG)) {
            return null;
        }
        final HouseCommanders out = new HouseCommanders();
        for (final String tag : deck.getTags()) {
            if (tag.startsWith(LEGEND_TAG)) {
                out.legends.add(tag.substring(LEGEND_TAG.length()).replace("%2C", ","));
            }
        }
        return out;
    }

    // ------------------------------------------------------------------
    //  Las cartas
    // ------------------------------------------------------------------

    /** La carta con las reglas de la casa. La misma si no le toca nada. */
    public synchronized PaperCard dress(final PaperCard card) {
        if (card == null || card.getRules() == null) {
            return card;
        }
        PaperCard out = dressed.get(card);
        if (out == null) {
            out = make(card);
            dressed.put(card, out);
            // Son iguales para equals (nombre, edicion y numero): la primera es la buena.
            printed.put(card, card);
        }
        return out;
    }

    public List<PaperCard> dress(final Collection<PaperCard> cards) {
        final List<PaperCard> out = new ArrayList<>(cards.size());
        for (final PaperCard c : cards) {
            out.add(dress(c));
        }
        return out;
    }

    private PaperCard make(final PaperCard card) {
        final CardRules rules = card.getRules();
        // Las que se combinan se leen de otra manera; no hay comandantes ahi.
        if (rules.getSplitType() == CardSplitType.Specialize || rules.getSplitType() == CardSplitType.Meld) {
            return card;
        }
        final boolean legend = !rules.getType().isLegendary() && rules.getType().isCreature()
                && legends.contains(rules.getName());
        final boolean pairs = !rules.canBeBackground() && (legend || rules.canBeCommander())
                && (rules.canBePartnerCommander() || rules.getColorIdentity().countColors() == 1);
        if (!legend && !pairs) {
            return card;
        }
        final CardRules house = new CardRules(
                new ICardFace[] {face(rules.getMainPart(), legend, pairs), rules.getOtherPart()},
                rules.getSplitType(), rules.getAiHints());
        if (rules.isCustom()) {
            house.setCustom();
        }
        return new PaperCard(house, card.getEdition(), card.getRarity(), card.getArtIndex(), card.isFoil(),
                card.getCollectorNumber(), card.getArtist(), card.getFunctionalVariant());
    }

    /** La misma cara, cambiando solo lo que contesta a su tipo y a sus palabras clave. */
    private static ICardFace face(final ICardFace base, final boolean legend, final boolean pairs) {
        final CardType type = new CardType(base.getType());
        if (legend) {
            type.add("Legendary");
        }
        final List<String> keywords = new ArrayList<>();
        if (base.getKeywords() != null) {
            for (final String k : base.getKeywords()) {
                keywords.add(k);
            }
        }
        if (pairs) {
            for (final String k : new String[] {"Partner", "Choose a Background"}) {
                if (!keywords.contains(k)) {
                    keywords.add(k);
                }
            }
        }
        return (ICardFace) Proxy.newProxyInstance(ICardFace.class.getClassLoader(), new Class<?>[] {ICardFace.class},
                (proxy, method, args) -> {
                    if ("getType".equals(method.getName())) {
                        return type;
                    }
                    if ("getKeywords".equals(method.getName())) {
                        return keywords;
                    }
                    try {
                        final Object out = method.invoke(base, args);
                        return "getFunctionalVariant".equals(method.getName()) && out != null
                                ? face((ICardFace) out, legend, pairs) : out;
                    } catch (final InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
    }

    // ------------------------------------------------------------------
    //  Los mazos
    // ------------------------------------------------------------------

    /** El mazo como se comprueba y se juega: otro con las cartas de la casa. El mismo si no lleva la marca. */
    public static Deck forPlay(final Deck deck) {
        final HouseCommanders house = of(deck);
        if (house == null) {
            return deck;
        }
        final Deck out = new Deck(deck, deck.getName());
        house.swap(out, true);
        return out;
    }

    /** Deja en el mazo las cartas impresas: las vestidas son solo para el motor. */
    void undress(final Deck deck) {
        swap(deck, false);
    }

    private synchronized void swap(final Deck deck, final boolean dress) {
        for (final DeckSection section : DeckSection.values()) {
            if (!deck.has(section)) {
                continue;
            }
            final CardPool pool = deck.get(section);
            final List<Map.Entry<PaperCard, Integer>> all = new ArrayList<>();
            for (final Map.Entry<PaperCard, Integer> e : pool) {
                all.add(new AbstractMap.SimpleEntry<>(e.getKey(), e.getValue()));
            }
            pool.clear();
            for (final Map.Entry<PaperCard, Integer> e : all) {
                final PaperCard card = dress ? dress(e.getKey()) : printed.get(e.getKey());
                pool.add(card == null ? e.getKey() : card, e.getValue());
            }
        }
    }

    /** Un mazo recien drafteado: las cartas impresas y la marca, con sus criaturas de la lista. */
    void mark(final Deck deck) {
        undress(deck);
        deck.getTags().add(TAG);
        for (final Map.Entry<PaperCard, Integer> e : deck.getAllCardsInASinglePool(true, true)) {
            final String name = e.getKey().getName();
            if (legends.contains(name)) {
                deck.getTags().add(LEGEND_TAG + name.replace(",", "%2C"));
            }
        }
    }
}
