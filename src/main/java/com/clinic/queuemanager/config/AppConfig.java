package com.clinic.queuemanager.config;

import java.time.Clock;
import java.time.ZoneId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class AppConfig {

    
    @Bean
    public Clock clock(@Value("${clinic.zone:Asia/Kolkata}") String zone) {
        return Clock.tickSeconds(ZoneId.of(zone));
    }
}
