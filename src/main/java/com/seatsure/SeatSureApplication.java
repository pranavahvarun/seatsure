package com.seatsure;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.util.TimeZone;

@SpringBootApplication
@EnableScheduling            // turns on @Scheduled jobs (the hold-expiry job)
public class SeatSureApplication {
    public static void main(String[] args) {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));   // servers run in UTC
        SpringApplication.run(SeatSureApplication.class, args);
    }
}
