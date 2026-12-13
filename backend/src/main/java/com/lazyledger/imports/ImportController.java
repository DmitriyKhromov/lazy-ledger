package com.lazyledger.imports;

import com.lazyledger.config.SecurityConfig;
import com.lazyledger.imports.ImportService.ImportResponse;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/imports")
public class ImportController {

    private final ImportService service;

    public ImportController(ImportService service) {
        this.service = service;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public ImportResponse create(@AuthenticationPrincipal Jwt jwt,
                                 @RequestParam(required = false) UUID accountId,
                                 @RequestPart(name = "file", required = false) MultipartFile file) {
        return service.importFile(SecurityConfig.userId(jwt), accountId, file);
    }

    @GetMapping
    public List<ImportResponse> list(@AuthenticationPrincipal Jwt jwt,
                                     @RequestParam(required = false) UUID accountId) {
        return service.list(SecurityConfig.userId(jwt), accountId);
    }

    @GetMapping("/{id}")
    public ImportResponse get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return service.get(SecurityConfig.userId(jwt), id);
    }
}
