package com.tomato.live.service;

import com.tomato.live.domain.ActorRole;
import com.tomato.live.domain.Customer;
import com.tomato.live.domain.Restaurant;
import com.tomato.live.domain.Rider;
import com.tomato.live.dto.EvalActorsRequest;
import com.tomato.live.dto.EvalActorsResponse;
import com.tomato.live.repository.CustomerRepository;
import com.tomato.live.repository.RestaurantRepository;
import com.tomato.live.repository.RiderRepository;
import com.tomato.live.security.JwtTokens;
import com.tomato.live.web.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class ActorService {
    private final CustomerRepository customerRepository;
    private final RestaurantRepository restaurantRepository;
    private final RiderRepository riderRepository;
    private final JwtTokens jwtTokens;
    private final boolean evalActorsEnabled;

    public ActorService(CustomerRepository customerRepository, RestaurantRepository restaurantRepository,
                        RiderRepository riderRepository, JwtTokens jwtTokens,
                        @Value("${app.eval.actors-enabled}") boolean evalActorsEnabled) {
        this.customerRepository = customerRepository;
        this.restaurantRepository = restaurantRepository;
        this.riderRepository = riderRepository;
        this.jwtTokens = jwtTokens;
        this.evalActorsEnabled = evalActorsEnabled;
    }

    @Transactional
    public EvalActorsResponse create(EvalActorsRequest request) {
        if (!evalActorsEnabled) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Endpoint is disabled");
        }
        double lat = request.near().lat();
        double lng = request.near().lng();
        List<EvalActorsResponse.RiderActor> riders = new ArrayList<>();
        for (int i = 0; i < request.riders(); i++) {
            String id = UUID.randomUUID().toString();
            riderRepository.save(new Rider(id, request.riderCapacity(), lat, lng));
            riders.add(new EvalActorsResponse.RiderActor(id, jwtTokens.issue(id, ActorRole.RIDER),
                    request.riderCapacity()));
        }
        List<EvalActorsResponse.Actor> restaurants = new ArrayList<>();
        for (int i = 0; i < request.restaurants(); i++) {
            String id = UUID.randomUUID().toString();
            restaurantRepository.save(new Restaurant(id, lat, lng));
            restaurants.add(new EvalActorsResponse.Actor(id, jwtTokens.issue(id, ActorRole.RESTAURANT)));
        }
        List<EvalActorsResponse.Actor> customers = new ArrayList<>();
        for (int i = 0; i < request.customers(); i++) {
            String id = UUID.randomUUID().toString();
            customerRepository.save(new Customer(id, lat, lng));
            customers.add(new EvalActorsResponse.Actor(id, jwtTokens.issue(id, ActorRole.CUSTOMER)));
        }
        return new EvalActorsResponse(riders, restaurants, customers);
    }
}
