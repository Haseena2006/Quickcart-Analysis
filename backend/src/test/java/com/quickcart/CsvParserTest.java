package com.quickcart;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CsvParserTest {
    @Test
    void parsesQuotedCommasEscapedQuotesAndMultilineFields() {
        var records = CsvParser.parse("name,notes\r\n\"Blue, mug\",\"Says \"\"hello\"\"\nand goodbye\"\r\n");

        assertEquals(2, records.size());
        assertEquals(2, records.get(1).lineNumber());
        assertEquals("Blue, mug", records.get(1).fields().get(0));
        assertEquals("Says \"hello\"\nand goodbye", records.get(1).fields().get(1));
    }

    @Test
    void rejectsMalformedQuotedFields() {
        assertThrows(IllegalArgumentException.class, () -> CsvParser.parse("name\n\"unfinished"));
        assertThrows(IllegalArgumentException.class, () -> CsvParser.parse("name\n\"quoted\"tail"));
    }
}
