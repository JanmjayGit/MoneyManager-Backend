package com.janmjay.expansetracker.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

@Entity
@Table(name = "tbl_profiles")
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class ProfileEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private long id;
    private String fullName;

    @Column(unique = true)
    private String email;
    private String password;
    private Integer sessionVersion;
    @Column(unique = true, length = 64)
    private String resetTokenHash;
    private java.time.Instant resetExpiresAt;

    public int sessionVersion() {
        return sessionVersion == null ? 0 : sessionVersion;
    }
    private String profileImageUrl;

    @Column(updatable = false)
    @CreationTimestamp
    private LocalDateTime createdAt;

    @UpdateTimestamp
    private LocalDateTime updatedAt;

//    @Column(name = "is_active", columnDefinition = "TINYINT(1)")
    private Boolean isActive;
    private String activationToken;

    @PrePersist
    public void prePersist(){  //This is a JPA lifecycle callback method used to automatically set the isActive field before the entity is saved (persisted) to the database for the first time.
        if(this.isActive == null){
            isActive = false;
        }
    }
}

