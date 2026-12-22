package com.zerog.neoessentials.api.economy;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PaymentReasonTest {
    @Test void aModsReasonIsNamespaced() {
        PaymentReason r = PaymentReason.of("mymod", "quest.reward");
        assertEquals("mymod:quest.reward", r.toString());
        assertFalse(r.builtIn());
        assertEquals(r, PaymentReason.parse("mymod:quest.reward"));
    }

    @Test void theNeoEssentialsNamespaceIsReserved() {
        assertThrows(IllegalArgumentException.class, () -> PaymentReason.of("neoessentials", "pay"));
        assertThrows(IllegalArgumentException.class, () -> PaymentReason.parse("neoessentials:pay"));
        assertTrue(new PaymentReason("neoessentials", "pay").builtIn(), "NeoEssentials' own reasons, as listeners see them");
    }

    @Test void badFormsAreRefused() {
        for (String bad : new String[] {"quest", "My Mod:quest", "m:quest", "mymod:", "mymod:Quest", "mymod:quest..reward",
                                        "mymod:quest.", "mymod:a:b", "1mod:quest", "mymod:" + "a".repeat(130)}) {
            assertThrows(IllegalArgumentException.class, () -> PaymentReason.parse(bad), bad);
        }
    }
}
