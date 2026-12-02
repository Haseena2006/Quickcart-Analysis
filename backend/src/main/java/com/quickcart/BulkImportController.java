package com.quickcart;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.GetMapping;

import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.Map;

@RestController
@RequestMapping("/api/imports")
public class BulkImportController {
    private final BulkImportService imports;
    private final UserRepository users;

    public BulkImportController(BulkImportService imports, UserRepository users) {
        this.imports = imports;
        this.users = users;
    }

    @GetMapping("/templates/{type}")
    public ResponseEntity<byte[]> template(@PathVariable String type) {
        BulkImportService.ImportType importType = BulkImportService.ImportType.fromPath(type);
        String csv = String.join(",", importType.headers()) + "\r\n";
        String filename = importType.name().toLowerCase() + "-template.csv";
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .body(csv.getBytes(StandardCharsets.UTF_8));
    }

    @PostMapping(path = "/{type}/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public BulkImportService.Preview preview(@PathVariable String type, @RequestParam("file") MultipartFile file,
                                             Principal principal) {
        return imports.preview(BulkImportService.ImportType.fromPath(type), file, currentUser(principal));
    }

    @PostMapping(path = "/{type}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> importCsv(@PathVariable String type, @RequestParam("file") MultipartFile file,
                                       Principal principal) {
        try {
            return ResponseEntity.ok(imports.importCsv(BulkImportService.ImportType.fromPath(type), file,
                    currentUser(principal)));
        } catch (BulkImportService.InvalidImportException exception) {
            return ResponseEntity.unprocessableEntity().body(exception.preview());
        } catch (DataIntegrityViolationException exception) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(Map.of("message", "Account data changed during import. Preview the CSV again and retry."));
        }
    }

    private UserEntity currentUser(Principal principal) {
        return users.findByEmail(principal.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED,
                        "Account no longer exists"));
    }
}
