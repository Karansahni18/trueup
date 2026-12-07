package com.karan.trueup.insights;

import com.karan.trueup.auth.AuthenticatedUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/insights")
public class BriefingController {

    private final BriefingService service;

    public BriefingController(BriefingService service) {
        this.service = service;
    }

    /** A few sentences on how the last 30 days went. With ai=true an AI model words them. */
    @GetMapping("/briefing")
    public BriefingService.Briefing briefing(@AuthenticationPrincipal AuthenticatedUser user,
                                             @RequestParam(name = "ai", defaultValue = "false") boolean ai) {
        return service.briefing(user.tenantId(), ai);
    }
}
