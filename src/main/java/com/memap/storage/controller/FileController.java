package com.memap.storage.controller;

import com.memap.storage.dto.response.ApiResponse;
import com.memap.storage.dto.response.FileInfoResponse;
import com.memap.storage.dto.response.FileUploadResponse;
import com.memap.storage.entity.FileMetadata;
import com.memap.storage.model.RoadmapStorageUsageItem;
import com.memap.storage.model.RoadmapStorageUsageSummary;
import com.memap.storage.service.IFileService;
import com.memap.storage.config.security.MediaTokenService;
import com.memap.storage.grpc.client.RoadmapGrpcClient;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRange;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.http.ResponseCookie;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.util.StringUtils;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

@RestController
@RequestMapping("/file")
@RequiredArgsConstructor(onConstructor_ = @Autowired)
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Tag(name = "File", description = "File upload, download, and management APIs")
public class FileController {

    IFileService fileService;
    RoadmapGrpcClient roadmapGrpcClient;
    MediaTokenService mediaTokenService;

    /** Kept for existing lightweight controller tests that don't exercise media authentication. */
    public FileController(IFileService fileService, RoadmapGrpcClient roadmapGrpcClient) {
        this(fileService, roadmapGrpcClient, null);
    }

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Upload a file", description = "Upload a file to storage with optional custom display name. Maximum file size is 1024MB.")
    @ApiResponses(value = {
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "File uploaded successfully", content = @Content(schema = @Schema(implementation = FileUploadResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "File too large or invalid request"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Unauthenticated"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "500", description = "File upload failed")
    })
    public ApiResponse<FileUploadResponse> upload(
            @Parameter(description = "File to upload", required = true) @RequestParam("file") MultipartFile file,
            @Parameter(description = "Custom display name for the file (optional)") @RequestParam(value = "customName", required = false) String customName,
            @Parameter(description = "Roadmap ID the file belongs to (optional)") @RequestParam(value = "roadmapId", required = false) String roadmapId,
            @Parameter(description = "Asset type within the roadmap (optional, e.g. ROADMAP_IMAGE, NODE_RESOURCE)") @RequestParam(value = "roadmapAssetType", required = false) String roadmapAssetType,
            @Parameter(description = "Upload purpose (optional). COMMUNITY applies the Community media limits: png/jpeg/webp up to 5MB, mp4 up to 50MB, no roadmapId.") @RequestParam(value = "purpose", required = false) String purpose) {
        FileUploadResponse response = StringUtils.hasText(purpose)
                ? fileService.upload(file, customName, roadmapId, roadmapAssetType, purpose)
                : fileService.upload(file, customName, roadmapId, roadmapAssetType);
        return ApiResponse.<FileUploadResponse>builder()
                .result(response)
                .build();
    }

    @GetMapping("/{fileId}/download")
    @Operation(summary = "Download a file", description = "Downloads only after roadmap-service validates the current reference. Public Published resources may be downloaded anonymously.")
    @ApiResponses(value = {
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "File downloaded successfully", content = @Content(mediaType = "application/octet-stream")),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Unauthenticated"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "File is outside the caller's current access scope"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "File not found")
    })
    public ResponseEntity<Resource> download(
            @Parameter(description = "File ID (UUID)", required = true, example = "550e8400-e29b-41d4-a716-446655440000") @PathVariable String fileId,
            Authentication authentication,
            @RequestParam(value = "attemptId", required = false) String attemptId,
            @RequestParam(value = "submissionId", required = false) String submissionId,
            @RequestHeader(value = HttpHeaders.RANGE, required = false) String range) {
        FileMetadata metadata = fileService.getFileMetadata(fileId);
        authorizeFile(metadata, authentication, attemptId, submissionId);
        return serve(metadata, "attachment", range, false);
    }

    public ResponseEntity<Resource> download(String fileId, Authentication authentication, String attemptId, String range) {
        return download(fileId, authentication, attemptId, null, range);
    }

    public ResponseEntity<Resource> download(String fileId, Authentication authentication, String range) {
        return download(fileId, authentication, null, null, range);
    }

    @GetMapping("/{fileId}/access")
    @Operation(summary = "Access a file", description = "Opens inline after roadmap-service validates the current reference. Anonymous access is allowed only for files in the current Published snapshot of a public roadmap.")
    @ApiResponses(value = {
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "File accessed successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "File is outside the caller's current access scope"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "File not found")
    })
    public ResponseEntity<Resource> access(
            @Parameter(description = "File ID (UUID)", required = true, example = "550e8400-e29b-41d4-a716-446655440000") @PathVariable String fileId,
            Authentication authentication,
            @RequestParam(value = "attemptId", required = false) String attemptId,
            @RequestParam(value = "submissionId", required = false) String submissionId,
            @RequestHeader(value = HttpHeaders.RANGE, required = false) String range) {
        FileMetadata metadata = fileService.getFileMetadata(fileId);
        authorizeFile(metadata, authentication, attemptId, submissionId);
        return serve(metadata, "inline", range, true);
    }

    public ResponseEntity<Resource> access(String fileId, Authentication authentication, String attemptId, String range) {
        return access(fileId, authentication, attemptId, null, range);
    }

    public ResponseEntity<Resource> access(String fileId, Authentication authentication, String range) {
        return access(fileId, authentication, null, null, range);
    }

    @PostMapping("/{fileId}/media-cookie")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Issue a short-lived media cookie", description = "Sets a file-scoped HttpOnly cookie for native video Range requests after current file authorization.")
    public ResponseEntity<Void> issueMediaCookie(@PathVariable String fileId, Authentication authentication) {
        FileMetadata metadata = fileService.getFileMetadata(fileId);
        authorizeFile(metadata, authentication);
        boolean admin = authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
        ResponseCookie cookie = mediaTokenService.cookie(authentication.getName(), fileId, admin, "/storage");
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookie.toString()).build();
    }

