package de.augmentia.qoc.host.http;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

/**
 * Port of the Quarkus {@code WorkflowRedirectResource}: {@code /workflow/**}
 * redirects to the corresponding SPA path.
 */
@RestController
public class WorkflowRedirectController {

    @GetMapping({"/workflow", "/workflow/**"})
    public ResponseEntity<Void> redirect(HttpServletRequest request) {
        String path = request.getRequestURI();
        String target = "/";
        int index = path.indexOf("/workflow");
        if (index >= 0 && path.length() > index + "/workflow".length()) {
            target = path.substring(index + "/workflow".length());
        }
        return ResponseEntity.status(HttpStatus.TEMPORARY_REDIRECT)
                .location(URI.create(target.startsWith("/") ? target : "/" + target))
                .build();
    }
}
