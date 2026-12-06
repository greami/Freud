package com.fraud.engine.kafka;

import com.fraud.engine.config.FraudProperties;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import com.fraud.engine.parser.InvalidMessageException;
import org.apache.kafka.common.TopicPartition;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

/** Errori: messaggi non validi vanno subito in DLQ; errori transitori (DB/Redis) hanno 2 retry prima della DLQ. */
@Configuration
public class KafkaConfig {

    @Bean
    CommonErrorHandler errorHandler(KafkaTemplate<String, String> template, FraudProperties props, MeterRegistry metrics) {
        DeadLetterPublishingRecoverer dlq = new DeadLetterPublishingRecoverer(template,
                (record, ex) -> new TopicPartition(props.topics().dlq(), -1));
        Counter counter = Counter.builder("fraud.dlq.messages").description("Messaggi inviati in DLQ").register(metrics);
        DefaultErrorHandler handler = new DefaultErrorHandler((record, ex) -> {
            counter.increment();
            dlq.accept(record, ex);
        }, new FixedBackOff(500, 2));
        handler.addNotRetryableExceptions(InvalidMessageException.class);
        return handler;
    }
}
