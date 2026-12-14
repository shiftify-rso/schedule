package org.shiftify.schedule;

import org.shiftify.rules.contracts.v1.RulesValidatorGrpc;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Bean;
import org.springframework.grpc.client.ImportGrpcClients;

import java.time.Clock;

@SpringBootApplication
@ConfigurationPropertiesScan
@ImportGrpcClients(target = "rules", types = RulesValidatorGrpc.RulesValidatorBlockingStub.class)
public class ScheduleApplication {
    public static void main(String[] args) {
        SpringApplication.run(ScheduleApplication.class, args);
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
