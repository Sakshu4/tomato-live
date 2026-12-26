package com.tomato.live.repository;

import com.tomato.live.domain.DeliveryOffer;
import com.tomato.live.domain.OfferStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface DeliveryOfferRepository extends JpaRepository<DeliveryOffer, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from DeliveryOffer o where o.id = :id")
    Optional<DeliveryOffer> findByIdForUpdate(@Param("id") String id);

    boolean existsByOrderIdAndRiderId(String orderId, String riderId);

    long countByRiderIdAndStatusAndExpiresAtAfter(String riderId, OfferStatus status, Instant after);

    List<DeliveryOffer> findByRiderIdAndStatusAndExpiresAtAfter(String riderId, OfferStatus status, Instant after);

    @Query("""
            select o from DeliveryOffer o, DispatchJob j
            where j.orderId = o.orderId
              and o.riderId = :riderId
              and o.status = :status
              and o.expiresAt > :after
              and j.status = :dispatchStatus
            """)
    List<DeliveryOffer> findActiveOffersForRider(
            @Param("riderId") String riderId,
            @Param("status") OfferStatus status,
            @Param("after") Instant after,
            @Param("dispatchStatus") com.tomato.live.domain.DispatchStatus dispatchStatus);

    List<DeliveryOffer> findTop100ByStatusAndExpiresAtLessThanEqualOrderByExpiresAt(
            OfferStatus status, Instant now);

    @Query("select o from DeliveryOffer o where o.orderId = :orderId and o.status = :status")
    Optional<DeliveryOffer> findByOrderIdAndStatus(
            @Param("orderId") String orderId, @Param("status") OfferStatus status);
}
