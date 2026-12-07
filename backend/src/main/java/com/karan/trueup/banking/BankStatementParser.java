package com.karan.trueup.banking;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Currency;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Reads a bank statement saved as CSV.
 *
 * STRICT is the original, exact format: the columns date, description, amount (and reference),
 * ISO dates and plain numbers. The two bank styles also read what banks really export, in particular
 * Indian banks (HDFC, ICICI, SBI, Axis and the like): a few lines of account details before the table,
 * columns called Narration or Particulars, separate Withdrawal and Deposit columns or a Dr/Cr marker,
 * dates like 24/11/2026 or 24-Nov-26, and amounts like 1,23,456.78.
 *
 * Whatever the style, the parser never guesses: a row it cannot read fully is reported, not skipped.
 */
@Component
public class BankStatementParser {

    /** How dates written with only numbers are read. 03/04/2026 is 3 April in India and 4 March in the US. */
    public enum Style {
        STRICT,
        BANK_DAY_FIRST,
        BANK_MONTH_FIRST;

        /** The style banks use in a country (ISO code). Only the US and a few neighbours put the month first. */
        public static Style forCountry(String country) {
            return country != null && List.of("US", "PH").contains(country.toUpperCase(Locale.ROOT))
                    ? BANK_MONTH_FIRST : BANK_DAY_FIRST;
        }
    }

    static final int MAX_ROWS = 5000;
    private static final int MAX_PROBLEMS_SHOWN = 20;
    private static final int MAX_DESCRIPTION_LENGTH = 500;
    private static final int MAX_REFERENCE_LENGTH = 100;
    /** The table must start within this many lines; anything above it is the bank's own header text. */
    private static final int MAX_PREAMBLE_ROWS = 40;

    private static final List<String> DATE_NAMES = List.of("date", "txndate", "transactiondate", "trandate",
            "postingdate", "posteddate", "bookingdate", "valuedate", "valuedt");
    private static final List<String> DESCRIPTION_NAMES = List.of("description", "narration", "particulars",
            "transactionremarks", "remarks", "details", "transactiondetails", "transactiondescription",
            "transactionparticulars");
    private static final List<String> AMOUNT_NAMES = List.of("amount", "transactionamount", "transactionamountinr",
            "amountinr", "txnamount");
    private static final List<String> DEBIT_NAMES = List.of("debit", "debits", "debitamount", "debitamt", "debitinr",
            "withdrawal", "withdrawals", "withdrawalamt", "withdrawalamount", "withdrawalamountinr",
            "withdrawalinr", "dr");
    private static final List<String> CREDIT_NAMES = List.of("credit", "credits", "creditamount", "creditamt",
            "creditinr", "deposit", "deposits", "depositamt", "depositamount", "depositamountinr", "depositinr",
            "cr");
    private static final List<String> MARKER_NAMES = List.of("dr/cr", "cr/dr", "drcr", "crdr", "debit/credit",
            "transactiontype", "txntype", "type");
    private static final List<String> REFERENCE_NAMES = List.of("reference", "ref", "refno", "referenceno",
            "referencenumber", "chq/refno", "chqno/refno", "refno/chequeno", "chqno", "chequeno", "chequenumber",
            "utr", "utrno", "transactionid", "txnid", "tranid");
    private static final List<String> MONTHS = List.of("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug",
            "sep", "oct", "nov", "dec");

    /** Where each kind of column is. -1 means the file does not have it. */
    private record Columns(int date, int description, int amount, int debit, int credit, int marker, int reference) {

        boolean hasMoney() {
            return amount >= 0 || debit >= 0 || credit >= 0;
        }

        boolean isComplete() {
            return date >= 0 && description >= 0 && hasMoney();
        }
    }

    /** The original exact format. */
    public ParsedStatement parse(String csvText, String currency) {
        return parse(csvText, currency, Style.STRICT);
    }

