package com.karan.trueup.tenant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "tenants")
public class Tenant {

    /** Used when nobody says where the business is. Existing callers were all US businesses. */
    public static final String DEFAULT_COUNTRY = "US";

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, length = 200)
    private String name;

    /** ISO 3166-1 alpha-2, for example IN. Decides the currency and how bank statement dates are read. */
    @Column(nullable = false, length = 2, updatable = false)
    private String country = DEFAULT_COUNTRY;

    /** Indian GST registration number. Optional, and only meaningful for Indian businesses. */
    @Column(length = 15)
    private String gstin;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected Tenant() {
        // required by JPA
    }

    public Tenant(String name) {
        this(name, DEFAULT_COUNTRY);
    }

    public Tenant(String name, String country) {
        this.name = name;
        this.country = country;
    }

    public UUID getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public void rename(String name) {
        this.name = name;
    }

    public String getCountry() {
        return country;
    }

    public String getGstin() {
        return gstin;
    }

    public void setGstin(String gstin) {
        this.gstin = gstin;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
