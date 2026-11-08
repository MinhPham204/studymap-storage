package com.memap.storage.controller;

import com.memap.storage.dto.response.ApiResponse;
import com.memap.storage.service.impl.AdminStorageMetricsService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/file/admin/operations/metrics")
@PreAuthorize("hasRole('ADMIN')")
public class AdminStorageMetricsController {
    private final AdminStorageMetricsService metricsService;

    @GetMapping
    public ApiResponse<AdminStorageMetricsService.Metrics> get() {
        return ApiResponse.<AdminStorageMetricsService.Metrics>builder().result(metricsService.get()).build();
    }
}
