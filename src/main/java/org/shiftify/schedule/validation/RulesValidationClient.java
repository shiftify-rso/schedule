package org.shiftify.schedule.validation;

import io.grpc.Metadata;
import io.grpc.stub.MetadataUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.shiftify.rules.contracts.v1.RulesValidatorGrpc;
import org.shiftify.rules.contracts.v1.ValidateRequest;
import org.shiftify.rules.contracts.v1.ValidateResponse;

import java.util.concurrent.TimeUnit;
import java.time.Duration;

@Component
public class RulesValidationClient {
    private static final Metadata.Key<String> AUTHORIZATION = Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER);
    private final RulesValidatorGrpc.RulesValidatorBlockingStub stub;
    private final Duration timeout;

    public RulesValidationClient(RulesValidatorGrpc.RulesValidatorBlockingStub stub,
                                 @Value("${schedule.validation.timeout:PT5S}") Duration timeout) {
        this.stub = stub;
        this.timeout = timeout;
    }

    public ValidateResponse validate(ValidateRequest request, String accessToken) {
        Metadata headers = new Metadata();
        headers.put(AUTHORIZATION, "Bearer " + accessToken);
        return stub.withInterceptors(MetadataUtils.newAttachHeadersInterceptor(headers))
                .withDeadlineAfter(timeout.toNanos(), TimeUnit.NANOSECONDS).validate(request);
    }
}
