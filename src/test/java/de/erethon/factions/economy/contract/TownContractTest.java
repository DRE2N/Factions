package de.erethon.factions.economy.contract;

import de.erethon.factions.economy.resource.Resource;
import org.junit.jupiter.api.Test;

import java.util.Random;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TownContractTest {

    /** However the deliveries are split and whichever payments fail, the towns pay exactly the reward and never more. */
    @Test
    void deliveriesAddUpToTheReward() {
        Random random = new Random(7);
        for (int run = 0; run < 2000; run++) {
            int amount = 1 + random.nextInt(300);
            long reward = 1 + random.nextInt(900);
            TownContract contract = new TownContract(UUID.randomUUID(), 1, 1, UUID.randomUUID(), Resource.GRAIN, amount, 0, reward, 0, 0, null);
            while (contract.open() > 0) {
                int units = 1 + random.nextInt(contract.open());
                long pay = contract.pay(units);
                TownContract before = contract;
                contract = contract.with(units, pay);
                assertTrue(pay >= 0 && contract.paid() <= reward);
                if (random.nextInt(4) == 0) {
                    // Someone else delivers before the first payment fails.
                    int others = contract.open() == 0 ? 0 : 1 + random.nextInt(contract.open());
                    if (others > 0) contract = contract.with(others, contract.pay(others));
                    contract = contract.with(-units, -pay);
                    if (others == 0) assertEquals(before, contract);
                    assertTrue(contract.paid() >= 0 && contract.paid() <= reward);
                }
            }
            assertEquals(reward, contract.paid());
        }
    }
}
