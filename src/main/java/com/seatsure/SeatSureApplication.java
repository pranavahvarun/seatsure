package com.seatsure;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.util.TimeZone;

@SpringBootApplication
@EnableScheduling            // turns on @Scheduled jobs (the hold-expiry job)
public class SeatSureApplication {

    static {
        // Servers run in UTC. Done when the class loads, so tests get it too.
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
    }

    public static void main(String[] args) {
        SpringApplication.run(SeatSureApplication.class, args);
    }
}
