package com.fraud.engine.parser;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fraud.engine.model.Channel;
import com.fraud.engine.model.Transaction;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Currency;

/**
 * Messaggio di autorizzazione carta ISO 8583 (MTI 0100/0200) serializzato in JSON, un campo "deN" per Data Element.
 * Campi usati: DE2 PAN (mascherato), DE3 processing code, DE4 importo in unita' minori, DE7 data/ora UTC (MMddHHmmss),
 * DE11 STAN, DE18 MCC, DE22 POS entry mode, DE37 RRN, DE41 terminale, DE42 merchant, DE43 nome(22)+citta'(13)+paese alpha-3(3),
 * DE49 valuta numerica. Il blocco "ext" porta dati di arricchimento lato issuer (cliente, device, IP, paese dell'IP, SCA).
 */
@Component
public class Iso8583Parser {

    private static final DateTimeFormatter DE7 = DateTimeFormatter.ofPattern("MMddHHmmss");

    private final ObjectMapper mapper;
    private final Clock clock;

    public Iso8583Parser(ObjectMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    public Transaction parse(String json) {
        try {
            JsonNode root = mapper.readTree(json);
            String mti = req(root, "mti");
            if (!mti.equals("0100") && !mti.equals("0200")) {
                throw new InvalidMessageException("MTI non supportato: " + mti);
            }
            JsonNode ext = root.path("ext");
            Currency currency = IsoCodes.currencyByNumeric(req(root, "de49"));
            BigDecimal amount = new BigDecimal(req(root, "de4"))
                    .movePointLeft(currency.getDefaultFractionDigits());
            String de43 = req(root, "de43");
            if (de43.length() < 38) {
                throw new InvalidMessageException("DE43 troppo corto: " + de43);
            }
            String merchantName = de43.substring(0, 22).trim();
            String country = IsoCodes.alpha2(de43.substring(35, 38));
            String mcc = req(root, "de18");
            String entry = req(root, "de22");
            String processingCode = req(root, "de3");

            Channel channel;
            if (processingCode.startsWith("01") || "6011".equals(mcc)) {
                channel = Channel.ATM;
            } else if (entry.startsWith("81")) {
                channel = Channel.CARD_ECOM;
            } else {
                channel = Channel.CARD_POS;
            }

            // Per il card-not-present il merchant non dice dove si trova il titolare: si usa il paese dell'IP.
            if (channel == Channel.CARD_ECOM && ext.hasNonNull("ipCountry")) {
                country = ext.get("ipCountry").asText();
            }

            String id = ext.hasNonNull("txId") ? ext.get("txId").asText() : req(root, "de37") + "-" + req(root, "de11");
            return new Transaction(
                    id, channel, "ISO8583", req(ext, "customerId"), req(root, "de2"),
                    amount, IsoCodes.toEur(amount, currency.getCurrencyCode()), currency.getCurrencyCode(),
                    country, merchantName, mcc, text(root, "de41"),
                    text(ext, "deviceId"), text(ext, "ipAddress"), null, null,
                    ext.path("sca").asBoolean(false), parseDe7(req(root, "de7")), null,
                    text(ext, "testLabel"));
        } catch (InvalidMessageException e) {
            throw e;
        } catch (Exception e) {
            throw new InvalidMessageException("Messaggio ISO 8583 non valido: " + e.getMessage(), e);
        }
    }

    private Instant parseDe7(String de7) {
        Instant now = clock.instant();
        int year = now.atZone(ZoneOffset.UTC).getYear();
        Instant t = LocalDateTime.parse(year + de7, DateTimeFormatter.ofPattern("yyyyMMddHHmmss")).toInstant(ZoneOffset.UTC);
        // Il DE7 non contiene l'anno: a cavallo di capodanno un valore "nel futuro" appartiene all'anno precedente.
        if (t.isAfter(now.plusSeconds(86400))) {
            t = LocalDateTime.parse((year - 1) + de7, DateTimeFormatter.ofPattern("yyyyMMddHHmmss")).toInstant(ZoneOffset.UTC);
        }
        return t;
    }

    private static String req(JsonNode n, String field) {
        JsonNode v = n.get(field);
        if (v == null || v.isNull() || v.asText().isBlank()) {
            throw new InvalidMessageException("Campo obbligatorio mancante: " + field);
        }
        return v.asText();
    }

    private static String text(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return v == null || v.isNull() ? null : v.asText();
    }
}
