package com.fraud.engine.kafka;

import com.fraud.engine.config.FraudProperties;
import com.fraud.engine.model.Transaction;
import com.fraud.engine.parser.Iso20022Parser;
import com.fraud.engine.parser.Iso8583Parser;
import com.fraud.engine.scoring.TransactionProcessor;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class TransactionListener {

    private final Iso8583Parser cardParser;
    private final Iso20022Parser sepaParser;
    private final TransactionProcessor processor;
    private final String cardTopic;

    public TransactionListener(Iso8583Parser cardParser, Iso20022Parser sepaParser,
                               TransactionProcessor processor, FraudProperties props) {
        this.cardParser = cardParser;
        this.sepaParser = sepaParser;
        this.processor = processor;
        this.cardTopic = props.topics().card();
    }

    @KafkaListener(topics = {"${fraud.topics.card}", "${fraud.topics.sepa}"})
    public void onMessage(ConsumerRecord<String, String> record) {
        Transaction t = record.topic().equals(cardTopic)
                ? cardParser.parse(record.value())
                : sepaParser.parse(record.value());
        processor.process(t);
    }
}
