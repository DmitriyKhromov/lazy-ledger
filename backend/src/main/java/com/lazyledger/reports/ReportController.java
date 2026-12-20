package com.lazyledger.reports;

import com.lazyledger.config.SecurityConfig;
import com.lazyledger.reports.ReportService.MonthlyReport;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/reports")
public class ReportController {

    private final ReportService service;

    public ReportController(ReportService service) {
        this.service = service;
    }

    @GetMapping("/monthly")
    public MonthlyReport monthly(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) String month,
                                 @RequestParam(required = false) UUID accountId) {
        return service.monthly(SecurityConfig.userId(jwt), month, accountId);
    }
}
