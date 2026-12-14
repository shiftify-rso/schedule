package org.shiftify.schedule;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.grpc.client.ImportGrpcClients;
import org.shiftify.rules.contracts.v1.RulesValidatorGrpc;

@SpringBootApplication
@ImportGrpcClients(target = "rules", types = RulesValidatorGrpc.RulesValidatorBlockingStub.class)
public class ScheduleApplication {
    public static void main(String[] args) { SpringApplication.run(ScheduleApplication.class, args); }
}
