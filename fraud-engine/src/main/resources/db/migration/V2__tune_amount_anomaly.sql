-- Un importo anomalo da solo deve portare a REVIEW, non a DECLINE
UPDATE rule_config SET weight = 0.6 WHERE code = 'AMOUNT_ANOMALY';
