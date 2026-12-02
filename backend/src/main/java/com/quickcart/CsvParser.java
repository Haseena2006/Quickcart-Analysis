package com.quickcart;

import java.util.ArrayList;
import java.util.List;

final class CsvParser {
    record CsvRecord(int lineNumber, List<String> fields) {}

    private CsvParser() {}

    static List<CsvRecord> parse(String input) {
        List<CsvRecord> records = new ArrayList<>();
        List<String> fields = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        int lineNumber = 1;
        int recordLine = 1;
        boolean quoted = false;
        boolean closedQuote = false;
        boolean recordStarted = false;

        for (int i = 0; i < input.length(); i++) {
            char current = input.charAt(i);
            if (quoted) {
                if (current == '"') {
                    if (i + 1 < input.length() && input.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        quoted = false;
                        closedQuote = true;
                    }
                } else {
                    field.append(current);
                    if (current == '\n') lineNumber++;
                    else if (current == '\r' && (i + 1 >= input.length() || input.charAt(i + 1) != '\n')) {
                        lineNumber++;
                    }
                }
                continue;
            }

            if (closedQuote) {
                if (current == ',') {
                    fields.add(field.toString());
                    field.setLength(0);
                    closedQuote = false;
                    recordStarted = true;
                } else if (current == '\n' || current == '\r') {
                    fields.add(field.toString());
                    records.add(new CsvRecord(recordLine, List.copyOf(fields)));
                    fields.clear();
                    field.setLength(0);
                    closedQuote = false;
                    recordStarted = false;
                    if (current == '\r' && i + 1 < input.length() && input.charAt(i + 1) == '\n') i++;
                    lineNumber++;
                    recordLine = lineNumber;
                } else {
                    throw malformed(lineNumber, "unexpected character after a quoted field");
                }
                continue;
            }

            if (current == '"') {
                if (field.length() != 0) throw malformed(lineNumber, "quote inside an unquoted field");
                quoted = true;
                recordStarted = true;
            } else if (current == ',') {
                fields.add(field.toString());
                field.setLength(0);
                recordStarted = true;
            } else if (current == '\n' || current == '\r') {
                fields.add(field.toString());
                records.add(new CsvRecord(recordLine, List.copyOf(fields)));
                fields.clear();
                field.setLength(0);
                recordStarted = false;
                if (current == '\r' && i + 1 < input.length() && input.charAt(i + 1) == '\n') i++;
                lineNumber++;
                recordLine = lineNumber;
            } else {
                field.append(current);
                recordStarted = true;
            }
        }

        if (quoted) throw malformed(recordLine, "unterminated quoted field");
        if (recordStarted || closedQuote || !fields.isEmpty() || field.length() > 0) {
            fields.add(field.toString());
            records.add(new CsvRecord(recordLine, List.copyOf(fields)));
        }
        return records;
    }

    private static IllegalArgumentException malformed(int lineNumber, String reason) {
        return new IllegalArgumentException("Invalid CSV at line " + lineNumber + ": " + reason);
    }
}
