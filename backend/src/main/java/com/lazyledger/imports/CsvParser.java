package com.lazyledger.imports;

import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Разбор и полная валидация банковской выписки (specs/04-csv-import.md).
 * Файл проверяется целиком; при любой ошибке строки не возвращаются.
 */
public final class CsvParser {

    public static final String HEADER = "date;amount;description";
    public static final int MAX_ROWS = 50_000;
    public static final int MAX_REPORTED_ERRORS = 100;
    public static final int MAX_DESCRIPTION = 500;

    private static final Pattern DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");
    private static final Pattern AMOUNT = Pattern.compile("[+-]?\\d{1,12}(\\.\\d{1,2})?");

    private CsvParser() {
    }

    /** Строка данных выписки. */
    public record Row(int line, LocalDate date, BigDecimal amount, String description) {
    }

    public record Error(int line, String code, String message) {
    }

    /**
     * @param rows        строки данных (пусто, если есть ошибки)
     * @param errors      до {@value #MAX_REPORTED_ERRORS} первых ошибок
     * @param totalErrors полное число найденных ошибок
     */
    public record Result(List<Row> rows, List<Error> errors, int totalErrors) {
        public boolean valid() {
            return totalErrors == 0;
        }
    }

    public static Result parse(byte[] data) {
        String text;
        try {
            CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT);
            text = decoder.decode(ByteBuffer.wrap(data)).toString();
        } catch (CharacterCodingException e) {
            return structural("INVALID_ENCODING", "Файл должен быть в кодировке UTF-8");
        }
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }
        if (text.isBlank()) {
            return structural("EMPTY_FILE", "Файл пуст");
        }

        String[] lines = text.split("\n", -1);
        if (!stripCr(lines[0]).trim().equals(HEADER)) {
            return structural("INVALID_HEADER", "Первая строка должна быть «" + HEADER + "»");
        }

        int dataRows = 0;
        for (int i = 1; i < lines.length; i++) {
            if (!lines[i].isBlank()) {
                dataRows++;
            }
        }
        if (dataRows == 0) {
            return structural("EMPTY_FILE", "В файле нет строк с операциями");
        }
        if (dataRows > MAX_ROWS) {
            return structural("TOO_MANY_ROWS", "В файле больше " + MAX_ROWS + " строк с операциями");
        }

        List<Row> rows = new ArrayList<>(dataRows);
        List<Error> errors = new ArrayList<>();
        int totalErrors = 0;
        for (int i = 1; i < lines.length; i++) {
            String line = stripCr(lines[i]);
            if (line.isBlank()) {
                continue;
            }
            int lineNumber = i + 1;
            Object parsed = parseRow(lineNumber, line);
            if (parsed instanceof Error error) {
                totalErrors++;
                if (errors.size() < MAX_REPORTED_ERRORS) {
                    errors.add(error);
                }
            } else {
                rows.add((Row) parsed);
            }
        }
        return totalErrors == 0 ? new Result(rows, List.of(), 0) : new Result(List.of(), errors, totalErrors);
    }

    /** Возвращает {@link Row} или {@link Error}. */
    private static Object parseRow(int lineNumber, String line) {
        int first = line.indexOf(';');
        int second = first < 0 ? -1 : line.indexOf(';', first + 1);
        if (second < 0) {
            return new Error(lineNumber, "INVALID_ROW", "Ожидается три поля, разделённых «;»");
        }
        String dateText = line.substring(0, first).trim();
        String amountText = line.substring(first + 1, second).trim();
        String description = line.substring(second + 1).trim();

        LocalDate date;
        if (!DATE.matcher(dateText).matches()) {
            return new Error(lineNumber, "INVALID_DATE", "Дата должна быть в формате ГГГГ-ММ-ДД: «" + dateText + "»");
        }
        try {
            date = LocalDate.parse(dateText);
        } catch (DateTimeParseException e) {
            return new Error(lineNumber, "INVALID_DATE", "Несуществующая дата: «" + dateText + "»");
        }

        if (!AMOUNT.matcher(amountText).matches()) {
            return new Error(lineNumber, "INVALID_AMOUNT",
                    "Сумма должна быть числом с точкой и не более чем двумя знаками после неё: «" + amountText + "»");
        }
        BigDecimal amount = new BigDecimal(amountText);
        if (amount.signum() == 0) {
            return new Error(lineNumber, "ZERO_AMOUNT", "Сумма операции не может быть равна нулю");
        }

        if (description.isEmpty()) {
            return new Error(lineNumber, "INVALID_DESCRIPTION", "Описание не может быть пустым");
        }
        if (description.length() > MAX_DESCRIPTION) {
            return new Error(lineNumber, "INVALID_DESCRIPTION",
                    "Описание длиннее " + MAX_DESCRIPTION + " символов");
        }
        return new Row(lineNumber, date, amount.setScale(2), description);
    }

    private static String stripCr(String line) {
        return line.endsWith("\r") ? line.substring(0, line.length() - 1) : line;
    }

    private static Result structural(String code, String message) {
        return new Result(List.of(), List.of(new Error(1, code, message)), 1);
    }
}
