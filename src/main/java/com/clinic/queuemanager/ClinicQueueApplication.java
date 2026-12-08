package com.clinic.queuemanager;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class ClinicQueueApplication {
    public static void main(String[] args) {
        SpringApplication.run(ClinicQueueApplication.class, args);
    }
}
