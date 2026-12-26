package forge.neo.draft;

import java.util.Map;

import forge.gamemodes.limited.CustomLimited;
import forge.item.PaperCard;

/**
 * <b>Como se draftea un cubo</b>: cuantos jugadores, si es un cubo de Commander
 * y si se juega sin tierras basicas gratis.
 *
 * <p>Pedido en Discord el 29-11-2026: <i>"desert cubes"</i> (las tierras se
 * draftean y no se pueden anyadir basicas) y <i>"twobert or similar cubes that
 * only support two to 4 players"</i>.
 *
 * <p>Cuantos caben lo dice el cubo: los de una copia por carta
 * ({@code isSingleton}) se <b>gastan</b> al abrir sobres y el motor revienta con
 * <i>"The cardpool has been depleted"</i> si no llega para todos. Un cubo
 * importado de 180 cartas se abria para ocho y no arrancaba nunca: por eso el
 * numero de fabrica tambien se recorta a lo que da el cubo.
 *
 * <p>Con {@link #piles}, los sobres no salen de barajar el cubo entero sino de
 * repartir sus montones ({@link CubePiles}).
 *
 * <p>Java sencillo, sin {@code record}: lo carga Android.
 */
public final class CubeOptions {

    public static final int MIN_PLAYERS = 2;
    public static final int MAX_PLAYERS = 8;

    /** Como siempre: los jugadores del cubo, con basicas y sin comandante. */
    public static final CubeOptions DEFAULT = new CubeOptions(false, 0, false);

    /** Commander Draft (ver {@link CommanderCubeDraft}). */
    public final boolean commander;
    /** Jugadores en la mesa, tu incluido. 0 = los que diga el cubo. */
    public final int players;
    /** Sin basicas gratis (ver {@link NoBasicsDeck}). No se junta con {@link #commander}. */
    public final boolean noBasics;
    /** Sobres por montones ({@link CubePiles}); en un cubo que no se deja, los de siempre. */
    public final boolean piles;
    // Reglas de la casa ({@link HouseCommanders}): cada una por su lado, y solo con {@link #commander}.
    /** Las cartas con la etiqueta Commander del cubo son legendarias. */
    public final boolean taggedLegends;
    /** Las legendarias de un color tienen companero. */
    public final boolean monoPartner;
    /** Todas las formas de companero son la misma, y vale con un Background. */
    public final boolean onePartner;

    public CubeOptions(final boolean commander, final int players, final boolean noBasics) {
        this(commander, players, noBasics, false);
    }

    public CubeOptions(final boolean commander, final int players, final boolean noBasics, final boolean piles) {
        this(commander, players, noBasics, piles, false, false, false);
    }

    private CubeOptions(final boolean commander, final int players, final boolean noBasics, final boolean piles,
                        final boolean taggedLegends, final boolean monoPartner, final boolean onePartner) {
        this.commander = commander;
        this.players = players <= 0 ? 0 : Math.max(MIN_PLAYERS, Math.min(MAX_PLAYERS, players));
        this.noBasics = noBasics && !commander;
        this.piles = piles;
        this.taggedLegends = taggedLegends && commander;
        this.monoPartner = monoPartner && commander;
        this.onePartner = onePartner && commander;
    }

    /** Las mismas opciones con esas reglas de la casa. Sin {@link #commander} no hacen nada. */
    public CubeOptions withHouse(final boolean legends, final boolean mono, final boolean one) {
        return new CubeOptions(commander, players, noBasics, piles, legends, mono, one);
    }

    /** Las cartas que abre cada jugador: sobres por cartas de cada sobre. */
    private static int cardsPerPlayer(final CustomLimited cube) {
        int pack = 0;
        for (final org.apache.commons.lang3.tuple.Pair<String, Integer> slot
                : cube.getSealedProductTemplate().getSlots()) {
            pack += slot.getRight();
        }
        return Math.max(1, pack) * Math.max(1, cube.getNumPacks());
    }

    /** Cuantos jugadores da de si el cubo, entre 2 y 8. */
    public static int maxPlayers(final CustomLimited cube) {
        if (cube == null || cube.getCardPool() == null || !cube.isSingleton()) {
            return MAX_PLAYERS;
        }
        final int fit = cube.getCardPool().countAll() / cardsPerPlayer(cube);
        return Math.max(MIN_PLAYERS, Math.min(MAX_PLAYERS, fit));
    }

    /** Los jugadores de fabrica: los que dice el cubo, sin pasar de los que caben. */
    public static int defaultPlayers(final CustomLimited cube) {
        final int own = cube == null ? 0 : cube.getNumPlayers();
        return Math.min(maxPlayers(cube),
                own <= 0 ? MAX_PLAYERS : Math.max(MIN_PLAYERS, Math.min(MAX_PLAYERS, own)));
    }

    /** Cuantos jugadores da de si ESE cubo con estas opciones: por montones, lo dice el que antes se acaba. */
    public int maxPlayersFor(final CustomLimited cube) {
        final CubePiles own = piles ? CubePiles.of(cube) : null;
        return own == null ? maxPlayers(cube) : own.maxPlayers();
    }

    /** Los jugadores con los que se abre ESE cubo. */
    public int playersFor(final CustomLimited cube) {
        return Math.min(players == 0 ? defaultPlayers(cube) : players, maxPlayersFor(cube));
    }

    /**
     * Cuantas tierras trae el cubo, en tanto por ciento. Sin basicas gratis las
     * tierras salen de aqui: de 45 cartas hay que sacar un mazo de 40 con sus 17.
     */
    public static int landPercent(final CustomLimited cube) {
        if (cube == null || cube.getCardPool() == null) {
            return 0;
        }
        int lands = 0;
        int all = 0;
        for (final Map.Entry<PaperCard, Integer> e : cube.getCardPool()) {
            all += e.getValue();
            if (e.getKey().getRules().getType().isLand()) {
                lands += e.getValue();
            }
        }
        return all == 0 ? 0 : Math.round(lands * 100f / all);
    }

    /** Por debajo de esto, un cubo no da tierras para jugarlo sin basicas. */
    public static final int FEW_LANDS = 35;

    // ------------------------------------------------------------------
    //  Para guardarlo con una temporada (DraftSeason.specOfCube)
    // ------------------------------------------------------------------

    /** "1", "0", "0p4", "0p2d", "1p4s", "1slmb"...: el primer caracter es el de siempre. */
    String flags() {
        return (commander ? "1" : "0") + (players == 0 ? "" : "p" + players) + (noBasics ? "d" : "")
                + (piles ? "s" : "") + (taggedLegends ? "l" : "")
                + (monoPartner ? "m" : "") + (onePartner ? "b" : "");
    }

    static CubeOptions fromFlags(final String flags) {
        if (flags == null || flags.isEmpty()) {
            return DEFAULT;
        }
        int players = 0;
        final int p = flags.indexOf('p');
        if (p >= 0 && p + 1 < flags.length() && Character.isDigit(flags.charAt(p + 1))) {
            players = flags.charAt(p + 1) - '0';
        }
        return new CubeOptions(flags.charAt(0) == '1', players, flags.indexOf('d') >= 0,
                flags.indexOf('s') >= 0, flags.indexOf('l') >= 0,
                flags.indexOf('m') >= 0, flags.indexOf('b') >= 0);
    }
}
