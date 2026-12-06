package com.fraud.generator;

import java.util.List;

/** Cataloghi di merchant e paesi usati dal simulatore. I nomi sono volutamente di fantasia/generici. */
final class Catalog {

    record PosMerchant(String name, String mcc, int typicalAmount) {
    }

    record OnlineMerchant(String name, String country, String mcc) {
    }

    record ForeignSpot(String name, String city, String country, String mcc) {
    }

    static final List<PosMerchant> POS = List.of(
            new PosMerchant("SUPERMERCATO CONAD", "5411", 45), new PosMerchant("ESSELUNGA", "5411", 70),
            new PosMerchant("STAZIONE ENI", "5541", 55), new PosMerchant("ABBIGLIAMENTO ZARA", "5651", 60),
            new PosMerchant("BAR SPORT", "5814", 4), new PosMerchant("MCDONALDS", "5814", 12),
            new PosMerchant("FARMACIA CENTRALE", "5912", 25), new PosMerchant("DECATHLON", "5941", 50),
            new PosMerchant("LEROY MERLIN", "5200", 80), new PosMerchant("TRATTORIA DA MARIO", "5812", 38),
            new PosMerchant("PARRUCCHIERE STILE", "7230", 35), new PosMerchant("LIBRERIA FELTRINELLI", "5942", 22),
            new PosMerchant("TABACCHI", "5993", 10), new PosMerchant("AUTOSTRADE PEDAGGIO", "4784", 15),
            new PosMerchant("UNIEURO", "5732", 150), new PosMerchant("IKEA", "5712", 120));

    static final List<OnlineMerchant> ONLINE = List.of(
            new OnlineMerchant("AMAZON EU SARL", "LU", "5942"), new OnlineMerchant("ZALANDO", "DE", "5651"),
            new OnlineMerchant("BOOKING.COM", "NL", "4722"), new OnlineMerchant("NETFLIX.COM", "NL", "4899"),
            new OnlineMerchant("SPOTIFY", "SE", "5815"), new OnlineMerchant("UBER EATS", "NL", "5812"),
            new OnlineMerchant("TRENITALIA", "IT", "4112"), new OnlineMerchant("UNIEURO.IT", "IT", "5732"),
            new OnlineMerchant("EBAY", "GB", "5964"), new OnlineMerchant("RYANAIR", "IE", "4511"));

    /** Merchant tipici di frode e-commerce: gift card, crypto, gioco, micro-siti per il test carta. */
    static final List<OnlineMerchant> RISKY_ONLINE = List.of(
            new OnlineMerchant("GIFTCARD HUB", "US", "5947"), new OnlineMerchant("CRYPTO EXCHANGE XYZ", "MT", "6051"),
            new OnlineMerchant("BETFAST CASINO", "CY", "7995"), new OnlineMerchant("QUICKCASH TRANSFER", "GB", "4829"));

    static final List<OnlineMerchant> TEST_SITES = List.of(
            new OnlineMerchant("DONATE NOW ORG", "US", "8398"), new OnlineMerchant("SMALLSHOP 123", "GB", "5999"),
            new OnlineMerchant("APPSTORE MICRO", "IE", "5817"), new OnlineMerchant("FILEHOST PREMIUM", "NL", "7372"),
            new OnlineMerchant("NEWSLETTER PLUS", "DE", "5994"));

    static final List<ForeignSpot> FAR_POS = List.of(
            new ForeignSpot("JEWELRY 5TH AVE", "NEW YORK", "US", "5944"),
            new ForeignSpot("ELECTRONICS PAULISTA", "SAO PAULO", "BR", "5732"),
            new ForeignSpot("LUXURY MALL", "SHANGHAI", "CN", "5944"),
            new ForeignSpot("DUTY FREE", "DUBAI", "AE", "5399"),
            new ForeignSpot("TECH STORE", "SYDNEY", "AU", "5732"));

    static final List<ForeignSpot> FAR_ATM = List.of(
            new ForeignSpot("ATM LAGOS ISLAND", "LAGOS", "NG", "6011"),
            new ForeignSpot("ATM MOSCOW CENTER", "MOSCOW", "RU", "6011"),
            new ForeignSpot("ATM ISTANBUL", "ISTANBUL", "TR", "6011"),
            new ForeignSpot("ATM MEXICO CITY", "MEXICO CITY", "MX", "6011"));

    static final List<String> CITIES = List.of("MILANO", "ROMA", "TORINO", "NAPOLI", "BOLOGNA", "FIRENZE", "GENOVA", "PALERMO", "BARI", "VERONA");
    static final List<String> FIRST_NAMES = List.of("Marco", "Giulia", "Luca", "Francesca", "Andrea", "Sara", "Matteo", "Chiara", "Davide", "Elena", "Paolo", "Martina");
    static final List<String> LAST_NAMES = List.of("Rossi", "Russo", "Ferrari", "Esposito", "Bianchi", "Romano", "Colombo", "Ricci", "Marino", "Greco", "Bruno", "Gallo");

    /** Paesi del titolare diversi dall'Italia, per la minoranza di clienti residenti all'estero. */
    static final List<String> OTHER_HOME = List.of("FR", "DE", "ES");

    private Catalog() {
    }
}