    public ParsedStatement parse(String csvText, String currency, Style style) {
        int fractionDigits = Currency.getInstance(currency).getDefaultFractionDigits();
        CSVFormat format = CSVFormat.DEFAULT.builder().setTrim(true).get();

        List<CSVRecord> records;
        try (CSVParser parser = format.parse(new StringReader(csvText))) {
            records = parser.getRecords();
        } catch (IOException | RuntimeException ex) {
            throw new InvalidStatementException(List.of("The file could not be read as CSV: " + ex.getMessage()));
        }
        if (records.isEmpty()) {
            throw new InvalidStatementException(List.of("The file has no transactions"));
        }

        int headerIndex = 0;
        Columns columns = columnsOf(records.get(0), style);
        if (style == Style.STRICT) {
            if (!columns.isComplete()) {
                throw new InvalidStatementException(List.of(
                        "The header must contain the columns date, description and amount (found: "
                                + String.join(", ", records.get(0).toList()) + ")"));
            }
        } else {
            while (!columns.isComplete() && headerIndex + 1 < Math.min(records.size(), MAX_PREAMBLE_ROWS)) {
                headerIndex++;
                columns = columnsOf(records.get(headerIndex), style);
            }
            if (!columns.isComplete()) {
                throw new InvalidStatementException(List.of(
                        "Could not find the header row of the table. It needs a date column, a description "
                                + "(or narration) column, and either an amount column or debit and credit columns"));
            }
        }

        List<ParsedRow> rows = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        int rowNumber = 0;
        for (int i = headerIndex + 1; i < records.size(); i++) {
            CSVRecord record = records.get(i);
            if (style != Style.STRICT) {
                if (isEndOfTable(record) && rowNumber > 0) {
                    break;
                }
                if (isNotATransaction(record, columns)) {
                    continue;
                }
            }
            rowNumber++;
            if (rowNumber > MAX_ROWS) {
                problems.add("The file has more than " + MAX_ROWS + " rows. Please split it into smaller files");
                break;
            }
            readRow(rowNumber, record, columns, fractionDigits, style, rows, problems);
        }

        if (problems.isEmpty() && rows.isEmpty()) {
            problems.add("The file has no transactions");
        }
        if (!problems.isEmpty()) {
            throw new InvalidStatementException(limit(problems));
        }
        return new ParsedStatement(currency, List.copyOf(rows));
    }

    // ------------------------------------------------------------------ columns

    private static Columns columnsOf(CSVRecord header, Style style) {
        Map<String, Integer> positions = new HashMap<>();
        for (int i = 0; i < header.size(); i++) {
            String raw = header.get(i) == null ? "" : header.get(i).trim().toLowerCase(Locale.ROOT);
            // Bank styles compare loosely: "Chq./Ref.No." and "chq/refno" are the same column.
            String name = style == Style.STRICT ? raw : raw.replaceAll("[^a-z0-9/]", "");
            positions.putIfAbsent(name, i);
        }
        if (style == Style.STRICT) {
            return new Columns(find(positions, List.of("date")), find(positions, List.of("description")),
                    find(positions, List.of("amount")), -1, -1, -1, find(positions, List.of("reference")));
        }
        return new Columns(find(positions, DATE_NAMES), find(positions, DESCRIPTION_NAMES),
                find(positions, AMOUNT_NAMES), find(positions, DEBIT_NAMES), find(positions, CREDIT_NAMES),
                find(positions, MARKER_NAMES), find(positions, REFERENCE_NAMES));
    }

