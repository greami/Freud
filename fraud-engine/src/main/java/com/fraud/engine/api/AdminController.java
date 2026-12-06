package com.fraud.engine.api;

import com.fraud.engine.persistence.AuditEntity;
import com.fraud.engine.persistence.ListEntryEntity;
import com.fraud.engine.persistence.Repositories.AuditRepository;
import com.fraud.engine.persistence.Repositories.ListEntryRepository;
import com.fraud.engine.persistence.Repositories.RuleConfigRepository;
import com.fraud.engine.persistence.Repositories.RuleHitRepository;
import com.fraud.engine.persistence.Repositories.TransactionRepository;
import com.fraud.engine.persistence.RuleConfigEntity;
import com.fraud.engine.persistence.RuleHitEntity;
import com.fraud.engine.persistence.TransactionEntity;
import com.fraud.engine.scoring.ListService;
import com.fraud.engine.scoring.RuleConfigService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api")
public class AdminController {

    public record RuleUpdate(boolean enabled,
                             @DecimalMin("0") @DecimalMax("5") double weight,
                             double threshold1, double threshold2) {
    }

    public record ListInput(@NotBlank @Pattern(regexp = "BLACKLIST|WHITELIST") String listType,
                            @NotBlank @Pattern(regexp = "PAN|IBAN|IP|MERCHANT|DEVICE|CUSTOMER") String entryType,
                            @NotBlank String value, String reason) {
    }

    public record TransactionDetail(TransactionEntity transaction, List<RuleHitEntity> hits) {
    }

    private final RuleConfigRepository rules;
    private final RuleConfigService ruleConfigService;
    private final ListEntryRepository lists;
    private final ListService listService;
    private final TransactionRepository transactions;
    private final RuleHitRepository hits;
    private final AuditRepository audit;

    public AdminController(RuleConfigRepository rules, RuleConfigService ruleConfigService, ListEntryRepository lists,
                           ListService listService, TransactionRepository transactions, RuleHitRepository hits,
                           AuditRepository audit) {
        this.rules = rules;
        this.ruleConfigService = ruleConfigService;
        this.lists = lists;
        this.listService = listService;
        this.transactions = transactions;
        this.hits = hits;
        this.audit = audit;
    }

    @GetMapping("/rules")
    public List<RuleConfigEntity> rules() {
        return rules.findAll().stream().sorted((a, b) -> a.code.compareTo(b.code)).toList();
    }

    @PutMapping("/rules/{code}")
    public RuleConfigEntity updateRule(@PathVariable String code, @Valid @RequestBody RuleUpdate body, Authentication auth) {
        RuleConfigEntity e = rules.findById(code).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        e.enabled = body.enabled();
        e.weight = body.weight();
        e.threshold1 = body.threshold1();
        e.threshold2 = body.threshold2();
        rules.save(e);
        ruleConfigService.refresh();
        log(auth, "RULE_UPDATE", code + " enabled=" + e.enabled + " weight=" + e.weight + " t1=" + e.threshold1 + " t2=" + e.threshold2);
        return e;
    }

    @GetMapping("/lists")
    public List<ListEntryEntity> lists() {
        return lists.findAll();
    }

    @PostMapping("/lists")
    public ListEntryEntity addToList(@Valid @RequestBody ListInput body, Authentication auth) {
        if (lists.findByListTypeAndEntryTypeAndValue(body.listType(), body.entryType(), body.value()).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Voce gia' presente");
        }
        ListEntryEntity e = new ListEntryEntity();
        e.listType = body.listType();
        e.entryType = body.entryType();
        e.value = body.value();
        e.reason = body.reason();
        e.createdBy = auth.getName();
        e.createdAt = Instant.now();
        lists.save(e);
        listService.refresh();
        log(auth, "LIST_ADD", body.listType() + " " + body.entryType() + ":" + body.value());
        return e;
    }

    @DeleteMapping("/lists/{id}")
    public void removeFromList(@PathVariable long id, Authentication auth) {
        lists.deleteById(id);
        listService.refresh();
        log(auth, "LIST_REMOVE", "id " + id);
    }

    @GetMapping("/transactions")
    public List<TransactionEntity> recent(@RequestParam(defaultValue = "0") int page,
                                          @RequestParam(defaultValue = "50") int size) {
        return transactions.findAllByOrderByTxTimeDesc(PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 200))).getContent();
    }

    @GetMapping("/transactions/{id}")
    public TransactionDetail transaction(@PathVariable String id) {
        TransactionEntity t = transactions.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        return new TransactionDetail(t, hits.findByTransactionIdOrderByContributionDesc(id));
    }

    private void log(Authentication auth, String action, String details) {
        AuditEntity e = new AuditEntity();
        e.ts = Instant.now();
        e.actor = auth.getName();
        e.action = action;
        e.details = details;
        audit.save(e);
    }
}
