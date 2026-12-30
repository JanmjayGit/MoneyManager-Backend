package com.janmjay.expansetracker.sms;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
import java.util.*;

public interface SmsReceipts extends JpaRepository<SmsReceipt,Long> {
    boolean existsByOwnerIdAndFingerprint(long owner, String fingerprint);
    List<SmsReceipt> findByOwnerIdAndEntryIdIsNullOrderByIdDesc(long owner);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<SmsReceipt> findByIdAndOwnerIdAndEntryIdIsNull(Long id, long owner);
}
