package com.tomato.live.web;

import com.tomato.live.dto.EvalActorsRequest;
import com.tomato.live.dto.EvalActorsResponse;
import com.tomato.live.service.ActorService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/eval")
public class EvalController {
    private final ActorService actorService;

    public EvalController(ActorService actorService) {
        this.actorService = actorService;
    }

    @PostMapping("/actors")
    public EvalActorsResponse createActors(@Valid @RequestBody EvalActorsRequest request) {
        return actorService.create(request);
    }
}
