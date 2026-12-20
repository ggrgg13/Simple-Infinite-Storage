package com.ggrgg.simpleinfinistorage.search;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

class SearchQueryTest {
    private static final class Facts implements SearchQuery.Facts {
        final String id;
        final String name;
        final List<String> tags = new ArrayList<>();

        Facts(String id, String name, String... tags) {
            this.id = id;
            this.name = name;
            this.tags.addAll(List.of(tags));
        }

        @Override
        public String itemId() {
            return id;
        }

        @Override
        public String displayName() {
            return name;
        }

        @Override
        public String modId() {
            return id.substring(0, id.indexOf(':'));
        }

        @Override
        public String modName() {
            return "Create";
        }

        @Override
        public String tooltipText() {
            return "temperediron";
        }

        @Override
        public boolean hasTagMatching(String term) {
            return tags.stream().anyMatch(tag -> term.contains(":")
                    ? tag.contains(term) : tag.substring(tag.indexOf(':') + 1).contains(term));
        }
    }

    private static final Facts IRON = new Facts("create:iron_sheet", "Iron Sheet", "c:ingots");
    private static final Facts IRON_PLATE = new Facts("create:iron_plate", "Iron Plate", "c:ingots", "c:plates");
    private static final Facts GOLD = new Facts("minecraft:gold_ingot", "Gold Ingot", "c:ingots");

    @Test
    void whitespaceAndPipeFollowAePrecedenceWithExclusionExtension() {
        SearchQuery query = SearchQuery.parse("#ingots !#plates | $nonexistent");
        assertTrue(query.matches(IRON), "ingots but not plates");
        assertFalse(query.matches(IRON_PLATE), "excluded plates cannot satisfy that clause");
        assertTrue(SearchQuery.parse("Gold").matches(GOLD), "bare names are case-insensitive");
        assertTrue(SearchQuery.parse("Name").matches(new Facts("minecraft:name", "Display NAME")));
        assertFalse(SearchQuery.parse("#ingots !#ingots").matches(IRON));
        assertTrue(SearchQuery.parse("!#plates").matches(GOLD));
        assertFalse(SearchQuery.parse("!#plates").matches(IRON_PLATE));
    }

    @Test
    void prefixesCoverModNameIdTooltipAndAllWildcard() {
        assertTrue(SearchQuery.parse("@create *iron").matches(IRON));
        assertTrue(SearchQuery.parse("$tempered").matches(IRON));
        assertTrue(SearchQuery.parse("*create:iron").matches(IRON));
        assertFalse(SearchQuery.parse("gold").matches(IRON));
        assertTrue(SearchQuery.parse("*").matches(IRON));
        assertFalse(SearchQuery.parse("!*").matches(IRON));
        assertTrue(SearchQuery.parse("").matches(IRON));
    }

    @Test
    void malformedAndUnsafeOutputTermsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> SearchQuery.parse("a |"));
        assertThrows(IllegalArgumentException.class, () -> SearchQuery.parse("!"));
        assertThrows(IllegalArgumentException.class, () -> SearchQuery.parse("#"));
        assertThrows(IllegalArgumentException.class, () -> SearchQuery.parse(" ".repeat(10) + "a".repeat(600)));
        SearchQuery.parseForOutput("#c:ingots !*minecraft:copper @create | *gold");
        assertThrows(IllegalArgumentException.class, () -> SearchQuery.parseForOutput("iron"));
        assertThrows(IllegalArgumentException.class, () -> SearchQuery.parseForOutput("$tempered"));
    }
}
