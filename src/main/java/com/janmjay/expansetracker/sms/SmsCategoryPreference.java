package com.janmjay.expansetracker.sms;

import com.janmjay.expansetracker.entity.CategoryEntity;
import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

@Entity
@Table(name="sms_category_preferences", uniqueConstraints =
    @UniqueConstraint(columnNames={"owner_id", "kind", "party"}))
class SmsCategoryPreference {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY)
    private Long id;
    @Column(name="owner_id", nullable=false)
    long ownerId;
    @Column(nullable=false, length=8)
    String kind;
    @Column(nullable=false)
    String party;
    @ManyToOne(optional=false)
    @OnDelete(action=OnDeleteAction.CASCADE)
    CategoryEntity category;

    protected SmsCategoryPreference() {}

    SmsCategoryPreference(long owner, String kind, String party) {
        this.ownerId = owner;
        this.kind = kind;
        this.party = party;
    }
}
