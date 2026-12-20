package com.ggrgg.simpleinfinistorage.runtime.terminal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class AmountFormatTest {
    @Test
    void smallAmountsStayExact() {
        assertEquals("0", AmountFormat.compact(0L));
        assertEquals("1", AmountFormat.compact(1L));
        assertEquals("64", AmountFormat.compact(64L));
        assertEquals("999", AmountFormat.compact(999L));
    }

    @Test
    void largeAmountsUseThreeSignificantDigitsAndMagnitudeSuffixes() {
        assertEquals("1.0K", AmountFormat.compact(1_000L));
        assertEquals("1.2K", AmountFormat.compact(1_234L));
        assertEquals("12.3K", AmountFormat.compact(12_345L));
        assertEquals("123K", AmountFormat.compact(123_456L));
        assertEquals("1.0M", AmountFormat.compact(1_000_000L));
        assertEquals("9.2Qi", AmountFormat.compact(Long.MAX_VALUE));
    }

    @Test
    void roundingNeverProducesAThousandOfTheSmallerSuffix() {
        assertEquals("1.0M", AmountFormat.compact(999_500L));
        // Qi (10^18) is the largest suffix reachable by a signed 64-bit amount; the next
        // multiplication below would overflow the test's own long before reaching Sx.
        String[] expected = {"1.0B", "1.0T", "1.0Qa", "1.0Qi"};
        long amount = 1_000_000_000L;
        for (String text : expected) {
            assertEquals(text, AmountFormat.compact(amount));
            amount *= 1000L;
        }
    }

    @Test
    void everyLabelFitsTheThreeSignificantDigitBudget() {
        for (long amount : new long[]{999L, 1_000L, 99_949L, 99_950L, 999_499L, 1_000_000L,
                123_456_789_012L, Long.MAX_VALUE}) {
            String text = AmountFormat.compact(amount);
            assertTrue(text.length() <= 6, text + " for " + amount);
        }
    }
}
