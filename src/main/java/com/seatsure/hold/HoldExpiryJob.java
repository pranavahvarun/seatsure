package com.seatsure.hold;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Every few seconds: find holds whose timer ran out and put their seats back on sale. */
@Component
public class HoldExpiryJob {

    private static final Logger log = LoggerFactory.getLogger(HoldExpiryJob.class);
    private static final int BATCH = 500;

    private final HoldService service;

    public HoldExpiryJob(HoldService service) { this.service = service; }

    @Scheduled(fixedDelayString = "${seatsure.hold.expiry-interval-ms:5000}")
    public void run() {
        int total = 0, n;
        do {
            n = service.expireBatch(BATCH);          // each batch is its own transaction
            total += n;
        } while (n == BATCH);
        if (total > 0) log.info("expired {} hold(s), seats released", total);
    }
}
