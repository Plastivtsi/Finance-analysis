package com.spendwise.ml;

import com.spendwise.ml.NaturalLanguageParser.ParsedItem;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** FR-05: розбір витрат з тексту природною мовою. */
class NaturalLanguageParserTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 12);

    @Test
    void severalItemsInOneSentence() {
        List<ParsedItem> items = NaturalLanguageParser.parse("кава 65 грн, таксі 180", TODAY, "UAH");
        assertThat(items).hasSize(2);
        assertThat(items.get(0).description()).containsIgnoringCase("кава");
        assertThat(items.get(0).amount()).isEqualByComparingTo("65");
        assertThat(items.get(1).description()).containsIgnoringCase("таксі");
        assertThat(items.get(1).amount()).isEqualByComparingTo("180");
        assertThat(items).allMatch(i -> i.date().equals(TODAY) && i.currency().equals("UAH"));
    }

    @Test
    void relativeDateAndDecimalComma() {
        List<ParsedItem> items = NaturalLanguageParser.parse("вчора купила продукти в АТБ на 450,50", TODAY, "UAH");
        assertThat(items).hasSize(1);
        assertThat(items.get(0).date()).isEqualTo(TODAY.minusDays(1));
        assertThat(items.get(0).amount()).isEqualByComparingTo("450.50");
        assertThat(items.get(0).description()).containsIgnoringCase("продукти");
    }

    @Test
    void thousandsMultiplierAndCurrency() {
        List<ParsedItem> a = NaturalLanguageParser.parse("ноутбук 35 тис", TODAY, "UAH");
        assertThat(a.get(0).amount()).isEqualByComparingTo("35000");
        List<ParsedItem> b = NaturalLanguageParser.parse("квитки на концерт $120", TODAY, "UAH");
        assertThat(b.get(0).currency()).isEqualTo("USD");
        assertThat(b.get(0).amount()).isEqualByComparingTo("120");
        List<ParsedItem> c = NaturalLanguageParser.parse("готель 80 євро", TODAY, "UAH");
        assertThat(c.get(0).currency()).isEqualTo("EUR");
    }

    @Test
    void explicitDate() {
        List<ParsedItem> items = NaturalLanguageParser.parse("12.11 ремонт взуття 300", TODAY, "UAH");
        assertThat(items).hasSize(1);
        assertThat(items.get(0).date()).isEqualTo(LocalDate.of(2026, 11, 12));
        assertThat(items.get(0).amount()).isEqualByComparingTo("300");
        assertThat(items.get(0).description()).containsIgnoringCase("ремонт взуття");
    }

    @Test
    void textWithoutAmountsGivesNothing() {
        assertThat(NaturalLanguageParser.parse("просто текст без сум", TODAY, "UAH")).isEmpty();
    }
}
