package com.fraud.engine.parser;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fraud.engine.model.Channel;
import com.fraud.engine.model.Transaction;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Bonifico SEPA ISO 20022 pacs.008.001 (FIToFICustomerCreditTransfer) in JSON, struttura semplificata:
 * Document/FIToFICstmrCdtTrf/{GrpHdr, CdtTrfTxInf}. I dati di canale (cliente, device, IP, SCA, cambio credenziali)
 * viaggiano in SplmtryData/Envlp come previsto dallo standard per le estensioni.
 */
@Component
public class Iso20022Parser {

    private final ObjectMapper mapper;

    public Iso20022Parser(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public Transaction parse(String json) {
        try {
            JsonNode msg = mapper.readTree(json).at("/Document/FIToFICstmrCdtTrf");
            if (msg.isMissingNode()) {
                throw new InvalidMessageException("Document/FIToFICstmrCdtTrf assente");
            }
            JsonNode hdr = msg.path("GrpHdr");
            JsonNode tx = msg.path("CdtTrfTxInf");
            JsonNode env = msg.at("/SplmtryData/Envlp");

            String currency = req(tx, "/IntrBkSttlmAmt/Ccy");
            BigDecimal amount = new BigDecimal(req(tx, "/IntrBkSttlmAmt/value"));
            String iban = req(tx, "/CdtrAcct/Id/IBAN");
            String id = req(tx, "/PmtId/TxId");
            String ipCountry = text(env, "/ipCountry");
            String changed = text(env, "/credentialChangedAt");

            return new Transaction(
                    id, Channel.SEPA_CREDIT_TRANSFER, "ISO20022", req(env, "/customerId"),
                    req(tx, "/DbtrAcct/Id/IBAN"), amount, IsoCodes.toEur(amount, currency), currency,
                    ipCountry, null, null, null,
                    text(env, "/deviceId"), text(env, "/ipAddress"), iban, text(tx, "/Cdtr/Nm"),
                    env.path("sca").asBoolean(false), Instant.parse(req(hdr, "/CreDtTm")),
                    changed == null ? null : Instant.parse(changed), text(env, "/testLabel"));
        } catch (InvalidMessageException e) {
            throw e;
        } catch (Exception e) {
            throw new InvalidMessageException("Messaggio ISO 20022 non valido: " + e.getMessage(), e);
        }
    }

    private static String req(JsonNode n, String pointer) {
        String v = text(n, pointer);
        if (v == null || v.isBlank()) {
            throw new InvalidMessageException("Campo obbligatorio mancante: " + pointer);
        }
        return v;
    }

    private static String text(JsonNode n, String pointer) {
        JsonNode v = n.at(pointer);
        return v.isMissingNode() || v.isNull() ? null : v.asText();
    }
}
