package com.zerog.neoessentials.kits.command;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** {@code /listkits} checks the page before it charges its command cost (#138). */
class ListKitsCommandTest {
    @Test void pagesHoldTenKitsEach() {
        assertEquals(0, ListKitsCommand.pages(0));
        assertEquals(1, ListKitsCommand.pages(1));
        assertEquals(1, ListKitsCommand.pages(10));
        assertEquals(2, ListKitsCommand.pages(11));
        assertEquals(3, ListKitsCommand.pages(25));
    }

    @Test void aPageThatDoesNotExistIsRefused() {
        assertFalse(ListKitsCommand.validPage(99, 3), "/listkits 99 with three kits");
        assertFalse(ListKitsCommand.validPage(0, 3));
        assertFalse(ListKitsCommand.validPage(1, 0), "no kits, no page");
        assertFalse(ListKitsCommand.validPage(4, 25));
    }

    @Test void existingPagesAreShown() {
        assertTrue(ListKitsCommand.validPage(1, 3));
        assertTrue(ListKitsCommand.validPage(2, 11));
        assertTrue(ListKitsCommand.validPage(3, 25));
    }
}
