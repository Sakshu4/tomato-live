package com.tomato.live.web;

import com.tomato.live.domain.ActorRole;
import com.tomato.live.dto.SupportAnswer;
import com.tomato.live.dto.SupportAskRequest;
import com.tomato.live.security.ActorGuard;
import com.tomato.live.service.SupportService;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SupportController {
    private final SupportService supportService;

    public SupportController(SupportService supportService) {
        this.supportService = supportService;
    }

    @PostMapping("/api/support/ask")
    public SupportAnswer ask(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody SupportAskRequest request) {
        return supportService.ask(jwt, request);
    }

    @GetMapping("/api/ops/orders/{id}/delay")
    public SupportAnswer classifyDelay(@AuthenticationPrincipal Jwt jwt, @PathVariable String id) {
        ActorGuard.requireRole(jwt, ActorRole.ADMIN);
        return supportService.classifyForOps(id);
    }
}
