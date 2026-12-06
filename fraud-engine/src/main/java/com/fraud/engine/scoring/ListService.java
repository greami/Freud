package com.fraud.engine.scoring;

import com.fraud.engine.model.Transaction;
import com.fraud.engine.persistence.ListEntryEntity;
import com.fraud.engine.persistence.Repositories.ListEntryRepository;
import jakarta.annotation.PostConstruct;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.Set;

/** Blacklist/whitelist in cache (ricaricata ogni 10 s e a ogni modifica). Tipi: PAN, IBAN, IP, MERCHANT, DEVICE, CUSTOMER. */
@Service
public class ListService {

    private final ListEntryRepository repo;
    private volatile Set<String> black = Set.of();
    private volatile Set<String> white = Set.of();

    public ListService(ListEntryRepository repo) {
        this.repo = repo;
    }

    @PostConstruct
    @Scheduled(fixedDelay = 10_000)
    public void refresh() {
        Set<String> b = new HashSet<>();
        Set<String> w = new HashSet<>();
        for (ListEntryEntity e : repo.findAll()) {
            ("BLACKLIST".equals(e.listType) ? b : w).add(e.entryType + ":" + e.value);
        }
        black = b;
        white = w;
    }

    /** @return la chiave che corrisponde (es. "IBAN:IT60...") oppure {@code null}. */
    public String blacklisted(Transaction t) {
        return match(black, t);
    }

    public String whitelisted(Transaction t) {
        return match(white, t);
    }

    private static String match(Set<String> set, Transaction t) {
        if (set.isEmpty()) {
            return null;
        }
        for (String k : new String[]{
                "PAN:" + t.maskedPan(), "IBAN:" + t.beneficiaryIban(), "IP:" + t.ipAddress(),
                "MERCHANT:" + t.merchantName(), "DEVICE:" + t.deviceId(), "CUSTOMER:" + t.customerId()}) {
            if (set.contains(k)) {
                return k;
            }
        }
        return null;
    }
}
