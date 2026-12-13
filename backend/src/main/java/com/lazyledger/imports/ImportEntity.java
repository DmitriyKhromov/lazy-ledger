package com.lazyledger.imports;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Entity
@Table(name = "imports")
public class ImportEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "account_id", nullable = false, updatable = false)
    private UUID accountId;

    @Column(name = "file_name", nullable = false, length = 255)
    private String fileName;

    @Column(name = "period_from", nullable = false)
    private LocalDate periodFrom;

    @Column(name = "period_to", nullable = false)
    private LocalDate periodTo;

    @Column(name = "total_rows", nullable = false)
    private int totalRows;

    @Column(nullable = false)
    private int imported;

    @Column(name = "skipped_duplicates", nullable = false)
    private int skippedDuplicates;

    @Column(name = "categorized_by_rules", nullable = false)
    private int categorizedByRules;

    @Column(name = "unmatched_existing", nullable = false)
    private int unmatchedExisting;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);

    protected ImportEntity() {
    }

    public ImportEntity(UUID userId, UUID accountId, String fileName, LocalDate periodFrom, LocalDate periodTo,
                        int totalRows, int imported, int skippedDuplicates, int unmatchedExisting) {
        this.userId = userId;
        this.accountId = accountId;
        this.fileName = fileName;
        this.periodFrom = periodFrom;
        this.periodTo = periodTo;
        this.totalRows = totalRows;
        this.imported = imported;
        this.skippedDuplicates = skippedDuplicates;
        this.unmatchedExisting = unmatchedExisting;
    }

    public UUID getId() {
        return id;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public String getFileName() {
        return fileName;
    }

    public LocalDate getPeriodFrom() {
        return periodFrom;
    }

    public LocalDate getPeriodTo() {
        return periodTo;
    }

    public int getTotalRows() {
        return totalRows;
    }

    public int getImported() {
        return imported;
    }

    public int getSkippedDuplicates() {
        return skippedDuplicates;
    }

    public int getCategorizedByRules() {
        return categorizedByRules;
    }

    public int getUnmatchedExisting() {
        return unmatchedExisting;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
