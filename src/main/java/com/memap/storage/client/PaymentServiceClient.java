package com.memap.storage.client;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import com.memap.storage.exception.AppException;
import com.memap.storage.exception.ErrorCode;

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
        return getUploadEntitlement(ownerId).uploadBytesPerPeriod();
    }

    public UploadEntitlement getUploadEntitlement(String ownerId) {
        try {
            PlanLimitsResponse response = restClient.get()
                    .uri("/api/v1/internal/subscriptions/plan-limits-for-user?userId={userId}", ownerId)
                    .header(INTERNAL_API_KEY_HEADER, internalApiKey)
                    .retrieve()
                    .body(PlanLimitsResponse.class);

            if (response != null && response.data() != null) {
                PlanLimits limits = response.data();
                long bytes = limits.uploadBytesPerPeriod() != null ? limits.uploadBytesPerPeriod()
                        : Math.multiplyExact(limits.storageGb(), 1_073_741_824L);
                if (bytes < 0) throw new IllegalStateException("Negative upload quota");
                return new UploadEntitlement(limits.periodId(), bytes);
            }
            throw new IllegalStateException("Empty effective plan limits response from payment-service");
        } catch (RestClientException | ArithmeticException e) {
            log.warn("Could not retrieve effective storage entitlement for ownerId={} ({})",
                    ownerId, e.getClass().getSimpleName());
            throw new IllegalStateException("Cannot verify the current storage entitlement", e);
        }
    }

    public void mutateUploadReservation(String ownerId, String periodId, String operationId, String action, long bytes) {
        if (periodId == null || periodId.isBlank() || "legacy".equals(periodId)) return;
        try {
            var response = restClient.post()
                    .uri("/api/v1/internal/subscriptions/periods/{periodId}/usage/{action}", periodId, action)
                    .header(INTERNAL_API_KEY_HEADER, internalApiKey)
                    .body(java.util.Map.of("userId", ownerId, "resource", "UPLOAD",
                            "operationId", operationId, "amount", bytes))
                    .retrieve().body(ApiResponse.class);
            if (response == null || response.code() != 1000)
                throw new IllegalStateException("Payment service returned an invalid quota response");
        } catch (RestClientResponseException failure) {
            if (failure.getStatusCode().value() == 402) throw new AppException(ErrorCode.STORAGE_LIMIT_EXCEEDED);
            throw new IllegalStateException("Could not update upload quota usage", failure);
        } catch (RestClientException failure) {
            throw new IllegalStateException("Could not update upload quota usage", failure);
        }
    }

    private record PlanLimitsResponse(int code, PlanLimits data) {}

    private record ApiResponse(int code, Object data) {}

    private record PlanLimits(String periodId, Long uploadBytesPerPeriod, int storageGb) {}
    public record UploadEntitlement(String periodId, long uploadBytesPerPeriod) {}
}