    /** The first name in the list that the file has wins, so "Txn Date" is preferred over "Value Date". */
    private static int find(Map<String, Integer> positions, List<String> names) {
        for (String name : names) {
            Integer index = positions.get(name);
            if (index != null) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Bank exports end with totals, page notes and labels. A line is one of those, and not a transaction,
     * only if it has no digits where the date goes AND no digits in any money column.
     * A line with either is treated as a transaction and must then be fully correct.
     */
    private static boolean isNotATransaction(CSVRecord record, Columns columns) {
        return !hasDigit(cell(record, columns.date()))
                && !hasDigit(cell(record, columns.amount()))
                && !hasDigit(cell(record, columns.debit()))
                && !hasDigit(cell(record, columns.credit()));
    }

    /** A row of asterisks or dashes is how banks draw the line under the last transaction. */
    private static boolean isEndOfTable(CSVRecord record) {
        return record.size() > 0 && record.get(0) != null && record.get(0).trim().matches("[*=_-]{5,}");
    }

    private static boolean hasDigit(String text) {
        return text.chars().anyMatch(Character::isDigit);
    }

    // ------------------------------------------------------------------ one row

    private void readRow(int rowNumber, CSVRecord record, Columns columns, int fractionDigits, Style style,
                         List<ParsedRow> rows, List<String> problems) {
        int problemsBefore = problems.size();

        String dateText = cell(record, columns.date());
        LocalDate date = readDate(dateText, style);
        if (date == null) {
            problems.add("Row " + rowNumber + ": date '" + dateText + "' must look like "
                    + (style == Style.STRICT ? "2026-11-24"
                    : style == Style.BANK_DAY_FIRST ? "24/11/2026, 24-Nov-2026 or 2026-11-24"
                    : "11/24/2026, Nov 24 2026 or 2026-11-24"));
        }

        String description = cell(record, columns.description());
        if (description.isBlank()) {
            problems.add("Row " + rowNumber + ": description is empty");
        } else if (description.length() > MAX_DESCRIPTION_LENGTH) {
            problems.add("Row " + rowNumber + ": description is longer than " + MAX_DESCRIPTION_LENGTH + " characters");
        }

        String reference = cell(record, columns.reference());
        if (reference.length() > MAX_REFERENCE_LENGTH) {
            problems.add("Row " + rowNumber + ": reference is longer than " + MAX_REFERENCE_LENGTH + " characters");
        }

        long amountMinor = 0;
        try {
            amountMinor = readAmount(record, columns, fractionDigits, style);
            if (amountMinor == 0) {
                problems.add("Row " + rowNumber + ": amount cannot be zero");
            }
        } catch (IllegalArgumentException ex) {
            problems.add("Row " + rowNumber + ": " + ex.getMessage());
        }

        if (problems.size() == problemsBefore) {
            rows.add(new ParsedRow(rowNumber, date, description, reference.isBlank() ? null : reference, amountMinor));
        }
    }

    private static String cell(CSVRecord record, Integer index) {
        if (index == null || index < 0 || index >= record.size()) {
            return "";
        }
        String value = record.get(index);
        return value == null ? "" : value.trim();
    }

    // ------------------------------------------------------------------ dates

    /** Null if the text is not a real calendar date in a form this style accepts. */
    private static LocalDate readDate(String text, Style style) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException ex) {
            if (style == Style.STRICT) {
                return null;
            }
        }
        // "24/11/2026 14:05" keeps only the date; "24 Nov 2026" and "24-Nov-26" split the same way.
        String[] parts = text.trim().split("[/\\-.,\\s]+");
        if (parts.length < 3 || (parts.length > 3 && !parts[3].contains(":"))) {
            return null;
        }
        try {
            int first = monthNumber(parts[0]);
            int second = monthNumber(parts[1]);
            int year;
            int month;
            int day;
            if (parts[0].matches("[0-9]{4}")) {
                year = Integer.parseInt(parts[0]);
                month = second > 0 ? second : Integer.parseInt(parts[1]);
                day = Integer.parseInt(parts[2]);
            } else {
                year = readYear(parts[2]);
                if (first > 0) {
                    month = first;
                    day = Integer.parseInt(parts[1]);
                } else if (second > 0) {
                    month = second;
                    day = Integer.parseInt(parts[0]);
                } else if (style == Style.BANK_MONTH_FIRST) {
                    month = Integer.parseInt(parts[0]);
                    day = Integer.parseInt(parts[1]);
                } else {
                    day = Integer.parseInt(parts[0]);
                    month = Integer.parseInt(parts[1]);
                }
            }
            return LocalDate.of(year, month, day);
        } catch (DateTimeException | NumberFormatException ex) {
            return null;
        }
    }

