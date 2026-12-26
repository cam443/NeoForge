package forge.neo.draft;

import java.util.Iterator;
import java.util.List;

import forge.card.DraftOptions;
import forge.gamemodes.limited.BoosterDraft;
import forge.gamemodes.limited.LimitedPoolType;
import forge.item.PaperCard;
import forge.item.generation.IUnOpenedProduct;
import forge.util.MyRandom;

/**
 * Un draft de cubo al que se le pueden dar los sobres ya repartidos
 * ({@link CubePiles}). Con {@code null} es, paso por paso,
 * {@code BoosterDraft.createDraft(Custom)}.
 */
class PileDraft extends BoosterDraft {

    PileDraft() {
        super(LimitedPoolType.Custom);
    }

    /**
     * Monta los sobres y los abre. Pregunta que cubo por el elegidor del motor:
     * quien llama lo contesta ({@code NeoDraft.startCube}).
     *
     * @return false si el motor no ha podido montar el producto
     */
    final boolean open(final CubePiles piles) {
        if (!generateProduct()) {
            return false;
        }
        if (piles != null) {
            // Una ronda por elemento de product, y a cada uno se le pide un
            // sobre por asiento: se cambian por los nuestros, ya hechos.
            final Iterator<List<PaperCard>> dealt =
                    piles.deal(piles.packs * getPodSize(), MyRandom.getRandom()).iterator();
            final IUnOpenedProduct next = dealt::next;
            product.clear();
            for (int i = 0; i < piles.packs; i++) {
                product.add(next);
            }
            setDoublePick(piles.picks == 2 ? DraftOptions.DoublePick.ALWAYS : DraftOptions.DoublePick.NEVER);
        }
        initializeBoosters();
        return true;
    }
}
