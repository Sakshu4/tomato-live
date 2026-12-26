package com.tomato.live.repository;

import com.tomato.live.domain.DispatchJob;
import com.tomato.live.domain.DispatchStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface DispatchJobRepository extends JpaRepository<DispatchJob, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select j from DispatchJob j where j.orderId = :orderId")
    Optional<DispatchJob> findByOrderIdForUpdate(@Param("orderId") String orderId);

    List<DispatchJob> findTop50ByStatusAndAvailableAtLessThanEqualOrderByAvailableAtAsc(
            DispatchStatus status, Instant now);
}
