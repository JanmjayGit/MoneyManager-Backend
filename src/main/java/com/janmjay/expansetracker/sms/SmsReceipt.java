package com.janmjay.expansetracker.sms;

import jakarta.persistence.*;
import lombok.Getter;
import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Getter
@Table(name="sms_receipts", uniqueConstraints=@UniqueConstraint(columnNames={"owner_id","fingerprint"}))
public class SmsReceipt {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY)
    private Long id;
    @Column(name="owner_id")
    private long ownerId;
    private String fingerprint;
    @Column(length=2048)
    private String message;
    private String type;
    private String name;
    private String reference;
    private BigDecimal amount;
    private LocalDate date;
    private Long entryId;

    protected SmsReceipt() {}

    SmsReceipt(long owner, String fingerprint, String text, BankSms parsed) {
        ownerId = owner;
        this.fingerprint = fingerprint;
        message = text;
        type = parsed.type();
        name = parsed.name();
        reference = parsed.reference();
        date = parsed.date();
        amount = parsed.amount();
    }

    public void resolve(String kind, Long entry) {
        type = kind;
        entryId = entry;
        message = null;
    }
}