    /** 1 to 12 for Jan, January, SEP and so on; 0 if the text is not a month name. */
    private static int monthNumber(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.length() < 3 || !lower.matches("[a-z]+")) {
            return 0;
        }
        return MONTHS.indexOf(lower.substring(0, 3)) + 1;
    }

    private static int readYear(String text) {
        if (text.matches("[0-9]{4}")) {
            return Integer.parseInt(text);
        }
        if (text.matches("[0-9]{2}")) {
            return 2000 + Integer.parseInt(text);
        }
        throw new NumberFormatException("not a year");
    }

    // ------------------------------------------------------------------ amounts

    /** Money in is positive and money out is negative, whichever way the bank wrote it. */
    private static long readAmount(CSVRecord record, Columns columns, int fractionDigits, Style style) {
        if (style == Style.STRICT) {
            return toMinorUnits(cell(record, columns.amount()), fractionDigits, style);
        }

        String amountText = cell(record, columns.amount());
        if (columns.amount() >= 0 && !amountText.isBlank()) {
            long value = toMinorUnits(amountText, fractionDigits, style);
            String marker = cell(record, columns.marker()).toLowerCase(Locale.ROOT);
            if (marker.startsWith("dr") || marker.startsWith("debit") || marker.startsWith("withdraw")) {
                return -Math.abs(value);
            }
            if (marker.startsWith("cr") || marker.startsWith("credit") || marker.startsWith("deposit")) {
                return Math.abs(value);
            }
            return value;
        }

        String debitText = cell(record, columns.debit());
        String creditText = cell(record, columns.credit());
        long debit = debitText.isBlank() ? 0 : Math.abs(toMinorUnits(debitText, fractionDigits, style));
        long credit = creditText.isBlank() ? 0 : Math.abs(toMinorUnits(creditText, fractionDigits, style));
        if (debit != 0 && credit != 0) {
            throw new IllegalArgumentException("has both a withdrawal and a deposit, so the direction is unclear");
        }
        if (debitText.isBlank() && creditText.isBlank()) {
            throw new IllegalArgumentException("has no amount");
        }
        return credit - debit;
    }

    /** Turns "96.80" into 9680 (for a currency with 2 decimals). Strict on purpose. */
    private static long toMinorUnits(String original, int fractionDigits, Style style) {
        String text = original;
        boolean negative = false;
        if (style != Style.STRICT) {
            // Drop what banks decorate numbers with: a currency sign, a Dr/Cr suffix, brackets for negatives.
            text = text.replaceAll("(?i)^(₹|rs\\.?|inr|\\$|usd)\\s*", "").trim();
            String lower = text.toLowerCase(Locale.ROOT);
            if (lower.endsWith("dr") || lower.endsWith("cr")) {
                negative = lower.endsWith("dr");
                text = text.substring(0, text.length() - 2).replaceAll("[\\s.]+$", "");
            }
            if (text.startsWith("(") && text.endsWith(")")) {
                negative = true;
                text = text.substring(1, text.length() - 1).trim();
            }
            // Western (1,234,567.89) and Indian (12,34,567.89) grouping; a stray comma anywhere else is refused.
            if (text.matches("[+-]?[0-9]{1,3}(,[0-9]{2,3})+(\\.[0-9]+)?")) {
                text = text.replace(",", "");
            }
        }
        if (!text.matches("[+-]?\\d+(\\.\\d+)?")) {
            throw new IllegalArgumentException("amount '" + original + "' is not a plain number like 1234.50");
        }
        BigDecimal value = new BigDecimal(text);
        if (style != Style.STRICT) {
            // "1500.00" is a whole number of yen; "1500.50" still is not.
            value = value.stripTrailingZeros();
            if (value.scale() < 0) {
                value = value.setScale(0);
            }
        }
        if (value.scale() > fractionDigits) {
            throw new IllegalArgumentException(
                    "amount '" + original + "' has more than " + fractionDigits + " decimal places");
        }
        try {
            long minor = value.movePointRight(fractionDigits).longValueExact();
            return negative ? -Math.abs(minor) : minor;
        } catch (ArithmeticException ex) {
            throw new IllegalArgumentException("amount '" + original + "' is too large");
        }
    }

    private static List<String> limit(List<String> problems) {
        if (problems.size() <= MAX_PROBLEMS_SHOWN) {
            return problems;
        }
        List<String> shown = new ArrayList<>(problems.subList(0, MAX_PROBLEMS_SHOWN));
        shown.add("...and " + (problems.size() - MAX_PROBLEMS_SHOWN) + " more problems");
        return shown;
    }
}
