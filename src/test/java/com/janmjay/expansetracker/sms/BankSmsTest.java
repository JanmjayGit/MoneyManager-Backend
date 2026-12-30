package com.janmjay.expansetracker.sms;

import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import java.math.BigDecimal;
import static org.junit.jupiter.api.Assertions.*;

class BankSmsTest {
    @Test void debit() {
        assertEquals(new BankSms("expense", new BigDecimal("1245.50"), "City Market",
            LocalDate.of(2026,12,30), "AB123456"),
            BankSms.parse("A/c XX123 debited INR 1,245.50 to City Market on 30-Dec-26 UPI Ref No: ab123456. Avl Bal Rs.600"));
    }
    @Test void credit() {
        assertEquals(new BankSms("income", new BigDecimal("250"), "Mira",
            LocalDate.of(2026,12,30), "987654"),
            BankSms.parse("₹250 credited from Mira on 30/12/2026 UTR 987654"));
    }
    @Test void parties() {
        assertEquals("shop@bank", BankSms.parse("Rs 50 debited to VPA shop@bank on 30/12/26").name());
        assertEquals("Acme Ltd", BankSms.parse("Rs 50 credited Sender: Acme Ltd on 30/12/26").name());
    }
    @Test void ignore() {
        for (String prefix : new String[]{"OTP", "Payment failed", "Request", "Not", "Will be"})
            assertNull(BankSms.parse(prefix + " debited Rs.50"));
    }
    @Test void review() {
        assertFalse(BankSms.parse("Debited Rs 40 on 31/02/26").complete());
        assertNull(BankSms.parse("Debited. Avl Bal Rs 900").amount());
        assertNull(BankSms.parse("Debited Rs 10 credited Rs 20").type());
    }
}
