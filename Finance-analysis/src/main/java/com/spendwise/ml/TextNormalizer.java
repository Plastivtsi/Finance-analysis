package com.spendwise.ml;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Нормалізація опису транзакції: нижній регістр, прибирання апострофів, цифр і пунктуації. */
public final class TextNormalizer {

    private static final Set<String> STOP_WORDS = Set.of(
            "в", "у", "на", "за", "і", "й", "та", "з", "із", "зі", "до", "для", "по", "від", "о", "а", "the", "and",
            "for", "of", "in", "at", "грн", "гривень", "гривні", "гривня", "uah", "usd", "eur", "євро", "долар",
            "доларів", "купив", "купила", "купили", "оплата", "оплатив", "оплатила", "покупка", "замовив",
            "замовила", "заплатив", "заплатила", "витратив", "витратила", "рахунок");

    private static final Locale UK = Locale.forLanguageTag("uk");

    private TextNormalizer() {}

    public static String normalize(String text) {
        if (text == null) return "";
        String s = text.toLowerCase(UK)
                .replace('ё', 'е').replace('ъ', ' ')
                .replaceAll("['’ʼ`´‘]", "")
                .replaceAll("[^\\p{L}\\s+&]", " ")
                .replaceAll("\\s+", " ")
                .trim();
        return s;
    }

    /** Значущі слова (без стоп-слів, довжина ≥ 2). */
    public static List<String> tokens(String text) {
        List<String> out = new ArrayList<>();
        for (String t : normalize(text).split(" ")) {
            if (t.length() >= 2 && !STOP_WORDS.contains(t)) {
                out.add(t);
            }
        }
        return out;
    }
}
