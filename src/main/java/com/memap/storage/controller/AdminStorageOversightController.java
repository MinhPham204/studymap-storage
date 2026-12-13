package com.memap.storage.controller;

import com.memap.storage.dto.response.AdminStorageOversightDtos.FileHealthPage;
import com.memap.storage.dto.response.AdminStorageOversightDtos.UsagePage;
import com.memap.storage.dto.response.ApiResponse;
import com.memap.storage.service.impl.AdminStorageOversightService;
import com.memap.storage.service.StorageIntegrityService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/file/admin/operations/storage")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Admin storage oversight", description = "Quota and read-only storage health investigation")
public class AdminStorageOversightController {
    private final AdminStorageOversightService oversightService;
    private final StorageIntegrityService integrityService;

    @Autowired
    public AdminStorageOversightController(AdminStorageOversightService oversightService,
                                           StorageIntegrityService integrityService) {
        this.oversightService = oversightService;
        this.integrityService = integrityService;
    }

    public AdminStorageOversightController(AdminStorageOversightService oversightService) {
        this(oversightService, null);
    }

    @GetMapping("/usage")
    @Operation(summary = "List roadmap storage usage and quota with filtered totals")
    public ApiResponse<UsagePage> usage(@RequestParam(required = false) String ownerId,
                                        @RequestParam(required = false) String roadmapId,
                                        @RequestParam(defaultValue = "0") int page,
                                        @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.<UsagePage>builder().result(oversightService.usage(ownerId, roadmapId, page, size)).build();
    }

    @GetMapping("/files")
    @Operation(summary = "Scan file metadata and reference health using a read-only cursor")
    public ApiResponse<FileHealthPage> files(@RequestParam(required = false) String cursor,
                                              @RequestParam(required = false) String ownerId,
                                              @RequestParam(required = false) String roadmapId,
                                              @RequestParam(defaultValue = "50") int limit) {
        return ApiResponse.<FileHealthPage>builder()
                .result(oversightService.scanFiles(cursor, ownerId, roadmapId, limit)).build();
    }

    @GetMapping("/integrity")
    @Operation(summary = "Read-only inventory comparing stored objects with file metadata")
    public ApiResponse<StorageIntegrityService.Report> integrity(@RequestParam(defaultValue = "100") int limit) {
        return ApiResponse.<StorageIntegrityService.Report>builder().result(integrityService.inspect(limit)).build();
    }
}
