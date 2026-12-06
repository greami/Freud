package com.fraud.engine.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public final class Repositories {
    private Repositories() {
    }

    public interface TransactionRepository extends JpaRepository<TransactionEntity, String> {
        List<TransactionEntity> findTop20ByCustomerIdOrderByTxTimeDesc(String customerId);

        Page<TransactionEntity> findAllByOrderByTxTimeDesc(Pageable pageable);
    }

    public interface RuleHitRepository extends JpaRepository<RuleHitEntity, Long> {
        List<RuleHitEntity> findByTransactionIdOrderByContributionDesc(String transactionId);
    }

    public interface AlertRepository extends JpaRepository<AlertEntity, Long> {
        Page<AlertEntity> findByStatus(String status, Pageable pageable);
    }

    public interface RuleConfigRepository extends JpaRepository<RuleConfigEntity, String> {
    }

    public interface ListEntryRepository extends JpaRepository<ListEntryEntity, Long> {
        Optional<ListEntryEntity> findByListTypeAndEntryTypeAndValue(String listType, String entryType, String value);
    }

    public interface AuditRepository extends JpaRepository<AuditEntity, Long> {
    }

    public interface UserRepository extends JpaRepository<UserEntity, String> {
    }
}
