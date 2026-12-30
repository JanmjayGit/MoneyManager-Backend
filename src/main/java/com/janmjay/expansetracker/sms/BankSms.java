package com.janmjay.expansetracker.sms;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.DateTimeException;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.regex.Pattern;

public record BankSms(String type, BigDecimal amount, String name, LocalDate date, String reference) {
    private static final Pattern IGNORE = Pattern.compile(
        "(?i)\\b(otps?|one[ -]?time (?:password|code|pin)|fail(?:ed|s)?|failure|unsuccessful|declined|rejected|request(?:s|ed|ing)?|pending|collect|cancell?ed|will be|to be|could not be|may be|would be|wasn.t|hasn.t been|not (?:been )?(?:debited|credited))\\b");
    private static final Pattern MONEY = Pattern.compile(
        "(?i)(?:₹|\\bINR|\\bRs\\.?)\\s*((?:\\d{1,3}(?:,\\d{2})*,\\d{3}|\\d+)(?:\\.\\d{1,2})?)(?!\\d|[.,]\\d)");
    private static final Pattern DATE = Pattern.compile(
        "\\b(\\d{1,2})[-/ ](\\d{1,2}|[a-zA-Z]{3})[-/ ](\\d{4}|\\d{2})\\b");
    private static final Pattern REF = Pattern.compile(
        "(?i)\\b(?:ref(?:erence)?|utr|txn|transaction)(?:\\s*(?:no\\.?|id|number))?[ .:#/-]*((?=[a-z0-9-]*\\d)[a-z0-9-]{4,64})\\b");
    private static final Pattern PARTY = Pattern.compile(
        "(?i)\\b(?:to|at|from|by|towards|payee|sender)\\s*[:=-]?\\s+(?!a/c|acct|account|your|upi\\b|vpa\\b|rs\\b|inr\\b|[x*]{2})([a-z][\\w .@&/-]{0,99}?)(?=\\s+(?:on|via|using|upi|ref|reference|utr|txn|avl|available|balance|bal|from|to|for|dated|debited|credited)\\b|[,;:(]|\\.\\s|$)");

    private static final Pattern VPA = Pattern.compile(
        "(?i)\\b(?:vpa|upi id|upi)[: /]+([a-z0-9._-]+@[a-z0-9.-]+)");

    public static BankSms parse(String raw) {
        String text = raw.strip().replaceAll("\\s+", " ");
        if (IGNORE.matcher(text).find()) return null;
        boolean debit = Pattern.compile("(?i)\\bdebited\\b").matcher(text).find();
        boolean credit = Pattern.compile("(?i)\\bcredited\\b").matcher(text).find();
        if (!debit && !credit) return null;
        var money = MONEY.matcher(text.split("(?i)\\b(?:avl|available|bal|balance)\\b", 2)[0]);
        BigDecimal amount = money.find() ? new BigDecimal(money.group(1).replace(",", "")) : null;
        if (amount != null && (amount.signum() <= 0 || amount.precision() - amount.scale() > 17 || money.find())) amount = null;
        var ref = REF.matcher(text);
        String reference = ref.find() ? ref.group(1).toUpperCase(Locale.ROOT) : null;
        var party = PARTY.matcher(text);
        String name = party.find() ? party.group(1).strip().replaceFirst("\\.$", "") : null;
        if (name != null && party.find()) name = null;
        if (name == null) {
            var vpa = VPA.matcher(text);
            if (vpa.find()) {
                name = vpa.group(1).replaceFirst("\\.$", "");
                if (vpa.find()) name = null;
            }
        }
        LocalDate date = null;
        var when = DATE.matcher(text);
        if (when.find()) {
            try {
                String month = when.group(2).toLowerCase(Locale.ENGLISH);
                int m = month.length() == 3
                    ? DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)
                        .parse(Character.toUpperCase(month.charAt(0)) + month.substring(1)).get(java.time.temporal.ChronoField.MONTH_OF_YEAR)
                    : Integer.parseInt(month);
                int year = Integer.parseInt(when.group(3)) + (when.group(3).length() == 2 ? 2000 : 0);
                date = LocalDate.of(year, m, Integer.parseInt(when.group(1)));
                if (when.find()) date = null;
            } catch (DateTimeException ignored) {
                // Leave invalid dates blank for review.
            }
        }
        return new BankSms(debit == credit ? null : debit ? "expense" : "income", amount, name, date, reference);
    }

    public boolean complete() {
        return type != null && amount != null && date != null;
    }
}
