package com.zerog.neoessentials.api.economy;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PaymentRequestTest {
    static final PaymentReason QUEST = PaymentReason.of("mymod", "quest.reward");
    static final UUID ALICE = new UUID(0, 1);
    static final UUID BOB = new UUID(0, 2);

    @Test void theShortcutsSayWhoPaysAndWhoCaused() {
        PaymentRequest give = PaymentRequest.give(QUEST, ALICE, BigDecimal.TEN);
        assertEquals(new PaymentRequest.Move(AccountRef.server(), AccountRef.player(ALICE), null, BigDecimal.TEN), give.moves().get(0));
        assertTrue(give.openMissingAccounts());
        assertEquals(Optional.empty(), give.causedBy());

        PaymentRequest charge = PaymentRequest.charge(QUEST, ALICE, BigDecimal.ONE);
        assertEquals(AccountRef.server(), charge.moves().get(0).to());
        assertEquals(Optional.of(ALICE), charge.causedBy());
        assertFalse(charge.openMissingAccounts());

        PaymentRequest transfer = PaymentRequest.transfer(QUEST, ALICE, BOB, BigDecimal.ONE);
        assertEquals(AccountRef.player(BOB), transfer.moves().get(0).to());
        assertEquals(Optional.of(ALICE), transfer.causedBy());
    }

    @Test void notesStayOnOneLine() {
        PaymentRequest r = PaymentRequest.builder(QUEST).move(AccountRef.server(), AccountRef.tax(), BigDecimal.ONE)
            .note("a\r\nb\u2028c").build();
        assertEquals("a b c", r.note());
    }

    @Test void badPaymentsAreRefusedWhenBuilt() {
        assertThrows(IllegalArgumentException.class, () -> PaymentRequest.builder(QUEST).build(), "no moves");
        assertThrows(IllegalArgumentException.class, () -> PaymentRequest.give(QUEST, ALICE, BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class, () -> PaymentRequest.give(QUEST, ALICE, new BigDecimal("-1")));
        assertThrows(IllegalArgumentException.class, () -> PaymentRequest.transfer(QUEST, ALICE, ALICE, BigDecimal.ONE), "to itself");
        assertThrows(IllegalArgumentException.class, () -> PaymentRequest.builder(QUEST)
            .move(AccountRef.server(), new AccountRef.Other("team:red"), BigDecimal.ONE).build());
        assertThrows(IllegalArgumentException.class, () -> PaymentRequest.builder(QUEST)
            .move(AccountRef.server(), AccountRef.tax(), BigDecimal.ONE).note("x".repeat(PaymentRequest.MAX_NOTE + 1)).build());
        assertThrows(IllegalArgumentException.class, () -> PaymentRequest.give(new PaymentReason("neoessentials", "pay"), ALICE, BigDecimal.ONE),
            "mods can't pretend to be NeoEssentials");
        PaymentRequest.Builder many = PaymentRequest.builder(QUEST);
        for (int i = 0; i <= PaymentRequest.MAX_MOVES; i++) many.move(AccountRef.server(), AccountRef.tax(), BigDecimal.ONE);
        assertThrows(IllegalArgumentException.class, many::build);
    }
}
