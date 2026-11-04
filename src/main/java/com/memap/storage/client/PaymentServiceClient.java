package com.memap.storage.client;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Slf4j
@Component
public class PaymentServiceClient {

    private static final String INTERNAL_API_KEY_HEADER = "X-Internal-Api-Key";

    private final RestClient restClient;
    private final String internalApiKey;

    public PaymentServiceClient(
            @Value("${app.payment.base-url:http://localhost:8087/payment}") String baseUrl,
            @Value("${app.payment.internal-api-key:}") String internalApiKey) {
        this.internalApiKey = internalApiKey;
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .build();
    }

    public long getMaxStoragePerRoadmap(String ownerId) {
        try {
            PlanLimitsResponse response = restClient.get()
                    .uri("/api/v1/internal/subscriptions/plan-limits-for-user?userId={userId}", ownerId)
                    .header(INTERNAL_API_KEY_HEADER, internalApiKey)
                    .retrieve()
                    .body(PlanLimitsResponse.class);

            if (response != null && response.data() != null) {
                return Math.multiplyExact(response.data().storageGb(), 1_073_741_824L);
            }
            throw new IllegalStateException("Empty effective plan limits response from payment-service");
        } catch (RestClientException | ArithmeticException e) {
            log.warn("Could not retrieve effective storage entitlement for ownerId={} ({})",
                    ownerId, e.getClass().getSimpleName());
            throw new IllegalStateException("Cannot verify the current storage entitlement", e);
        }
    }

    private record PlanLimitsResponse(int code, PlanLimits data) {}

    private record PlanLimits(int storageGb) {}
}
