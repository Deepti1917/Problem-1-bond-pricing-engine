package com.yubi.bondengine;

import com.yubi.bondengine.engine.BondPricingEngine;
import com.yubi.bondengine.engine.ScheduleGenerator;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

import java.util.Arrays;

@SpringBootApplication
public class BondPricingApplication {

    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(BondPricingApplication.class);
        boolean isBenchmark = Arrays.stream(args).anyMatch("--benchmark"::equals);
        if (isBenchmark) {
            app.setWebApplicationType(WebApplicationType.NONE);
        }
        app.run(args);
    }

    @Bean
    public ScheduleGenerator scheduleGenerator() {
        return new ScheduleGenerator();
    }

    @Bean
    public BondPricingEngine bondPricingEngine(ScheduleGenerator scheduleGenerator) {
        return new BondPricingEngine(scheduleGenerator);
    }
}