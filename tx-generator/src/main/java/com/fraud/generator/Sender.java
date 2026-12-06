package com.fraud.generator;

/** Destinazione dei messaggi: Kafka in produzione, un fake nei test. */
public interface Sender {
    void send(String topic, String key, String json);
}
