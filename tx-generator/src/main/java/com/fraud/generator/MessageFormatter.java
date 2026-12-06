package com.fraud.generator;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/** Serializza una Tx nei due formati bancari: ISO 8583 (carte) e ISO 20022 pacs.008 (bonifici SEPA), entrambi in JSON. */
public final class MessageFormatter {

    public record Message(String topic, String key, String json) {
    }

    private static final DateTimeFormatter DE7 = DateTimeFormatter.ofPattern("MMddHHmmss").withZone(ZoneOffset.UTC);
    private final ObjectMapper mapper = new ObjectMapper();
    private final AtomicLong stan = new AtomicLong();
    private final String topicCard;
    private final String topicSepa;

    public MessageFormatter(String topicCard, String topicSepa) {
        this.topicCard = topicCard;
        this.topicSepa = topicSepa;
    }

    public Message format(Tx tx, String txId) {
        try {
            return tx.kind() == Tx.Kind.SEPA
                    ? new Message(topicSepa, tx.customer().id(), mapper.writeValueAsString(pacs008(tx, txId)))
                    : new Message(topicCard, tx.customer().id(), mapper.writeValueAsString(iso8583(tx, txId)));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    Map<String, Object> iso8583(Tx tx, String txId) {
        long n = stan.incrementAndGet();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("mti", "0100");
        m.put("de2", tx.customer().maskedPan());
        m.put("de3", tx.kind() == Tx.Kind.ATM ? "010000" : "000000");
        m.put("de4", String.format("%012d", tx.amount().movePointRight(2).longValueExact()));
        m.put("de7", DE7.format(tx.ts()));
        m.put("de11", String.format("%06d", n % 1_000_000));
        m.put("de18", tx.mcc());
        m.put("de22", tx.entryMode());
        m.put("de37", String.format("%012d", n));
        m.put("de41", "TRM" + String.format("%05d", Math.abs(tx.merchantName().hashCode()) % 100000));
        m.put("de42", String.format("%-15s", "MID" + Math.abs(tx.merchantName().hashCode())).substring(0, 15));
        m.put("de43", de43(tx));
        m.put("de49", "978");

        Map<String, Object> ext = new LinkedHashMap<>();
        ext.put("txId", txId);
        ext.put("customerId", tx.customer().id());
        if (tx.deviceId() != null) {
            ext.put("deviceId", tx.deviceId());
        }
        if (tx.ip() != null) {
            ext.put("ipAddress", tx.ip());
            ext.put("ipCountry", tx.ipCountry());
        }
        ext.put("sca", tx.sca());
        ext.put("testLabel", tx.label());
        m.put("ext", ext);
        return m;
    }

    /** DE43: nome esercente (22) + citta' (13) + paese ISO alpha-3 (3) = 38 caratteri. */
    static String de43(Tx tx) {
        return fit(tx.merchantName(), 22) + fit(tx.city(), 13) + Locale.of("", tx.country()).getISO3Country();
    }

    private static String fit(String s, int width) {
        return s.length() >= width ? s.substring(0, width) : String.format("%-" + width + "s", s);
    }

    Map<String, Object> pacs008(Tx tx, String txId) {
        Map<String, Object> hdr = new LinkedHashMap<>();
        hdr.put("MsgId", "MSG-" + txId);
        hdr.put("CreDtTm", tx.ts().toString());
        hdr.put("NbOfTxs", "1");

        Map<String, Object> amt = new LinkedHashMap<>();
        amt.put("Ccy", tx.currency());
        amt.put("value", tx.amount().toPlainString());

        Map<String, Object> info = new LinkedHashMap<>();
        info.put("PmtId", Map.of("EndToEndId", "E2E-" + txId, "TxId", txId));
        info.put("IntrBkSttlmAmt", amt);
        info.put("ChrgBr", "SLEV");
        info.put("Dbtr", Map.of("Nm", tx.customer().name()));
        info.put("DbtrAcct", Map.of("Id", Map.of("IBAN", tx.customer().iban())));
        info.put("Cdtr", Map.of("Nm", tx.beneficiaryName()));
        info.put("CdtrAcct", Map.of("Id", Map.of("IBAN", tx.beneficiaryIban())));

        Map<String, Object> env = new LinkedHashMap<>();
        env.put("customerId", tx.customer().id());
        env.put("deviceId", tx.deviceId());
        env.put("ipAddress", tx.ip());
        env.put("ipCountry", tx.ipCountry());
        env.put("sca", tx.sca());
        if (tx.credentialChangedAt() != null) {
            env.put("credentialChangedAt", tx.credentialChangedAt().toString());
        }
        env.put("testLabel", tx.label());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("GrpHdr", hdr);
        body.put("CdtTrfTxInf", info);
        body.put("SplmtryData", Map.of("Envlp", env));
        return Map.of("Document", Map.of("FIToFICstmrCdtTrf", body));
    }
}
