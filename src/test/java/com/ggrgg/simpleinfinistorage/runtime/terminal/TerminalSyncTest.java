package com.ggrgg.simpleinfinistorage.runtime.terminal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import com.ggrgg.simpleinfinistorage.network.TerminalPayloads;

import org.junit.jupiter.api.Test;

class TerminalSyncTest {
    @Test
    void amountOnlyPatchesAreUsedWhenMembershipAndOrderAreStable() {
        assertTrue(TerminalService.canPatchAmounts(7L, 7L, 0, 5),
                "name-sorted rows keep their order when only amounts change");
        assertTrue(TerminalService.canPatchAmounts(7L, 7L, 2, 5),
                "item-id-sorted rows keep their order when only amounts change");
        assertFalse(TerminalService.canPatchAmounts(7L, 8L, 0, 5),
                "a new or removed type needs a full membership refresh");
        assertFalse(TerminalService.canPatchAmounts(7L, 7L, 1, 5),
                "amount-sorted rows can reorder when an amount changes");
        assertFalse(TerminalService.canPatchAmounts(7L, 7L, 0, 0),
                "an empty window has no keyed rows to patch");
    }

    @Test
    void amountPatchUpdatesOnlyMatchingRowsAndPreservesIdentityAndPosition() {
        List<TerminalPayloads.Row> rows = new ArrayList<>(List.of(
                new TerminalPayloads.Row(11L, 64L, true, null),
                new TerminalPayloads.Row(22L, 128L, false, null),
                new TerminalPayloads.Row(33L, Long.MAX_VALUE, true, null)));
        TerminalPayloads.Row unchanged = rows.get(2);

        TerminalPayloads.applyAmountUpdates(rows, List.of(
                new TerminalPayloads.AmountUpdate(11L, 65L),
                new TerminalPayloads.AmountUpdate(22L, 0L),
                new TerminalPayloads.AmountUpdate(999L, 7L),
                new TerminalPayloads.AmountUpdate(33L, -1L)));

        assertEquals(3, rows.size());
        assertEquals(new TerminalPayloads.Row(11L, 65L, true, null), rows.get(0));
        assertEquals(new TerminalPayloads.Row(22L, 0L, false, null), rows.get(1));
        assertSame(unchanged, rows.get(2), "unknown keys and invalid negative amounts change nothing");
    }
}
