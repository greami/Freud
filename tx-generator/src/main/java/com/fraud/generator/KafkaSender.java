package com.fraud.generator;

import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

@Component
public class KafkaSender implements Sender {

    private final KafkaTemplate<String, String> template;

    public KafkaSender(KafkaTemplate<String, String> template) {
        this.template = template;
    }

    @Override
    public void send(String topic, String key, String json) {
        template.send(topic, key, json);
    }
}
