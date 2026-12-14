package com.spendwise.config;

import com.spendwise.budget.BudgetService;
import com.spendwise.category.Category;
import com.spendwise.category.CategoryRepository;
import com.spendwise.expense.ExpenseDtos.ExpenseRequest;
import com.spendwise.expense.ExpenseService;
import com.spendwise.group.GroupDtos.*;
import com.spendwise.group.GroupExpenseService;
import com.spendwise.group.GroupService;
import com.spendwise.group.SettlementService;
import com.spendwise.user.User;
import com.spendwise.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/**
 * Демонстраційні дані (вмикається spendwise.seed-demo-data=true, лише для порожньої бази).
 * Усі дані створюються через ті самі сервіси, що й API, — тому баланси, журнал і прогнози ML узгоджені.
 * Група «Карпати 2026» відтворює приклад з розділу 4.4 SRS: Андрій 6000, Марія 1500, Олена 900 → Марія→Андрій 1300,
 * Олена→Андрій 1900.
 */
@Component
@Order(10)
public class DemoDataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);
    public static final String DEMO_PASSWORD = "Demo1234!";
    public static final String ADMIN_PASSWORD = "Admin1234!";

    private final AppProperties props;
    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final CategoryRepository categories;
    private final ExpenseService expenses;
    private final BudgetService budgets;
    private final GroupService groups;
    private final GroupExpenseService groupExpenses;
    private final SettlementService settlements;

    public DemoDataSeeder(AppProperties props, UserRepository users, PasswordEncoder encoder,
                          CategoryRepository categories, ExpenseService expenses, BudgetService budgets,
                          GroupService groups, GroupExpenseService groupExpenses, SettlementService settlements) {
        this.props = props;
        this.users = users;
        this.encoder = encoder;
        this.categories = categories;
        this.expenses = expenses;
        this.budgets = budgets;
        this.groups = groups;
        this.groupExpenses = groupExpenses;
        this.settlements = settlements;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!props.seedDemoData() || users.count() > 0) return;
        long started = System.currentTimeMillis();
        try {
            seed();
            log.info("Demo data created in {} ms. Log in as andriana@spendwise.demo / {}",
                    System.currentTimeMillis() - started, DEMO_PASSWORD);
        } catch (Exception e) {
            log.error("Demo data seeding failed", e);
        }
    }

    private void seed() {
        String hash = encoder.encode(DEMO_PASSWORD);
        User andriana = user("andriana@spendwise.demo", "Андріана Коваль", hash, true);
        User andrii = user("andrii@spendwise.demo", "Андрій Мельник", hash, false);
        User maria = user("maria@spendwise.demo", "Марія Шевчук", hash, false);
        User olena = user("olena@spendwise.demo", "Олена Бондар", hash, false);
        User lev = user("lev@spendwise.demo", "Лев Ткаченко", hash, true);
        User admin = user("admin@spendwise.demo", "Адміністратор", encoder.encode(ADMIN_PASSWORD), false);
        admin.setRole(User.ROLE_ADMIN);
        users.save(admin);

        Map<String, UUID> cat = new HashMap<>();
        for (Category c : categories.findBySystemKeyIsNotNull()) cat.put(c.getSystemKey(), c.getId());

        LocalDate today = LocalDate.now();
        personalExpenses(andriana.getId(), cat, today);
        personalExpensesLight(lev.getId(), cat, today);

        budgets.setTotal(andriana.getId(), new BigDecimal("22000"));
        budgets.setCategory(andriana.getId(), cat.get("groceries"), new BigDecimal("5000"));
        budgets.setCategory(andriana.getId(), cat.get("restaurants"), new BigDecimal("2000"));
        budgets.setCategory(andriana.getId(), cat.get("entertainment"), new BigDecimal("1500"));
        budgets.setCategory(andriana.getId(), cat.get("transport"), new BigDecimal("2500"));

        carpathians(andrii, maria, olena, andriana, cat, today);
        flat(andriana, lev, maria, cat, today);
        birthday(lev, andriana, olena, cat, today);
    }

    // ------------------------------------------------------------------ особисті витрати

    private record Template(String key, String[] descriptions, int min, int max, double perMonth) {}

    private static final List<Template> TEMPLATES = List.of(
            new Template("groceries", new String[]{"Сільпо продукти", "АТБ закупівля", "Продукти на тиждень",
                    "Ринок: овочі та фрукти", "Хліб, молоко, яйця", "Novus продукти"}, 120, 1350, 8),
            new Template("restaurants", new String[]{"Обід у кафе", "Піца з друзями", "Кава з собою",
                    "Суші доставка Glovo", "Сніданок у кав’ярні", "Бургер на вечерю"}, 75, 950, 5),
            new Template("transport", new String[]{"Uklon поїздка", "Bolt таксі додому", "Поповнення картки метро",
                    "Бензин на АЗС"}, 60, 1400, 4),
            new Template("telecom", new String[]{"Київстар поповнення", "Домашній інтернет"}, 200, 320, 2),
            new Template("subscriptions", new String[]{"Netflix підписка", "YouTube Premium", "Spotify сімейний"}, 149, 299, 2),
            new Template("health", new String[]{"Аптека: ліки від застуди", "Вітаміни в аптеці", "Прийом у стоматолога"}, 180, 1200, 1),
            new Template("entertainment", new String[]{"Кіно IMAX", "Квитки на концерт", "Боулінг з друзями",
                    "Квест-кімната"}, 180, 1100, 1.5),
            new Template("clothing", new String[]{"Кросівки", "Зимова куртка", "Джинси", "Футболки в H&M"}, 700, 3200, 0.5),
            new Template("sport", new String[]{"Абонемент у спортзал"}, 900, 900, 1),
            new Template("beauty", new String[]{"Манікюр", "Стрижка", "Крем для обличчя"}, 350, 750, 1),
            new Template("pets", new String[]{"Корм для кота", "Наповнювач для лотка", "Ветеринар: щеплення"}, 250, 900, 1),
            new Template("household", new String[]{"Побутова хімія", "Миючі засоби", "Лампочки та батарейки"}, 150, 600, 1),
            new Template("education", new String[]{"Курс англійської мови", "Книги з програмування"}, 450, 1300, 1),
            new Template("housing", new String[]{"Оплата електроенергії", "Оплата за воду"}, 300, 900, 1),
            new Template("gifts", new String[]{"Подарунок мамі", "Квіти на день народження"}, 400, 1500, 0.4)
    );

    private void personalExpenses(UUID userId, Map<String, UUID> cat, LocalDate today) {
        Random rnd = new Random(2026);
        LocalDate start = today.minusMonths(4).withDayOfMonth(1);
        for (LocalDate month = start; !month.isAfter(today); month = month.plusMonths(1)) {
            int days = month.lengthOfMonth();
            for (Template t : TEMPLATES) {
                int count = (int) Math.floor(t.perMonth()) + (rnd.nextDouble() < t.perMonth() % 1 ? 1 : 0);
                for (int i = 0; i < count; i++) {
                    LocalDate date = month.withDayOfMonth(1 + rnd.nextInt(days));
                    if (date.isAfter(today)) continue;
                    String d = t.descriptions()[rnd.nextInt(t.descriptions().length)];
                    BigDecimal amount = amount(rnd, t.min(), t.max());
                    create(userId, amount, "UAH", d, date, cat.get(t.key()));
                }
            }
        }
        // Кілька витрат в іншій валюті — аналітика не змішує валюти.
        create(userId, new BigDecimal("9.99"), "USD", "Підписка ChatGPT", today.minusDays(20), cat.get("subscriptions"));
        create(userId, new BigDecimal("48.00"), "EUR", "Готель у Кракові", today.minusDays(40), cat.get("travel"));
        create(userId, new BigDecimal("15.50"), "USD", "Steam гра", today.minusDays(5), cat.get("entertainment"));
        // Без категорії — їх класифікує ML у фоні (CF-05).
        create(userId, new BigDecimal("420.00"), "UAH", "Квитки Укрзалізниці до Львова", today.minusDays(2), null);
        create(userId, new BigDecimal("135.00"), "UAH", "Шаурма біля метро", today.minusDays(1), null);
        create(userId, new BigDecimal("250.00"), "UAH", "Поповнення lifecell", today, null);
    }

    private void personalExpensesLight(UUID userId, Map<String, UUID> cat, LocalDate today) {
        Random rnd = new Random(7);
        for (int i = 0; i < 25; i++) {
            Template t = TEMPLATES.get(rnd.nextInt(TEMPLATES.size()));
            create(userId, amount(rnd, t.min(), t.max()), "UAH", t.descriptions()[rnd.nextInt(t.descriptions().length)],
                    today.minusDays(rnd.nextInt(60)), cat.get(t.key()));
        }
    }

    private void create(UUID userId, BigDecimal amount, String currency, String description, LocalDate date, UUID categoryId) {
        expenses.create(userId, new ExpenseRequest(amount, currency, description, date, categoryId));
    }

    private static BigDecimal amount(Random rnd, int min, int max) {
        int v = min + (max > min ? rnd.nextInt(max - min + 1) : 0);
        // реалістичні суми: часто «круглі», іноді з копійками
        if (v > 300) v = v / 10 * 10;
        BigDecimal b = BigDecimal.valueOf(v);
        if (rnd.nextInt(4) == 0) b = b.add(BigDecimal.valueOf(rnd.nextInt(100), 2));
        return b.setScale(2, java.math.RoundingMode.UNNECESSARY);
    }

    // ------------------------------------------------------------------ групи

    /** Приклад SRS: поїздка трьох друзів. Андріана отримує запрошення (ще не прийняте). */
    private void carpathians(User andrii, User maria, User olena, User andriana, Map<String, UUID> cat, LocalDate today) {
        UUID g = groups.create(andrii.getId(), new CreateGroupRequest("Карпати 2026",
                "Поїздка в Яремче на вихідні: житло, транспорт, ресторани", "TRIP", "UAH")).group().id();
        join(g, andrii, maria);
        join(g, andrii, olena);
        List<ParticipantRequest> all = equal(andrii, maria, olena);
        LocalDate d = today.minusDays(9);
        groupExpenses.create(andrii.getId(), g, new GroupExpenseRequest("Житло: котедж на 2 ночі", new BigDecimal("6000"),
                d, cat.get("housing"), andrii.getId(), "EQUAL", all, null));
        groupExpenses.create(maria.getId(), g, new GroupExpenseRequest("Вечеря в ресторані гуцульської кухні",
                new BigDecimal("1500"), d.plusDays(1), cat.get("restaurants"), maria.getId(), "EQUAL", all, null));
        groupExpenses.create(olena.getId(), g, new GroupExpenseRequest("Транспорт: бензин і паркування",
                new BigDecimal("900"), d.plusDays(2), cat.get("transport"), olena.getId(), "EQUAL", all, null));
        groups.invite(andrii.getId(), g, andriana.getEmail());
    }

    /** Спільна квартира: різні типи розподілу, одне підтверджене та одне очікуване погашення. */
    private void flat(User andriana, User lev, User maria, Map<String, UUID> cat, LocalDate today) {
        UUID g = groups.create(andriana.getId(), new CreateGroupRequest("Квартира на Сихові",
                "Оренда та побутові витрати на трьох", "HOUSEHOLD", "UAH")).group().id();
        join(g, andriana, lev);
        join(g, andriana, maria);
        LocalDate first = today.withDayOfMonth(1).minusMonths(1);
        groupExpenses.create(andriana.getId(), g, new GroupExpenseRequest("Оренда квартири за місяць",
                new BigDecimal("18000"), first.plusDays(2), cat.get("housing"), andriana.getId(), "EQUAL",
                equal(andriana, lev, maria), null));
        groupExpenses.create(lev.getId(), g, new GroupExpenseRequest("Комунальні послуги: опалення та вода",
                new BigDecimal("2400"), first.plusDays(14), cat.get("housing"), lev.getId(), "PERCENT",
                List.of(new ParticipantRequest(andriana.getId(), null, new BigDecimal("40"), null),
                        new ParticipantRequest(lev.getId(), null, new BigDecimal("30"), null),
                        new ParticipantRequest(maria.getId(), null, new BigDecimal("30"), null)), null));
        groupExpenses.create(maria.getId(), g, new GroupExpenseRequest("Домашній інтернет", new BigDecimal("300"),
                first.plusDays(20), cat.get("telecom"), maria.getId(), "EXACT",
                List.of(new ParticipantRequest(andriana.getId(), new BigDecimal("100"), null, null),
                        new ParticipantRequest(lev.getId(), new BigDecimal("100"), null, null),
                        new ParticipantRequest(maria.getId(), new BigDecimal("100"), null, null)), null));
        groupExpenses.create(andriana.getId(), g, new GroupExpenseRequest("Побутова хімія та миючі засоби",
                new BigDecimal("870"), today.minusDays(3), cat.get("household"), andriana.getId(), "SHARES",
                List.of(new ParticipantRequest(andriana.getId(), null, null, 1),
                        new ParticipantRequest(lev.getId(), null, null, 2),
                        new ParticipantRequest(maria.getId(), null, null, 1)), null));
        // Марія повернула 5000 — Андріана (отримувачка) одразу підтверджує.
        settlements.create(andriana.getId(), g, new SettlementRequest(maria.getId(), andriana.getId(),
                new BigDecimal("5000"), "Переказ на картку Monobank"));
        // Лев повідомив про переказ — очікує підтвердження Андріани.
        settlements.create(lev.getId(), g, new SettlementRequest(lev.getId(), andriana.getId(),
                new BigDecimal("2000"), "Частина за оренду"));
    }

    /** Завершена група з непогашеним боргом (FR-21, TC-08). */
    private void birthday(User lev, User andriana, User olena, Map<String, UUID> cat, LocalDate today) {
        UUID g = groups.create(lev.getId(), new CreateGroupRequest("День народження Лева",
                "Святкування в піцерії та подарунок", "EVENT", "UAH")).group().id();
        join(g, lev, andriana);
        join(g, lev, olena);
        LocalDate d = today.minusDays(25);
        groupExpenses.create(lev.getId(), g, new GroupExpenseRequest("Торт і декор", new BigDecimal("2100"), d,
                cat.get("restaurants"), lev.getId(), "EQUAL", equal(lev, andriana, olena), null));
        groupExpenses.create(andriana.getId(), g, new GroupExpenseRequest("Подарунок: навушники", new BigDecimal("3000"),
                d, cat.get("gifts"), andriana.getId(), "EQUAL", equal(andriana, olena), null));
        groups.close(lev.getId(), g);
    }

    private void join(UUID groupId, User admin, User member) {
        InvitationDto inv = groups.invite(admin.getId(), groupId, member.getEmail());
        groups.acceptById(member.getId(), inv.id());
    }

    private static List<ParticipantRequest> equal(User... us) {
        List<ParticipantRequest> out = new ArrayList<>();
        for (User u : us) out.add(new ParticipantRequest(u.getId(), null, null, null));
        return out;
    }

    private User user(String email, String name, String hash, boolean mlConsent) {
        User u = new User();
        u.setEmail(email);
        u.setDisplayName(name);
        u.setPasswordHash(hash);
        u.setEmailVerified(true);
        u.setMlConsent(mlConsent);
        u.setPreferredCurrency("UAH");
        return users.saveAndFlush(u);
    }
}
