package com.memap.storage.controller;

import com.memap.storage.entity.FileMetadata;
import com.memap.storage.repository.FileMetadataRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;

@RestController
@RequestMapping("/file/internal/references")
@RequiredArgsConstructor
public class FileReferenceController {
    private final FileMetadataRepository files;

    @Value("${app.storage.internal-api-key}")
    private String internalApiKey;

    @PostMapping("/grant")
    public void grant(@RequestHeader("X-Internal-Api-Key") String key, @RequestBody ReferenceRequest request) {
        requireInternalKey(key);
        if (request == null || blank(request.sourceRoadmapId()) || blank(request.destinationRoadmapId())
                || request.fileIds() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid file reference request");
        }
        List<FileMetadata> changed = new ArrayList<>();
        try {
            for (String fileId : request.fileIds().stream().filter(id -> !blank(id)).distinct().toList()) {
                FileMetadata file = files.findById(fileId).orElseThrow(
                        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "File not found"));
                List<String> refs = refs(file);
                boolean sourceReference = request.sourceRoadmapId().equals(file.getRoadmapId())
                        || refs.contains(request.sourceRoadmapId());
                if (!sourceReference) {
                    throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Source file reference does not exist");
                }
                if (!refs.contains(request.destinationRoadmapId())) {
                    refs.add(request.destinationRoadmapId());
                    file.setReferencedRoadmapIds(refs);
                    files.save(file);
                    changed.add(file);
                }
            }
        } catch (RuntimeException failure) {
            changed.forEach(file -> {
                List<String> refs = refs(file);
                refs.remove(request.destinationRoadmapId());
                file.setReferencedRoadmapIds(refs);
                files.save(file);
            });
            throw failure;
        }
    }

    @PostMapping("/revoke")
    public void revoke(@RequestHeader("X-Internal-Api-Key") String key, @RequestBody ReferenceRequest request) {
        requireInternalKey(key);
        if (request == null || blank(request.destinationRoadmapId()) || request.fileIds() == null) return;
        for (String fileId : request.fileIds().stream().filter(id -> !blank(id)).distinct().toList()) {
            files.findById(fileId).ifPresent(file -> {
                List<String> refs = refs(file);
                if (refs.remove(request.destinationRoadmapId())) {
                    file.setReferencedRoadmapIds(refs);
                    files.save(file);
                }
            });
        }
    }

    private void requireInternalKey(String provided) {
        if (internalApiKey == null || internalApiKey.isBlank() || !internalApiKey.equals(provided)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Invalid internal API key");
        }
    }

    private static List<String> refs(FileMetadata file) {
        return file.getReferencedRoadmapIds() == null ? new ArrayList<>() : new ArrayList<>(file.getReferencedRoadmapIds());
    }

    private static boolean blank(String value) { return value == null || value.isBlank(); }

    public record ReferenceRequest(String sourceRoadmapId, String destinationRoadmapId, String ownerId, List<String> fileIds) {}
}
