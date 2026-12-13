package com.lazyledger.imports;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class CsvParserTest {

    private static CsvParser.Result parse(String text) {
        return CsvParser.parse(text.getBytes(StandardCharsets.UTF_8));
    }

    private static final String H = "date;amount;description\n";

    @Test
    @DisplayName("IMP-001: корректный файл разбирается, суммы приводятся к двум знакам")
    void validFile() {
        var result = parse(H + "2026-09-10;-180.00;Кофе\n2026-09-11;150000;Зарплата; сентябрь\n2026-09-12;+5.5;Возврат\n");
        assertThat(result.valid()).isTrue();
        assertThat(result.rows()).hasSize(3);
        assertThat(result.rows().get(0).amount()).isEqualTo(new BigDecimal("-180.00"));
        assertThat(result.rows().get(1).amount()).isEqualTo(new BigDecimal("150000.00"));
        assertThat(result.rows().get(1).description()).isEqualTo("Зарплата; сентябрь");
        assertThat(result.rows().get(2).amount()).isEqualTo(new BigDecimal("5.50"));
    }

    @Test
    @DisplayName("IMP-002: BOM и CRLF принимаются так же, как LF без BOM")
    void bomAndCrlf() {
        var result = parse("\uFEFFdate;amount;description\r\n2026-09-10;-180.00;Кофе\r\n");
        assertThat(result.valid()).isTrue();
        assertThat(result.rows()).hasSize(1);
        assertThat(result.rows().get(0).description()).isEqualTo("Кофе");
    }

    @Test
    @DisplayName("IMP-002: пустые строки пропускаются, номера строк считаются по файлу")
    void blankLinesKeepNumbering() {
        var result = parse(H + "\n2026-09-10;-1;A\n\n2026-13-01;-1;B\n\n");
        assertThat(result.totalErrors()).isEqualTo(1);
        assertThat(result.errors().get(0).line()).isEqualTo(5);
        assertThat(result.errors().get(0).code()).isEqualTo("INVALID_DATE");
    }

    @Test
    @DisplayName("IMP-002: заголовок с другим регистром отклоняется")
    void wrongHeader() {
        var result = parse("Date;Amount;Description\n2026-09-10;-1;A\n");
        assertThat(result.errors()).singleElement().satisfies(e -> {
            assertThat(e.code()).isEqualTo("INVALID_HEADER");
            assertThat(e.line()).isEqualTo(1);
        });
    }

    @Test
    @DisplayName("IMP-002: коды ошибок строк")
    void rowErrors() {
        assertThat(code("2026-13-01;-10;X")).isEqualTo("INVALID_DATE");
        assertThat(code("2026-02-30;-10;X")).isEqualTo("INVALID_DATE");
        assertThat(code("10.09.2026;-10;X")).isEqualTo("INVALID_DATE");
        assertThat(code("2026-09-10;-10,50;X")).isEqualTo("INVALID_AMOUNT");
        assertThat(code("2026-09-10;-10.555;X")).isEqualTo("INVALID_AMOUNT");
        assertThat(code("2026-09-10;1 000;X")).isEqualTo("INVALID_AMOUNT");
        assertThat(code("2026-09-10;1234567890123;X")).isEqualTo("INVALID_AMOUNT");
        assertThat(code("2026-09-10;0.00;X")).isEqualTo("ZERO_AMOUNT");
        assertThat(code("2026-09-10;-10")).isEqualTo("INVALID_ROW");
        assertThat(code("2026-09-10;-10;")).isEqualTo("INVALID_DESCRIPTION");
        assertThat(code("2026-09-10;-10;    ")).isEqualTo("INVALID_DESCRIPTION");
        assertThat(code("2026-09-10;-10;" + "x".repeat(501))).isEqualTo("INVALID_DESCRIPTION");
        assertThat(parse(H + "2026-09-10;-10;" + "x".repeat(500)).valid()).isTrue();
    }

    @Test
    @DisplayName("IMP-002: не UTF-8")
    void invalidEncoding() {
        byte[] data = (H + "2026-09-10;-10;Кофе\n").getBytes(Charset.forName("windows-1251"));
        var result = CsvParser.parse(data);
        assertThat(result.errors()).singleElement().extracting(CsvParser.Error::code).isEqualTo("INVALID_ENCODING");
    }

    @Test
    @DisplayName("IMP-002: пустой файл и только заголовок")
    void emptyFile() {
        assertThat(parse("").errors()).singleElement().extracting(CsvParser.Error::code).isEqualTo("EMPTY_FILE");
        assertThat(parse(H).errors()).singleElement().extracting(CsvParser.Error::code).isEqualTo("EMPTY_FILE");
        assertThat(parse(H + "\n\n").errors()).singleElement().extracting(CsvParser.Error::code)
                .isEqualTo("EMPTY_FILE");
    }

    @Test
    @DisplayName("IMP-002: больше 50 000 строк")
    void tooManyRows() {
        String rows = IntStream.range(0, CsvParser.MAX_ROWS + 1).mapToObj(i -> "2026-09-10;-1;Op" + i)
                .collect(Collectors.joining("\n"));
        assertThat(parse(H + rows).errors()).singleElement().extracting(CsvParser.Error::code)
                .isEqualTo("TOO_MANY_ROWS");
    }

    @Test
    @DisplayName("IMP-003: не более 100 ошибок, totalErrors полное")
    void errorCap() {
        String rows = IntStream.range(0, 150).mapToObj(i -> "bad").collect(Collectors.joining("\n"));
        var result = parse(H + rows);
        assertThat(result.errors()).hasSize(100);
        assertThat(result.totalErrors()).isEqualTo(150);
        assertThat(result.errors().get(0).line()).isEqualTo(2);
        assertThat(result.errors().get(99).line()).isEqualTo(101);
        assertThat(result.rows()).isEmpty();
    }

    private static String code(String row) {
        var result = parse(H + row + "\n");
        return result.valid() ? "OK" : result.errors().get(0).code();
    }
}
