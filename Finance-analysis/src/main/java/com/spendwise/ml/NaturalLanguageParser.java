package com.spendwise.ml;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Розбір вільного тексту на окремі витрати: «кава 65 грн, таксі 180, продукти в АТБ 540,50 вчора».
 * Виділяє суму, валюту, дату (сьогодні/вчора/позавчора/дд.мм[.рррр]) та опис кожної позиції.
 */
public final class NaturalLanguageParser {

    public record ParsedItem(String description, BigDecimal amount, String currency, LocalDate date, String sourceText) {}

    private static final Pattern AMOUNT = Pattern.compile(
            "(?<![\\p{L}\\d.,])(\\$|€|₴)?\\s?(\\d{1,3}(?:[ \\u00A0]\\d{3})+|\\d+)(?:[.,](\\d{1,2}))?\\s?"
                    + "(тис\\.?|тисяч[іа]?|к(?![\\p{L}]))?\\s?"
                    + "(грн\\.?|гривень|гривні|гривня|гривні|uah|₴|usd|\\$|дол\\.?|доларів|долари|долар|eur|€|євро|"
                    + "pln|zł|злотих|злоті)?(?![\\p{L}\\d])",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private static final Pattern DATE_NUMERIC = Pattern.compile("(?<!\\d)(\\d{1,2})[./](\\d{1,2})(?:[./](\\d{2,4}))?(?!\\d)");
    private static final Pattern SPLITTER = Pattern.compile("\\n|;|,(?!\\d)|\\s\\+\\s|\\s(?:і|та|а також)\\s(?=[^,;]*\\d)");
    private static final Pattern FILLER = Pattern.compile(
            "^(?:сьогодні|вчора|позавчора|ще|також|потім|і|та|а)\\s+|\\s+(?:за|на|по|у|в)$|^(?:купив|купила|"
                    + "заплатив|заплатила|витратив|витратила|оплатив|оплатила|віддав|віддала)(?:\\s+за)?\\s+",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private NaturalLanguageParser() {}

    public static List<ParsedItem> parse(String text, LocalDate today, String defaultCurrency) {
        LocalDate globalDate = detectDate(text, today, today);
        List<ParsedItem> items = new ArrayList<>();
        for (String raw : SPLITTER.split(text)) {
            String segment = raw.trim();
            if (segment.isEmpty()) continue;
            LocalDate date = detectDate(segment, today, null);
            if (date == null) date = globalDate != null ? globalDate : today;
            String work = removeDateWords(segment);

            Matcher m = AMOUNT.matcher(work);
            BigDecimal amount = null;
            String currency = defaultCurrency;
            int start = -1, end = -1;
            while (m.find()) {
                if (m.group(2) == null) continue;
                String intPart = m.group(2).replaceAll("[ \\u00A0]", "");
                String frac = m.group(3);
                BigDecimal value = new BigDecimal(intPart + (frac != null ? "." + frac : ""));
                if (m.group(4) != null) value = value.multiply(BigDecimal.valueOf(1000));
                String cur = currencyOf(m.group(1), m.group(5));
                if (cur != null) currency = cur;
                amount = value;
                start = m.start();
                end = m.end();
                if (cur != null) break; // сума з явною валютою має пріоритет
            }
            String description = work;
            if (start >= 0) {
                description = (work.substring(0, start) + " " + work.substring(end)).trim();
            }
            description = cleanup(description);
            if (description.isEmpty() && amount == null) continue;
            if (description.isEmpty()) description = "Витрата";
            items.add(new ParsedItem(capitalize(description), amount == null ? null : amount.setScale(2),
                    currency, date, segment));
        }
        // Текст без жодної суми — це не опис витрат. Окремі фрагменти без суми лишаємо як чернетки для заповнення.
        if (items.stream().noneMatch(i -> i.amount() != null)) return List.of();
        return items;
    }

    private static String currencyOf(String prefix, String suffix) {
        String c = suffix != null ? suffix : prefix;
        if (c == null) return null;
        c = c.toLowerCase(Locale.ROOT).replace(".", "");
        if (c.startsWith("грн") || c.startsWith("грив") || c.equals("uah") || c.equals("₴")) return "UAH";
        if (c.equals("$") || c.equals("usd") || c.startsWith("дол")) return "USD";
        if (c.equals("€") || c.equals("eur") || c.equals("євро")) return "EUR";
        if (c.equals("pln") || c.equals("zł") || c.startsWith("злот")) return "PLN";
        return null;
    }

    private static LocalDate detectDate(String text, LocalDate today, LocalDate fallback) {
        String lower = text.toLowerCase(Locale.ROOT);
        LocalDate base = today;
        if (lower.contains("позавчора")) return base.minusDays(2);
        if (lower.contains("вчора")) return base.minusDays(1);
        if (lower.contains("сьогодні")) return base;
        Matcher m = DATE_NUMERIC.matcher(text);
        while (m.find()) {
            // Дата має бути явно відокремлена: «12.10» з крапкою, а не «12,50» (сума)
            if (text.charAt(m.start() + m.group(1).length()) == ',') continue;
            try {
                int day = Integer.parseInt(m.group(1));
                int month = Integer.parseInt(m.group(2));
                int year = m.group(3) == null ? base.getYear()
                        : (m.group(3).length() == 2 ? 2000 + Integer.parseInt(m.group(3)) : Integer.parseInt(m.group(3)));
                if (month < 1 || month > 12 || day < 1 || day > 31) continue;
                LocalDate d = LocalDate.of(year, month, day);
                if (m.group(3) == null && d.isAfter(base)) d = d.minusYears(1);
                return d;
            } catch (NumberFormatException | java.time.DateTimeException e) {
                // не дата
            }
        }
        return fallback;
    }

    private static String removeDateWords(String s) {
        String out = s.replaceAll("(?iu)\\b(позавчора|вчора|сьогодні)\\b", " ");
        Matcher m = DATE_NUMERIC.matcher(out);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            boolean looksLikeDate = out.charAt(m.start() + m.group(1).length()) != ',';
            m.appendReplacement(sb, looksLikeDate ? " " : Matcher.quoteReplacement(m.group()));
        }
        m.appendTail(sb);
        return sb.toString().replaceAll("\\s+", " ").trim();
    }

    private static String cleanup(String s) {
        String prev;
        String out = s.replaceAll("[\\-–—:]+\\s*$", "").replaceAll("^\\s*[\\-–—:]+", "").trim();
        do {
            prev = out;
            out = FILLER.matcher(out).replaceAll("").trim();
        } while (!out.equals(prev));
        return out.replaceAll("\\s+", " ").trim();
    }

    private static String capitalize(String s) {
        return s.isEmpty() ? s : s.substring(0, 1).toUpperCase(Locale.ROOT) + s.substring(1);
    }

    @SuppressWarnings("unused")
    private static boolean isDate(String s) {
        try {
            LocalDate.parse(s);
            return true;
        } catch (DateTimeParseException e) {
            return false;
        }
    }
}
