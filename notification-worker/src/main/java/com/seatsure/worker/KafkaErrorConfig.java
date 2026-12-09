package com.seatsure.worker;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.util.backoff.FixedBackOff;

import java.net.ConnectException;
import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;

/**
 * Two kinds of failure, handled differently:
 *  - a broken message (e.g. invalid JSON) will never succeed: retry a few times, then park it on
 *    booking-events-dlt (dead-letter topic) and move on, so it can't block everything behind it.
 *  - the database being down is temporary: keep retrying every 2 s until it's back, and never
 *    send a perfectly good event to the DLT just because Postgres restarted.
 */
@Configuration
public class KafkaErrorConfig {

    @Bean
    DefaultErrorHandler errorHandler(KafkaTemplate<Object, Object> template,
                                     @Value("${worker.retry.attempts:3}") long attempts,
                                     @Value("${worker.retry.backoff-ms:500}") long backoffMs,
                                     @Value("${worker.retry.db-down-backoff-ms:2000}") long dbDownBackoffMs) {
        DefaultErrorHandler handler = new DefaultErrorHandler(new DeadLetterPublishingRecoverer(template),
                new FixedBackOff(backoffMs, attempts));
        FixedBackOff untilDatabaseIsBack = new FixedBackOff(dbDownBackoffMs, FixedBackOff.UNLIMITED_ATTEMPTS);
        handler.setBackOffFunction((record, ex) -> databaseUnavailable(ex) ? untilDatabaseIsBack : null);
        return handler;
    }

    static boolean databaseUnavailable(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t instanceof CannotCreateTransactionException
                    || t instanceof DataAccessResourceFailureException
                    || t instanceof SQLTransientConnectionException
                    || t instanceof ConnectException) {
                return true;
            }
            if (t instanceof SQLException sql && sql.getSQLState() != null
                    && (sql.getSQLState().startsWith("08") || sql.getSQLState().startsWith("57P"))) {
                return true;
            }
            if (t.getCause() == t) break;
        }
        return false;
    }
}
