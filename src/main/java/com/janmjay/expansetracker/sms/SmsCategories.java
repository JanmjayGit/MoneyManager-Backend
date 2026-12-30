package com.janmjay.expansetracker.sms;

import com.janmjay.expansetracker.entity.*;
import com.janmjay.expansetracker.repository.CategoryRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class SmsCategories {
    private final EntityManager db;
    private final CategoryRepository categories;

    @Value("${SMS_EMPLOYER_NAME:}")
    private String employer;

    private static final Pattern PETROL = words("petrol|fuel|hpcl|bpcl|indian[ -]*oil");
    private static final Pattern FOOD = words("swiggy|zomato|restaurants?");
    private static final Pattern MEDICAL = words("pharmacy|medical|hospital|clinic|apollo");
    private static final Pattern BONUS = words("bonus");
    private static final Pattern SALARY = words("salary");

    private static Pattern words(String options) {
        return Pattern.compile("(?i)(?<![a-z0-9])(?:" + options + ")(?![a-z0-9])");
    }

    static String match(String type, String text, String employer) {
        if ("income".equals(type)) {
            if (BONUS.matcher(text).find()) return "Bonus";
            if (SALARY.matcher(text).find() ||
                (!employer.isBlank() && words(Pattern.quote(employer.strip())).matcher(text).find()))
                return "Salary";
            return "Other Income";
        }
        if (PETROL.matcher(text).find()) return "Petrol";
        if (FOOD.matcher(text).find()) return "Food";
        if (MEDICAL.matcher(text).find()) return "Medical";
        return "Other Expense";
    }

    private String key(String name) {
        return name.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private Optional<SmsCategoryPreference> preference(long owner, String kind, String party) {
        return db.createQuery("""
            select p from SmsCategoryPreference p
            where p.ownerId=:owner and p.kind=:kind and p.party=:party
            """, SmsCategoryPreference.class)
            .setParameter("owner", owner).setParameter("kind", kind)
            .setParameter("party", party).getResultList().stream().findFirst();
    }

    public void remember(ProfileEntity profile, String name, CategoryEntity category) {
        if (name == null || name.isBlank() || "Bank credit".equalsIgnoreCase(name)
                || "Bank debit".equalsIgnoreCase(name)) return;
        db.lock(profile, LockModeType.PESSIMISTIC_WRITE);
        String kind = category.getType().toLowerCase(Locale.ROOT);
        String party = key(name);
        var choice = preference(profile.getId(), kind, party)
            .orElseGet(() -> new SmsCategoryPreference(profile.getId(), kind, party));
        choice.category = category;
        db.persist(choice);
    }

    // Older manually entered transactions predate the preferences table.
    // Exclude automatic imports so a fallback never becomes a learned choice.
    private Optional<CategoryEntity> history(long owner, String kind, String party) {
        String entity = "income".equals(kind) ? "IncomeEntity" : "ExpenseEntity";
        return db.createQuery("""
            select e.category from %s e
            where e.profile.id=:owner and lower(trim(e.name))=:party
              and e.category.profile.id=:owner and lower(e.category.type)=:kind
              and not exists (select s.id from SmsReceipt s
                  where s.ownerId=:owner and s.type=:kind and s.entryId=e.id)
            order by e.updatedAt desc, e.id desc
            """.formatted(entity), CategoryEntity.class)
            .setParameter("owner", owner).setParameter("kind", kind)
            .setParameter("party", party).setMaxResults(1).getResultList().stream().findFirst();
    }

    CategoryEntity resolve(ProfileEntity profile, BankSms sms, String text) {
        long owner = profile.getId();
        String kind = sms.type();
        if (sms.name() != null) {
            String party = key(sms.name());
            var chosen = preference(owner, kind, party).map(p -> p.category)
                .filter(c -> c.getProfile().getId() == owner && kind.equalsIgnoreCase(c.getType()))
                .or(() -> history(owner, kind, party));
            if (chosen.isPresent()) return chosen.get();
        }
        String name = match(kind, text.replaceAll("\\s+", " "), employer);
        return categories.findByProfileId(owner).stream()
            .filter(c -> kind.equalsIgnoreCase(c.getType()) && name.equalsIgnoreCase(c.getName().strip()))
            .findFirst().orElseGet(() -> categories.save(CategoryEntity.builder()
                .profile(profile).type(kind).name(name).build()));
    }
}
