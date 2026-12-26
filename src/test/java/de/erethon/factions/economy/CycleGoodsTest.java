package de.erethon.factions.economy;

import de.erethon.factions.economy.resource.Resource;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CycleGoodsTest {

    @Test
    void populationEatsNewGoodsBeforeTheStorage() {
        CycleGoods goods = new CycleGoods();
        goods.produce(Resource.BREAD, 110);
        assertEquals(0, goods.use(Resource.BREAD, 8));
        assertEquals(102, goods.left(Resource.BREAD));
        assertEquals(8, goods.used(Resource.BREAD));
    }

    @Test
    void storageCoversWhatWasNotProduced() {
        CycleGoods goods = new CycleGoods();
        goods.produce(Resource.GRAIN, 30);
        assertEquals(63, goods.use(Resource.GRAIN, 93));
        assertEquals(0, goods.left(Resource.GRAIN));
        assertEquals(5, goods.use(Resource.FISH, 5));
    }

    @Test
    void onlyWholeUnitsCount() {
        CycleGoods goods = new CycleGoods();
        goods.produce(Resource.BREAD, 104.75);
        goods.produce(Resource.WINE, 9.999999999);
        goods.produce(Resource.BEER, -3);
        assertEquals(104, goods.left(Resource.BREAD));
        assertEquals(10, goods.left(Resource.WINE));
        assertEquals(0, goods.left(Resource.BEER));
    }
}
