package forge.neo.draft;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.AbstractMap;
import java.util.ArrayList;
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
import forge.gamemodes.limited.CustomLimited;
import forge.item.PaperCard;

/**
 * <b>Reglas de la casa de un cubo de Commander</b>. Son tres, cada una con su casilla:
 * <ul>
 *   <li>{@link CubeOptions#taggedLegends}: las cartas con la etiqueta {@code Commander}
 *       del cubo ({@link CubePiles#taggedCommanders}) son legendarias, en cualquier zona.</li>
 *   <li>{@link CubeOptions#monoPartner}: toda legendaria de <b>un color</b> tiene companero.</li>
 *   <li>{@link CubeOptions#onePartner}: todas las formas de companero son la misma
 *       (Partner, "Partner with", "Friends forever", "Choose a Background"...): dos
 *       cualesquiera se juntan, y una cualquiera lleva un Background. Dos Backgrounds no.</li>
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

    // Las marcas del mazo, una por regla. Sin comas: es el separador de {@code Tags=}.
    static final String LEGENDS = "neo-house-legends";
    static final String MONO = "neo-house-mono-partner";
    static final String PARTNERS = "neo-house-one-partner";

    /** Otra marca por cada carta suya que se juega como legendaria. */
    private static final String LEGEND_TAG = "neo-house-legend:";

    private final boolean mono;
    private final boolean one;
    /** Las que son legendarias sin serlo, o {@code null} sin esa regla. */
    private final Set<String> legends;
    /** Impresa → con las reglas de la casa. La misma, si no le cambia nada. */
    private final Map<PaperCard, PaperCard> dressed = new HashMap<>();
    private final Map<PaperCard, PaperCard> printed = new HashMap<>();

    private HouseCommanders(final boolean legends, final boolean mono, final boolean one) {
        this.legends = legends ? new HashSet<String>() : null;
        this.mono = mono;
        this.one = one;
    }

    /** Las de un draft nuevo de ese cubo, o {@code null} si no se pide ninguna. */
    static HouseCommanders forDraft(final CustomLimited cube, final CubeOptions options) {
        if (!options.taggedLegends && !options.monoPartner && !options.onePartner) {
            return null;
        }
        final HouseCommanders out = new HouseCommanders(options.taggedLegends, options.monoPartner, options.onePartner);
        if (out.legends != null) {
            for (final PaperCard c : CubePiles.taggedCommanders(cube)) {
                out.legends.add(c.getName());
            }
        }
        return out;
    }

    /** Las de ese mazo, o {@code null} si se juega con las reglas de siempre. */
    public static HouseCommanders of(final Deck deck) {
        if (deck == null) {
            return null;
        }
        final Set<String> tags = deck.getTags();
        if (!tags.contains(LEGENDS) && !tags.contains(MONO) && !tags.contains(PARTNERS)) {
            return null;
        }
        final HouseCommanders out = new HouseCommanders(tags.contains(LEGENDS), tags.contains(MONO), tags.contains(PARTNERS));
        for (final String tag : tags) {
            if (out.legends != null && tag.startsWith(LEGEND_TAG)) {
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
        final boolean legend = legends != null && !rules.getType().isLegendary() && legends.contains(card.getName());
        final boolean commands = !rules.canBeBackground()
                && (legend && rules.getType().isCreature() || rules.canBeCommander());
        final boolean partner = mono && commands && rules.getColorIdentity().countColors() == 1;
        final List<String> extra = new ArrayList<>();
        if (one && commands && (partner || rules.canBePartnerCommander())) {
            extra.add("Partner");
            extra.add("Choose a Background");
        } else if (partner) {
            extra.add("Partner");
        }
        if (!legend && extra.isEmpty()) {
            return card;
        }
        final CardRules house = new CardRules(
                new ICardFace[] {face(rules.getMainPart(), legend, extra), rules.getOtherPart()},
                rules.getSplitType(), rules.getAiHints());
        if (rules.isCustom()) {
            house.setCustom();
        }
        return new PaperCard(house, card.getEdition(), card.getRarity(), card.getArtIndex(), card.isFoil(),
                card.getCollectorNumber(), card.getArtist(), card.getFunctionalVariant());
    }

    /** La misma cara, cambiando solo lo que contesta a su tipo y a sus palabras clave. */
    private static ICardFace face(final ICardFace base, final boolean legend, final List<String> extra) {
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
        for (final String k : extra) {
            if (!keywords.contains(k)) {
                keywords.add(k);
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
                                ? face((ICardFace) out, legend, extra) : out;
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

    /** Un mazo recien drafteado: las cartas impresas y las marcas de lo que se ha pedido. */
    void mark(final Deck deck) {
        undress(deck);
        if (mono) {
            deck.getTags().add(MONO);
        }
        if (one) {
            deck.getTags().add(PARTNERS);
        }
        if (legends == null) {
            return;
        }
        deck.getTags().add(LEGENDS);
        for (final Map.Entry<PaperCard, Integer> e : deck.getAllCardsInASinglePool(true, true)) {
            final PaperCard card = e.getKey();
            if (legends.contains(card.getName()) && !card.getRules().getType().isLegendary()) {
                deck.getTags().add(LEGEND_TAG + card.getName().replace(",", "%2C"));
            }
        }
    }
}
