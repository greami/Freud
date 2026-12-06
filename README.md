# Fraud – Piattaforma antifrode bancaria

Sistema dimostrativo di rilevazione frodi su transazioni bancarie. Ogni componente gira in un container Docker separato.

```
tx-generator ──► Kafka ──► fraud-engine ──► Postgres
 (simulatore)   transactions.card           │  ▲
                transactions.sepa           │  └── Redis (profili/velocity)
                transactions.dlq ◄──────────┤
                fraud.decisions ◄───────────┘
                                   fraud-ui (React/nginx) ──► /api ──► fraud-engine
                          Prometheus + Grafana, Kafka UI, Schema Registry
```

## Avvio

```bash
docker compose up -d --build
```

Il generatore esegue prima un *warm-up* (20.000 transazioni storiche per costruire i profili dei clienti), poi produce traffico live.

| Servizio | URL (host) | Note |
|---|---|---|
| UI antifrode | http://localhost:8088 | `admin/admin123` (ADMIN), `analyst/analyst123` (ANALYST) |
| Engine API | http://localhost:18080 | Swagger non incluso; `/actuator/health` |
| Generatore | http://localhost:8081 | pagina di controllo + REST |
| Kafka UI | http://localhost:18090 | |
| Kafka (host) | localhost:19092 | interno ai container: `kafka:29092` |
| Schema Registry | http://localhost:8085 | predisposto, non usato (messaggi JSON) |
| Postgres | localhost:5432 | credenziali in `.env` |
| Prometheus | http://localhost:9090 | |
| Grafana | http://localhost:3000 | `admin` / `GRAFANA_ADMIN_PASSWORD` (`.env`) |

> Le porte 18080/18090/19092 evitano conflitti con altri container locali: modificale in `docker-compose.yml` se servono.

Autenticazione: JWT in cookie `FRAUD_SESSION` (HttpOnly, SameSite=Strict). Le richieste non-GET richiedono l'header `X-Requested-With: fraud-ui`. In produzione impostare `FRAUD_COOKIE_SECURE=true` e cambiare tutte le password in `.env`.

## Formati dei messaggi

- **Carte → ISO 8583** in JSON (`transactions.card`): `mti`, `de2` (PAN), `de3`, `de4` (importo in centesimi, 12 cifre), `de7`, `de11`, `de18` (MCC), `de22`, `de37`, `de41/42/43`, `de49` (valuta) + blocco `ext` (customerId, deviceId, ipAddress, ipCountry, sca).
- **Bonifici SEPA → ISO 20022 pacs.008** in JSON (`transactions.sepa`): `Document/FIToFICstmrCdtTrf/{GrpHdr, CdtTrfTxInf, SplmtryData}`.
- Chiave Kafka = `customerId` (ordinamento per cliente). Messaggi non validi → `transactions.dlq`. Decisioni → `fraud.decisions`.

## Logica antifrode

Pipeline per ogni transazione: **parse → idempotenza (txId) → profilo cliente (Redis) → regole → scoring → decisione → persistenza + alert → aggiornamento profilo**.

### Regole (configurabili a runtime dalla pagina Admin)

| Regola | Cosa rileva | Soglie default |
|---|---|---|
| VELOCITY | troppe operazioni in poco tempo | 5 / 10 min, 15 / 1 h |
| CARD_TESTING | micro-importi e-commerce ripetuti | ≥3 con importo ≤ 2 € |
| AMOUNT_ANOMALY | importo fuori profilo (z-score o multiplo del max storico) | z 3, 3× max |
| IMPOSSIBLE_TRAVEL | velocità tra due luoghi non plausibile | 900 km/h |
| NEW_DEVICE_IP | dispositivo/IP mai visto | – |
| HIGH_RISK_COUNTRY / MCC | paesi e categorie a rischio | liste in config |
| NEW_BENEFICIARY_HIGH | primo bonifico importante verso IBAN nuovo | ≥ 1000 € |
| MULE_PATTERN | molti mittenti verso lo stesso IBAN | 4 mittenti |
| STRUCTURING | importi appena sotto soglia ripetuti | 85–100% di 1000 €, 3 volte |
| ACCOUNT_TAKEOVER | cambio credenziali seguito da operazioni sensibili | 24 h |
| ROUND_AMOUNT_DRAIN | svuotamento con importi tondi | ≥500 €, 2 volte |
| CNP_NO_3DS | card-not-present senza SCA | ≥150 € |
| ANONYMIZER_IP | IP da proxy/anonymizer noti | prefissi in config |

### Scoring

- contributo regola = `severità (0-100) × peso`; punteggio = somma, limitata a 100
- **bonus correlazione +15** se almeno 2 regole "forti" scattano insieme
- **APPROVE** < 40 ≤ **REVIEW** < 70 ≤ **DECLINE**
- **blacklist** → DECLINE forzato; **whitelist** → punteggio dimezzato

### Workflow analista

Ogni REVIEW/DECLINE crea un *alert*: l'analista lo assegna, ispeziona regole scattate e storico cliente, lo chiude come **frode confermata** o **falso positivo** (con eventuale inserimento in blacklist). Il feedback alimenta precisione/falsi positivi nella dashboard.

## Generatore di transazioni

Parametri (variabili `GEN_*` in `.env`, modificabili a caldo da UI/REST): `fraudPercentage`, `tps`, `totalCount` (0 = infinito), `customers`, `cardPercentage`, `anomalyPercentage` (casi legittimi "strani" per testare i falsi positivi), `warmupPerCustomer`, `cooldownSeconds`, `seed`, `scenarios`.

Scenari di frode: CARD_TESTING, CLONED_CARD_TRAVEL, ECOM_NEW_DEVICE, ACCOUNT_TAKEOVER, MULE_NETWORK, STRUCTURING, ATM_CASHOUT.

REST `http://localhost:8081/api/generator`: `GET /status`, `PUT /settings` (patch parziale), `POST /start`, `/stop`, `/reset`.

Ogni messaggio porta un `testLabel` (verità di terreno) salvato solo per la valutazione: le regole non lo usano. Dashboard e `/api/stats/summary` espongono precision/recall.

## Risultati di riferimento (2% frodi, 5 tps)

Recall 100% sugli scenari generati, DLQ vuota, latenza p99 ≈ 3 ms; ~4% di legittime segnalate (per lo più REVIEW) a causa dei casi "difficili" inseriti volutamente.

## Sviluppo

```bash
cd fraud-engine && mvn test
cd tx-generator && mvn test
cd fraud-ui && npm install && npm run dev   # proxy /api → localhost:8080
```
