package de.erethon.factions.util;

import org.junit.jupiter.api.Test;

import java.util.Random;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerTimerTest {

    @Test
    void spreadsThePlayersOverThePeriod() {
        Random random = new Random(3);
        int[] players = new int[10];
        for (int i = 0; i < 1000; i++) {
            byte[] bytes = new byte[16];
            random.nextBytes(bytes);
            players[PlayerTimer.turn(UUID.nameUUIDFromBytes(bytes), players.length)]++;
        }
        for (int amount : players) assertTrue(amount > 60 && amount < 140, "Uneven: " + amount);
    }
}
