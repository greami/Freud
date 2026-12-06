package com.fraud.engine.api;

import com.fraud.engine.persistence.AlertEntity;
import com.fraud.engine.persistence.AuditEntity;
import com.fraud.engine.persistence.ListEntryEntity;
import com.fraud.engine.persistence.Repositories.AlertRepository;
import com.fraud.engine.persistence.Repositories.AuditRepository;
import com.fraud.engine.persistence.Repositories.ListEntryRepository;
import com.fraud.engine.persistence.Repositories.RuleHitRepository;
import com.fraud.engine.persistence.Repositories.TransactionRepository;
import com.fraud.engine.persistence.RuleHitEntity;
import com.fraud.engine.persistence.TransactionEntity;
import com.fraud.engine.scoring.ListService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/alerts")
public class AlertController {

    public record Resolve(@NotBlank @Pattern(regexp = "CONFIRMED_FRAUD|FALSE_POSITIVE") String outcome,
                          String note, boolean addToBlacklist) {
    }

    public record AlertView(AlertEntity alert, TransactionEntity transaction) {
    }

    public record Detail(AlertEntity alert, TransactionEntity transaction, List<RuleHitEntity> hits,
                         List<TransactionEntity> customerHistory) {
    }

    public record PageView(List<AlertView> content, long total, int page, int size) {
    }

    private static final Set<String> OPEN = Set.of("NEW", "IN_REVIEW");

    private final AlertRepository alerts;
    private final TransactionRepository transactions;
    private final RuleHitRepository hits;
    private final ListEntryRepository lists;
    private final AuditRepository audit;
    private final ListService listService;

    public AlertController(AlertRepository alerts, TransactionRepository transactions, RuleHitRepository hits,
                           ListEntryRepository lists, AuditRepository audit, ListService listService) {
        this.alerts = alerts;
        this.transactions = transactions;
        this.hits = hits;
        this.lists = lists;
        this.audit = audit;
        this.listService = listService;
    }

    @GetMapping
    public PageView list(@RequestParam(required = false) String status,
                         @RequestParam(defaultValue = "0") int page,
                         @RequestParam(defaultValue = "20") int size) {
        PageRequest pr = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100), Sort.by(Sort.Direction.DESC, "createdAt"));
        Page<AlertEntity> p = status == null || status.isBlank() ? alerts.findAll(pr) : alerts.findByStatus(status, pr);
        Map<String, TransactionEntity> txs = transactions.findAllById(p.getContent().stream().map(a -> a.transactionId).toList())
                .stream().collect(Collectors.toMap(t -> t.id, Function.identity()));
        return new PageView(p.getContent().stream().map(a -> new AlertView(a, txs.get(a.transactionId))).toList(),
                p.getTotalElements(), p.getNumber(), p.getSize());
    }

    @GetMapping("/{id}")
    public Detail detail(@PathVariable long id) {
        AlertEntity a = alerts.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        TransactionEntity t = transactions.findById(a.transactionId).orElseThrow();
        return new Detail(a, t, hits.findByTransactionIdOrderByContributionDesc(t.id),
                transactions.findTop20ByCustomerIdOrderByTxTimeDesc(t.customerId));
    }

    @PostMapping("/{id}/assign")
    @Transactional
    public AlertEntity assign(@PathVariable long id, Authentication auth) {
        AlertEntity a = alerts.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        requireOpen(a);
        a.status = "IN_REVIEW";
        a.assignedTo = auth.getName();
        a.updatedAt = Instant.now();
        audit(auth, "ALERT_ASSIGN", "alert " + id);
        return a;
    }

    @PostMapping("/{id}/resolve")
    @Transactional
    public AlertEntity resolve(@PathVariable long id, @Valid @RequestBody Resolve body, Authentication auth) {
        AlertEntity a = alerts.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        requireOpen(a);
        a.status = body.outcome();
        a.resolvedBy = auth.getName();
        a.note = body.note() != null && body.note().length() > 1000 ? body.note().substring(0, 1000) : body.note();
        a.updatedAt = Instant.now();
        audit(auth, "ALERT_" + body.outcome(), "alert " + id + " tx " + a.transactionId);

        if (body.addToBlacklist() && "CONFIRMED_FRAUD".equals(body.outcome())) {
            TransactionEntity t = transactions.findById(a.transactionId).orElseThrow();
            if (t.beneficiaryIban != null) {
                addToBlacklist("IBAN", t.beneficiaryIban, "Frode confermata alert " + id, auth.getName());
            } else if (t.maskedPan != null) {
                addToBlacklist("PAN", t.maskedPan, "Frode confermata alert " + id, auth.getName());
            }
            audit(auth, "BLACKLIST_ADD", "da alert " + id);
        }
        return a;
    }

    private void addToBlacklist(String type, String value, String reason, String user) {
        if (lists.findByListTypeAndEntryTypeAndValue("BLACKLIST", type, value).isPresent()) {
            return;
        }
        ListEntryEntity e = new ListEntryEntity();
        e.listType = "BLACKLIST";
        e.entryType = type;
        e.value = value;
        e.reason = reason;
        e.createdBy = user;
        e.createdAt = Instant.now();
        lists.save(e);
        listService.refresh();
    }

    private static void requireOpen(AlertEntity a) {
        if (!OPEN.contains(a.status)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Alert gia' chiuso: " + a.status);
        }
    }

    private void audit(Authentication auth, String action, String details) {
        AuditEntity e = new AuditEntity();
        e.ts = Instant.now();
        e.actor = auth.getName();
        e.action = action;
        e.details = details;
        audit.save(e);
    }
}