    /**
     * Sends the file, honouring a single byte range (206/416). Authorization has already run. A missing or
     * unparsable Range header gets the whole file as before; only the first range of a multi-range request is served.
     */
    private ResponseEntity<Resource> serve(FileMetadata metadata, String disposition, String rangeHeader, boolean nosniff) {
        String encodedFilename = URLEncoder.encode(metadata.getOriginalName(), StandardCharsets.UTF_8)
                .replace("+", "%20");
        String contentDisposition = disposition + "; filename=\"" + metadata.getOriginalName() + "\"; filename*=UTF-8''"
                + encodedFilename;
        long size = metadata.getSize() == null ? -1 : metadata.getSize();
        List<HttpRange> ranges = List.of();
        if (StringUtils.hasText(rangeHeader) && size > 0) {
            try {
                ranges = HttpRange.parseRanges(rangeHeader);
            } catch (IllegalArgumentException invalid) {
                return ResponseEntity.status(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE)
                        .header(HttpHeaders.CACHE_CONTROL, "no-store")
                        .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                        .header(HttpHeaders.CONTENT_RANGE, "bytes */" + size).build();
            }
        }
        ResponseEntity.BodyBuilder builder;
        Resource body;
        if (ranges.isEmpty()) {
            builder = ResponseEntity.ok().header(HttpHeaders.CONTENT_LENGTH, String.valueOf(metadata.getSize()))
                    .header("Content-MD5", metadata.getMd5Checksum());
            body = fileService.download(metadata.getId());
        } else {
            HttpRange range = ranges.get(0);
            long start;
            long end;
            try {
                start = range.getRangeStart(size);
                end = range.getRangeEnd(size);
            } catch (IllegalArgumentException unsatisfiable) {
                start = size;
                end = -1;
            }
            if (start >= size || end < start) {
                return ResponseEntity.status(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE)
                        .header(HttpHeaders.CACHE_CONTROL, "no-store")
                        .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                        .header(HttpHeaders.CONTENT_RANGE, "bytes */" + size).build();
            }
            builder = ResponseEntity.status(HttpStatus.PARTIAL_CONTENT)
                    .header(HttpHeaders.CONTENT_RANGE, "bytes " + start + "-" + end + "/" + size)
                    .header(HttpHeaders.CONTENT_LENGTH, String.valueOf(end - start + 1));
            body = fileService.downloadRange(metadata.getId(), start, end - start + 1);
        }
        builder.header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                .contentType(MediaType.parseMediaType(metadata.getContentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, contentDisposition);
        if (nosniff) builder.header("X-Content-Type-Options", "nosniff");
        return builder.body(body);
    }

    @GetMapping("/{fileId}")
    @Operation(summary = "Get file info", description = "Retrieve file metadata only after current roadmap-reference authorization. Response is not cached.")
    @ApiResponses(value = {
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "File info retrieved successfully", content = @Content(schema = @Schema(implementation = FileInfoResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Unauthenticated"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "File is outside the caller's current access scope"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "File not found")
    })
    public ResponseEntity<ApiResponse<FileInfoResponse>> getInfo(
            @Parameter(description = "File ID (UUID)", required = true, example = "550e8400-e29b-41d4-a716-446655440000") @PathVariable String fileId,
            @RequestParam(value = "attemptId", required = false) String attemptId,
            @RequestParam(value = "submissionId", required = false) String submissionId,
            Authentication authentication) {
        authorizeFile(fileService.getFileMetadata(fileId), authentication, attemptId, submissionId);
        FileInfoResponse response = fileService.getInfo(fileId);
        ApiResponse<FileInfoResponse> body = ApiResponse.<FileInfoResponse>builder()
                .result(response)
                .build();
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store").body(body);
    }

    public ResponseEntity<ApiResponse<FileInfoResponse>> getInfo(String fileId, Authentication authentication) {
        return getInfo(fileId, null, null, authentication);
    }

    private void authorizeFile(FileMetadata metadata, Authentication authentication) {
        authorizeFile(metadata, authentication, null);
    }

    private void authorizeFile(FileMetadata metadata, Authentication authentication, String attemptId) {
        authorizeFile(metadata, authentication, attemptId, null);
    }

    private void authorizeFile(FileMetadata metadata, Authentication authentication, String attemptId, String submissionId) {
        if (StringUtils.hasText(attemptId) && StringUtils.hasText(submissionId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only one evidence reference may be supplied");
        }
        if (authentication != null && authentication.getPrincipal() instanceof org.springframework.security.oauth2.jwt.Jwt jwt
                && "media".equals(jwt.getClaimAsString("purpose"))
                && !metadata.getId().equals(jwt.getClaimAsString("file_id"))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Media token is not valid for this file");
        }
        String userId = authentication == null || !authentication.isAuthenticated()
                || "anonymousUser".equals(authentication.getPrincipal()) ? "" : authentication.getName();
        if ((StringUtils.hasText(attemptId) || StringUtils.hasText(submissionId)) && userId.isBlank())
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Evidence access requires authentication");
        if (!userId.isBlank() && userId.equals(metadata.getOwnerId())
                && !StringUtils.hasText(attemptId) && !StringUtils.hasText(submissionId)) return;
        if (StringUtils.hasText(attemptId) && !userId.isBlank()) {
            var attemptAccess = roadmapGrpcClient.canAccessQuizAttemptFile(attemptId, metadata.getId(), userId);
            if (attemptAccess != null && attemptAccess.getVerified() && attemptAccess.getAllowed()) return;
            if (attemptAccess == null || !attemptAccess.getVerified())
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                        "Quiz attempt authorization is temporarily unavailable");
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "File is outside the authorized Quiz attempt snapshot");
        }
        if (StringUtils.hasText(submissionId) && !userId.isBlank()) {
            var submissionAccess = roadmapGrpcClient.canAccessAssignmentSubmissionFile(submissionId, metadata.getId(), userId);
            if (submissionAccess != null && submissionAccess.getVerified() && submissionAccess.getAllowed()) return;
            if (submissionAccess == null || !submissionAccess.getVerified())
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                        "Evidence authorization is temporarily unavailable");
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "File is outside the authorized submission snapshot");
        }
        List<String> roadmapIds = referenceRoadmapIds(metadata);
        boolean allowed;
        if (roadmapIds.isEmpty()) {
            // No roadmap reference: only Community content the caller may see can still make the file readable.
            boolean admin = authentication != null && authentication.getAuthorities().stream()
                    .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
            var community = roadmapGrpcClient.canAccessCommunityFile(metadata.getId(), userId, admin);
            allowed = community != null && community.getAllowed() && community.getVerified();
            if (community == null || !community.getVerified()) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                        "File authorization service is temporarily unavailable");
            }
        } else {
            boolean verified = false;
            allowed = false;
            for (String roadmapId : roadmapIds) {
                var reference = roadmapGrpcClient.canAccessRoadmapFile(roadmapId, metadata.getId(), userId);
                if (reference != null && reference.getVerified()) {
                    verified = true;
                    allowed |= reference.getAllowed();
                }
            }
            if (!allowed && !verified) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                        "File authorization service is temporarily unavailable");
            }
        }
        if (!allowed) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "File access denied");
        }
    }

    private List<String> referenceRoadmapIds(FileMetadata metadata) {
        java.util.LinkedHashSet<String> ids = new java.util.LinkedHashSet<>();
        if (metadata.getRoadmapId() != null && !metadata.getRoadmapId().isBlank()) ids.add(metadata.getRoadmapId());
        if (metadata.getReferencedRoadmapIds() != null) {
            metadata.getReferencedRoadmapIds().stream().filter(id -> id != null && !id.isBlank()).forEach(ids::add);
        }
        return List.copyOf(ids);
    }

    @GetMapping("/my-files")
    @Operation(summary = "List my files", description = "Get all files owned by the authenticated user, ordered by creation date (newest first).")
    @ApiResponses(value = {
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Files retrieved successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Unauthenticated")
    })
    public ApiResponse<List<FileInfoResponse>> getMyFiles() {
        List<FileInfoResponse> response = fileService.getMyFiles();
        return ApiResponse.<List<FileInfoResponse>>builder()
                .result(response)
                .build();
    }

    @DeleteMapping("/{fileId}")
    @Operation(summary = "Delete a file", description = "Delete a file by ID. Only the file owner can delete their files.")
    @ApiResponses(value = {
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "File deleted successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Unauthenticated"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Access denied - not the file owner"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "File not found")
    })
    public ApiResponse<String> delete(
            @Parameter(description = "File ID (UUID)", required = true, example = "550e8400-e29b-41d4-a716-446655440000") @PathVariable String fileId) {
        FileMetadata metadata = fileService.getFileMetadata(fileId);
        boolean referenced = referenceRoadmapIds(metadata).stream().anyMatch(roadmapId -> {
            var reference = roadmapGrpcClient.canAccessRoadmapFile(roadmapId, metadata.getId(), "");
            return !"NONE".equals(reference.getScope());
        });
        if (referenced) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "File is still referenced by Draft, Published, legacy roadmap content, or learning evidence");
        }
        fileService.delete(fileId);
        return ApiResponse.<String>builder()
                .result("File deleted successfully")
                .build();
    }

    @PostMapping(value = "/upload-for-roadmap", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Upload a file scoped to a roadmap", description = "Upload a file and associate it with a roadmap. The roadmap's existence and the caller's access are validated via gRPC before the file is stored. Maximum file size is 1024MB.")
    @ApiResponses(value = {
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "File uploaded successfully", content = @Content(schema = @Schema(implementation = FileUploadResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "File too large, invalid asset type, or missing parameters"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Unauthenticated"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Caller does not have access to upload to this roadmap"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Roadmap not found"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "500", description = "File upload failed")
    })
    public ApiResponse<FileUploadResponse> uploadForRoadmap(
            @Parameter(description = "File to upload", required = true) @RequestParam("file") MultipartFile file,
            @Parameter(description = "Custom display name for the file (optional)") @RequestParam(value = "customName", required = false) String customName,
            @Parameter(description = "Roadmap ID the file belongs to", required = true) @RequestParam("roadmapId") String roadmapId,
            @Parameter(description = "Asset type within the roadmap (e.g. THUMBNAIL, ATTACHMENT)", required = true) @RequestParam("roadmapAssetType") String roadmapAssetType) {
        FileUploadResponse response = fileService.uploadForRoadmap(file, customName, roadmapId, roadmapAssetType);
        return ApiResponse.<FileUploadResponse>builder()
                .result(response)
                .build();
    }

    @GetMapping("/my-roadmap-storage/summary")
    @Operation(summary = "Get my roadmap storage usage summary", description = "Returns aggregate storage usage (total bytes, total files, roadmap count) across all roadmaps owned by the authenticated user.")
    @ApiResponses(value = {
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Summary retrieved successfully", content = @Content(schema = @Schema(implementation = RoadmapStorageUsageSummary.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Unauthenticated")
    })
    public ApiResponse<RoadmapStorageUsageSummary> getMyRoadmapStorageUsageSummary() {
        RoadmapStorageUsageSummary summary = fileService.getMyRoadmapStorageUsageSummary();
        return ApiResponse.<RoadmapStorageUsageSummary>builder()
                .result(summary)
                .build();
    }

    @GetMapping("/roadmap-storage/{roadmapOwnerId}/summary")
    @Operation(summary = "Get roadmap storage usage summary", description = "Returns aggregate storage usage (total bytes, total files, roadmap count) across all roadmaps owned by the specified user.")
    @ApiResponses(value = {
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Summary retrieved successfully", content = @Content(schema = @Schema(implementation = RoadmapStorageUsageSummary.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Unauthenticated")
    })
    public ApiResponse<RoadmapStorageUsageSummary> getRoadmapStorageUsageSummary(
            @Parameter(description = "Roadmap owner user ID", required = true) @PathVariable String roadmapOwnerId) {
        RoadmapStorageUsageSummary summary = fileService.getRoadmapStorageUsageSummary(roadmapOwnerId);
        return ApiResponse.<RoadmapStorageUsageSummary>builder()
                .result(summary)
                .build();
    }

    @GetMapping("/my-roadmap-storage/items")
    @Operation(summary = "List my per-roadmap storage usage", description = "Returns a per-roadmap breakdown of storage usage (bytes, file count, last upload date) for all roadmaps owned by the authenticated user.")
    @ApiResponses(value = {
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Items retrieved successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Unauthenticated")
    })
    public ApiResponse<List<RoadmapStorageUsageItem>> getMyRoadmapStorageUsageItems() {
        List<RoadmapStorageUsageItem> items = fileService.getMyRoadmapStorageUsageItems();
        return ApiResponse.<List<RoadmapStorageUsageItem>>builder()
                .result(items)
                .build();
    }

    @GetMapping("/my-roadmap-storage/{roadmapId}/files")
    @Operation(summary = "List files for a specific roadmap", description = "Returns all files uploaded by the authenticated user for the given roadmap, ordered by creation date (newest first).")
    @ApiResponses(value = {
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Files retrieved successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Unauthenticated")
    })
    public ApiResponse<List<FileInfoResponse>> getMyFilesByRoadmap(
            @Parameter(description = "Roadmap ID", required = true) @PathVariable String roadmapId) {
        List<FileInfoResponse> files = fileService.getMyFilesByRoadmapId(roadmapId);
        return ApiResponse.<List<FileInfoResponse>>builder()
                .result(files)
                .build();
    }

    @GetMapping("/roadmap-storage/{roadmapOwnerId}/items")
    @Operation(summary = "List per-roadmap storage usage", description = "Returns a per-roadmap breakdown of storage usage (bytes, file count, last upload date) for all roadmaps owned by the specified user, ordered by last-upload date descending.")
    @ApiResponses(value = {
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Items retrieved successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Unauthenticated")
    })
    public ApiResponse<List<RoadmapStorageUsageItem>> getRoadmapStorageUsageItems(
            @Parameter(description = "Roadmap owner user ID", required = true) @PathVariable String roadmapOwnerId) {
        List<RoadmapStorageUsageItem> items = fileService.getRoadmapStorageUsageItems(roadmapOwnerId);
        return ApiResponse.<List<RoadmapStorageUsageItem>>builder()
                .result(items)
                .build();
    }

    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/roadmap/{roadmapId}")
    public ApiResponse<Page<FileInfoResponse>> getStorageByRoadmapId(
            @PathVariable String roadmapId,
            @RequestParam(required = false) String search ,
            @PageableDefault(page = 0, size = 10) Pageable pageable) {

        Page<FileInfoResponse> result = fileService.getStorageByRoadmapId(roadmapId, search, pageable);

        return ApiResponse.<Page<FileInfoResponse>>builder()
                .result(result)
                .build();
    }
}
