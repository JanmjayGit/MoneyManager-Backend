package com.janmjay.expansetracker.sms;

import com.janmjay.expansetracker.entity.*;
import com.janmjay.expansetracker.repository.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.security.MessageDigest;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;

@RestController
@RequiredArgsConstructor
public class SmsController {
    private final EntityManager db;
    private final SmsReceipts receipts;
    private final SmsCategories categories;
    private final IncomeRepository incomes;
    private final ExpenseRepository expenses;

    @Value("${SMS_API_KEY:}") private String secret;
    @Value("${SMS_PROFILE_ID:0}") private long owner;

    @Transactional
    @PostMapping(value="/api/transactions/sms", consumes="text/plain")
    public ResponseEntity<String> receive(@RequestHeader(value="x-api-key", defaultValue="") String key,
                                           @RequestBody byte[] body) throws java.security.NoSuchAlgorithmException {
        if (secret.isBlank() || !MessageDigest.isEqual(secret.getBytes(UTF_8), key.getBytes(UTF_8)))
            return ResponseEntity.status(401).build();
        String text = new String(body, UTF_8).strip();
        if (text.isBlank() || text.length() > 2048) return ResponseEntity.badRequest().build();
        BankSms sms = BankSms.parse(text);
        if (sms == null) return ResponseEntity.ok("ignored");

        // Serialize retries across application instances for the configured account.
        ProfileEntity profile = db.find(ProfileEntity.class, owner, LockModeType.PESSIMISTIC_WRITE);
        if (profile == null || !Boolean.TRUE.equals(profile.getIsActive()))
            return ResponseEntity.status(503).build();
        String fingerprint = sms.reference() != null ? "ref:" + sms.reference()
            : HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(text.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").getBytes(UTF_8)));
        if (receipts.existsByOwnerIdAndFingerprint(owner, fingerprint)) return ResponseEntity.ok("duplicate");
        SmsReceipt receipt = receipts.save(new SmsReceipt(owner, fingerprint, text, sms));
        boolean income = "income".equals(sms.type());
        if (!sms.complete()) return ResponseEntity.accepted().body("needs review");
        CategoryEntity category = categories.resolve(profile, sms, text);
        String name = sms.name() != null ? sms.name() : (income ? "Bank credit" : "Bank debit");

        Long entry = income
            ? incomes.save(IncomeEntity.builder().profile(profile).category(category).icon(category.getIcon())
                .amount(sms.amount()).name(name).date(sms.date()).build()).getId()
            : expenses.save(ExpenseEntity.builder().profile(profile).category(category).icon(category.getIcon())
                .amount(sms.amount()).name(name).date(sms.date()).build()).getId();
        receipt.resolve(sms.type(), entry);
        return ResponseEntity.status(201).body("saved");
    }
}
